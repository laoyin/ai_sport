"""用微调后的 YOLO26n-pose 批量刷新 ai_sport_labels 里的关键点标注。

背景
----
`samples.json` 里的 keypoints/features 是旧端侧模型 (YOLO26n-pose MNN) 生成的，
识别不准会污染 ConvTinyTransformer 的训练输入。本脚本用微调后的 best.pt 对每个
俯卧撑片段的所有帧重新推理，替换 `keypoints` / `score` / `features`，其余字段
(`stage_label` / `manual_edited` / `suggested_*` 等) 原样保留。

features 按 ExerciseAnalyzer.kt 的公式逐字复刻重算 (pushup_angle /
pushup_depth / torso_* / 肘膝角 / hip_to_*_y_diff)，保证与端侧口径一致。

安全机制
--------
* 首次修改前把原始 `samples.json` 备份为 `samples.json.orig` (已存在则跳过)。
* `--dry-run` 只统计不写盘。
* 多人画面按旧关键点 bbox 的 IoU 匹配本人，匹配失败时退化为置信度最高者；
  完全没检测到的帧保留原始数据不动。

用法
----
    # 1. 预演 (不写盘，只看会更新哪些片段)
    python training/relabel_pose.py --dry-run

    # 2. 正式刷新所有 push_up 片段
    python training/relabel_pose.py

    # 3. 重新训练 ConvTinyTransformer (stage_label 是人工逐帧标注的真值，
    #    本脚本不改动它，因此不需要也不应该跑 autolabel.py 重算)
    python training/train.py --data ai_sport_labels
"""

from __future__ import annotations

import argparse
import json
import math
import shutil
import sys
from pathlib import Path
from typing import Any, Dict, List, Optional, Sequence, Tuple

_SCRIPT_DIR = Path(__file__).resolve().parent          # training/
PROJECT_ROOT = _SCRIPT_DIR.parent                      # ai_sport/
DEFAULT_LABELS_ROOT = PROJECT_ROOT / "ai_sport_labels"
DEFAULT_MODEL = PROJECT_ROOT / "runs" / "yolo_pose" / "train" / "weights" / "best.pt"
DEFAULT_COUNTS = DEFAULT_LABELS_ROOT / "counts.json"

ENGINE_NAME = "YOLO26n-pose finetuned (torch)"
MIN_KPT_CONF = 0.05          # 与 ExerciseAnalyzer.averagePoint / computeAngleAt 一致
IOU_MATCH_MIN = 0.10         # 低于该 IoU 退化为"取置信度最高的人"
CONF_FLOOR = 0.0            # 检测框置信度下限 (predict 已用 conf 过滤，这里不重复)


# --- 与 ExerciseAnalyzer.kt 一致的几何特征 ------------------------------------
def _avg_point(kpts: Sequence[Sequence[float]], ia: int, ib: int) -> Optional[Tuple[float, float]]:
    """对应 averagePoint(): 两点置信度都 >= 0.05 取平均，否则取可用的一侧。"""
    a = kpts[ia] if ia < len(kpts) else None
    b = kpts[ib] if ib < len(kpts) else None
    a_ok = a is not None and a[2] >= MIN_KPT_CONF
    b_ok = b is not None and b[2] >= MIN_KPT_CONF
    if a_ok and b_ok:
        return ((a[0] + b[0]) / 2.0, (a[1] + b[1]) / 2.0)
    if a_ok:
        return (a[0], a[1])
    if b_ok:
        return (b[0], b[1])
    return None


def _distance(p: Tuple[float, float], q: Tuple[float, float]) -> float:
    return math.hypot(p[0] - q[0], p[1] - q[1])


def _angle_at(kpts: Sequence[Sequence[float]], ia: int, ib: int, ic: int) -> float:
    """对应 computeAngleAt(): 返回角度 (度)，无效时返回 NaN。"""
    if max(ia, ib, ic) >= len(kpts):
        return float("nan")
    p1, p2, p3 = kpts[ia], kpts[ib], kpts[ic]
    if p1[2] < MIN_KPT_CONF or p2[2] < MIN_KPT_CONF or p3[2] < MIN_KPT_CONF:
        return float("nan")
    v1x, v1y = p1[0] - p2[0], p1[1] - p2[1]
    v2x, v2y = p3[0] - p2[0], p3[1] - p2[1]
    len1 = math.hypot(v1x, v1y)
    len2 = math.hypot(v2x, v2y)
    if len1 < 1e-3 or len2 < 1e-3:
        return float("nan")
    cos_v = max(-1.0, min(1.0, (v1x * v2x + v1y * v2y) / (len1 * len2)))
    return math.degrees(math.acos(cos_v))


def _safe_angle(angle: float) -> float:
    return angle if math.isfinite(angle) else 180.0


def _avg_finite(a: float, b: float) -> float:
    """对应 averageFinite()。"""
    a_ok, b_ok = math.isfinite(a), math.isfinite(b)
    if a_ok and b_ok:
        return (a + b) / 2.0
    if a_ok:
        return a
    if b_ok:
        return b
    return 180.0


def compute_features(kpts: Sequence[Sequence[float]]) -> Dict[str, float]:
    """按 ExerciseAnalyzer.buildFrameSample 的口径重算 12 维手工特征。"""
    feats: Dict[str, float] = {}

    feats["squat_angle"] = _safe_angle(
        _avg_finite(_angle_at(kpts, 11, 13, 15), _angle_at(kpts, 12, 14, 16))
    )
    feats["pushup_angle"] = _safe_angle(
        _avg_finite(_angle_at(kpts, 5, 7, 9), _angle_at(kpts, 6, 8, 10))
    )

    shoulder = _avg_point(kpts, 5, 6)
    wrist = _avg_point(kpts, 9, 10)
    hip = _avg_point(kpts, 11, 12)

    # pushup_depth: computePushupDepthScore()
    depth = 0.0
    if shoulder is not None and wrist is not None and hip is not None:
        torso_len = max(_distance(shoulder, hip), 1.0)
        vertical_gap = max(wrist[1] - shoulder[1], 0.0)
        ratio = min(max(vertical_gap / (torso_len * 1.25), 0.0), 1.0)
        depth = min(max(1.0 - ratio, 0.0), 1.0)
    feats["pushup_depth"] = depth

    # torso_linearity: computeBodyLinearityScore()
    body_angle = _avg_finite(_angle_at(kpts, 5, 11, 15), _angle_at(kpts, 6, 12, 16))
    feats["torso_linearity"] = min(max(1.0 - abs(180.0 - body_angle) / 65.0, 0.0), 1.0)

    # torso_horizontal: computeTorsoHorizontalScore()
    horizontal = 0.0
    if shoulder is not None and hip is not None:
        angle_to_horizontal = abs(math.degrees(math.atan2(hip[1] - shoulder[1], hip[0] - shoulder[0])))
        normalized = angle_to_horizontal % 180.0
        if normalized > 90.0:
            normalized = 180.0 - normalized
        horizontal = min(max(1.0 - normalized / 90.0, 0.0), 1.0)
    feats["torso_horizontal"] = horizontal
    feats["torso_vertical"] = min(max(1.0 - horizontal, 0.0), 1.0)

    feats["left_elbow_angle"] = _safe_angle(_angle_at(kpts, 5, 7, 9))
    feats["right_elbow_angle"] = _safe_angle(_angle_at(kpts, 6, 8, 10))
    feats["left_knee_angle"] = _safe_angle(_angle_at(kpts, 11, 13, 15))
    feats["right_knee_angle"] = _safe_angle(_angle_at(kpts, 12, 14, 16))

    # hip_to_shoulder_y_diff / hip_to_wrist_y_diff
    hs = 0.0
    if shoulder is not None and hip is not None:
        torso_len = max(_distance(shoulder, hip), 1.0)
        hs = (shoulder[1] - hip[1]) / torso_len
    feats["hip_to_shoulder_y_diff"] = hs

    hw = 0.0
    if wrist is not None and hip is not None:
        torso_len = max(_distance(shoulder, hip), 1.0) if shoulder is not None else 1.0
        hw = (wrist[1] - hip[1]) / torso_len
    feats["hip_to_wrist_y_diff"] = hw

    return feats


# --- 多人匹配 -----------------------------------------------------------------
def kpt_bbox(kpts: Sequence[Sequence[float]]) -> Optional[Tuple[float, float, float, float]]:
    xs = [p[0] for p in kpts if p[2] >= MIN_KPT_CONF]
    ys = [p[1] for p in kpts if p[2] >= MIN_KPT_CONF]
    if len(xs) < 3:  # 旧标注太差时放宽到全部点
        xs = [p[0] for p in kpts]
        ys = [p[1] for p in kpts]
    if not xs:
        return None
    return (min(xs), min(ys), max(xs), max(ys))


def iou(a: Tuple[float, float, float, float], b: Tuple[float, float, float, float]) -> float:
    ix1, iy1 = max(a[0], b[0]), max(a[1], b[1])
    ix2, iy2 = min(a[2], b[2]), min(a[3], b[3])
    iw, ih = max(0.0, ix2 - ix1), max(0.0, iy2 - iy1)
    inter = iw * ih
    area_a = max(0.0, a[2] - a[0]) * max(0.0, a[3] - a[1])
    area_b = max(0.0, b[2] - b[0]) * max(0.0, b[3] - b[1])
    union = area_a + area_b - inter
    return inter / union if union > 0 else 0.0


def pick_person(
    old_kpts: Sequence[Sequence[float]],
    boxes: List[Tuple[float, float, float, float]],
    confs: List[float],
) -> Optional[int]:
    """在多个检测里挑出与旧标注对应的同一个人。"""
    if not boxes:
        return None
    old_box = kpt_bbox(old_kpts)
    if old_box is not None:
        ious = [iou(old_box, b) for b in boxes]
        best = max(range(len(boxes)), key=lambda i: ious[i])
        if ious[best] >= IOU_MATCH_MIN:
            return best
    # 旧标注不可靠 / 无交叠：取置信度最高的检测
    return max(range(len(boxes)), key=lambda i: confs[i])


# --- 片段筛选 -----------------------------------------------------------------
def load_counts(counts_path: Path) -> Dict[str, str]:
    """video_id -> sport。counts.json 支持 int 或 {sport, count} 两种写法。"""
    if not counts_path.exists():
        return {}
    try:
        raw = json.loads(counts_path.read_text(encoding="utf-8"))
    except Exception:
        return {}
    out: Dict[str, str] = {}
    for vid, entry in raw.items():
        if isinstance(entry, dict):
            out[vid] = str(entry.get("sport", "push_up"))
        else:
            out[vid] = "push_up"
    return out


def discover_sessions(labels_root: Path, sport: str, counts: Dict[str, str]) -> List[Tuple[str, Path]]:
    sessions: List[Tuple[str, Path]] = []
    for sub in sorted(labels_root.iterdir()):
        if not sub.is_dir() or sub.name.startswith("."):
            continue
        samples_path = sub / "samples.json"
        if not samples_path.exists():
            continue
        if sport == "all":
            sessions.append((sub.name, samples_path))
            continue
        clip_sport = counts.get(sub.name)
        if clip_sport is None:
            # counts.json 里没有 -> 回退看 manifest
            manifest = sub / "manifest.json"
            if manifest.exists():
                try:
                    obj = json.loads(manifest.read_text(encoding="utf-8"))
                    clip_sport = str(obj.get("inferred_sport_type") or obj.get("analysis_mode") or "")
                except Exception:
                    clip_sport = ""
        if clip_sport == sport:
            sessions.append((sub.name, samples_path))
    return sessions


# --- 主流程 -------------------------------------------------------------------
def relabel_session(
    model: Any,
    session_dir: Path,
    samples_path: Path,
    imgsz: int,
    batch: int,
    conf: float,
    device: str,
    dry_run: bool,
) -> Tuple[int, int, int]:
    """返回 (总帧数, 更新帧数, 无检测帧数)。"""
    records = json.loads(samples_path.read_text(encoding="utf-8"))
    if isinstance(records, dict):
        records = records.get("frames", records.get("samples", []))
    if not records:
        return (0, 0, 0)

    # 收集 (record_idx, image_path)
    tasks: List[Tuple[int, Path]] = []
    for i, rec in enumerate(records):
        rel = rec.get("frame_image")
        if not rel:
            continue
        img = session_dir / str(rel)
        if img.exists():
            tasks.append((i, img))

    if not tasks:
        return (len(records), 0, 0)

    updated = missed = 0
    for start in range(0, len(tasks), batch):
        chunk = tasks[start:start + batch]
        results = model.predict(
            [str(p) for _, p in chunk],
            imgsz=imgsz,
            conf=conf,
            device=device,
            verbose=False,
        )
        for (rec_idx, _), res in zip(chunk, results):
            rec = records[rec_idx]
            old_kpts = rec.get("keypoints") or []
            kpt_obj = res.keypoints
            if kpt_obj is None or kpt_obj.xy.shape[0] == 0:
                missed += 1
                continue

            n_det = kpt_obj.xy.shape[0]
            boxes = []
            confs = []
            for d in range(n_det):
                x1, y1, x2, y2 = res.boxes.xyxy[d].tolist()
                boxes.append((x1, y1, x2, y2))
                confs.append(float(res.boxes.conf[d]))
            chosen = pick_person(old_kpts, boxes, confs)
            if chosen is None:
                missed += 1
                continue

            new_kpts = []
            xy = kpt_obj.xy[chosen].tolist()
            kc = kpt_obj.conf[chosen].tolist() if kpt_obj.conf is not None else [1.0] * len(xy)
            for (px, py), pc in zip(xy, kc):
                new_kpts.append([round(float(px), 5), round(float(py), 5), round(float(pc), 6)])

            rec["keypoints"] = new_kpts
            rec["score"] = round(confs[chosen], 6)
            rec["engine_name"] = ENGINE_NAME
            rec["features"] = compute_features(new_kpts)
            updated += 1

    if updated > 0 and not dry_run:
        backup = samples_path.parent / "samples.json.orig"
        if not backup.exists():
            shutil.copy2(samples_path, backup)
        samples_path.write_text(json.dumps(records, ensure_ascii=False), encoding="utf-8")

    return (len(records), updated, missed)


def main() -> None:
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("--model", default=str(DEFAULT_MODEL), help="微调后的 YOLO-pose 权重 (.pt)")
    ap.add_argument("--labels-root", default=str(DEFAULT_LABELS_ROOT), help="ai_sport_labels 目录")
    ap.add_argument("--counts", default=str(DEFAULT_COUNTS), help="counts.json (用于判定片段运动类型)")
    ap.add_argument("--sport", default="push_up", help="要刷新的运动类型 (push_up/squat/all)")
    ap.add_argument("--imgsz", type=int, default=640)
    ap.add_argument("--batch", type=int, default=16)
    ap.add_argument("--conf", type=float, default=0.25, help="检测置信度阈值")
    ap.add_argument("--device", default="", help="推理设备，默认自动 (cuda 可用则 0，否则 cpu)")
    ap.add_argument("--session", default="", help="只处理指定 video_id (子串匹配)，用于小范围验证")
    ap.add_argument("--dry-run", action="store_true", help="只统计，不写盘")
    args = ap.parse_args()

    model_path = Path(args.model)
    if not model_path.exists():
        raise SystemExit(f"模型不存在: {model_path}")

    try:
        from ultralytics import YOLO
    except ImportError:
        raise SystemExit("缺少 ultralytics，请先 pip install ultralytics")

    import torch

    device = args.device
    if not device:
        device = "0" if torch.cuda.is_available() else "cpu"

    labels_root = Path(args.labels_root)
    counts = load_counts(Path(args.counts))
    sessions = discover_sessions(labels_root, args.sport, counts)
    if args.session:
        sessions = [(n, p) for n, p in sessions if args.session in n]
    if not sessions:
        raise SystemExit(f"在 {labels_root} 下没有找到 sport={args.sport} 的片段")

    print(f"模型:     {model_path}")
    print(f"设备:     {device}")
    print(f"目标片段: {len(sessions)} 个 (sport={args.sport})" + ("  [dry-run]" if args.dry_run else ""))
    print("-" * 68)

    model = YOLO(str(model_path))

    total_frames = total_updated = total_missed = 0
    for name, samples_path in sessions:
        n, upd, miss = relabel_session(
            model, samples_path.parent, samples_path,
            args.imgsz, args.batch, args.conf, device, args.dry_run,
        )
        total_frames += n
        total_updated += upd
        total_missed += miss
        flag = "" if upd > 0 else "  <- 无帧被更新，检查图片是否存在"
        print(f"  {name[:56]:56} frames={n:>4} updated={upd:>4} missed={miss:>4}{flag}")

    print("-" * 68)
    print(f"合计: {total_frames} 帧, 更新 {total_updated}, 无检测保留原值 {total_missed}")
    if args.dry_run:
        print("dry-run 结束，未写盘。确认无误后去掉 --dry-run 重新运行。")
        return
    print("已写回 samples.json (原始文件备份为 samples.json.orig)。")
    print("stage_label 为人工标注真值，未改动。下一步直接重训:")
    print("  python training/train.py --data ai_sport_labels")


if __name__ == "__main__":
    sys.exit(main())
