"""
准备 YOLO-Pose 微调数据集：
1. 扫描 ai_sport_labels 下所有 labelme 标注 (frames/*.json)
2. 转换为 YOLO-pose 格式 (归一化 xywh + 17 COCO 关键点)
3. 按视频维度切分 train/val
4. 生成 dataset.yaml 供 ultralytics 训练使用

输出目录结构:
  yolo_pose_dataset/
    dataset.yaml
    train/
      images/
      labels/
    val/
      images/
      labels/
"""

from __future__ import annotations

import json
import random
import shutil
from pathlib import Path

# ── labelme keypoint label → COCO kpt index (0-based) ──
KPT_LABEL_TO_IDX = {
    "nose": 0, "left_eye": 1, "right_eye": 2,
    "left_ear": 3, "right_ear": 4,
    "left_shoulder": 5, "right_shoulder": 6,
    "left_elbow": 7, "right_elbow": 8,
    "left_wrist": 9, "right_wrist": 10,
    "left_hip": 11, "right_hip": 12,
    "left_knee": 13, "right_knee": 14,
    "left_ankle": 15, "right_ankle": 16,
}
NUM_KPTS = 17
PERSON_CLASS_ID = 0

# ── 路径 ──
# 脚本位于 training/yolo_pose_train/，需要上溯两级到项目根目录
_SCRIPT_DIR = Path(__file__).parent          # training/yolo_pose_train/
_TRAINING_DIR = _SCRIPT_DIR.parent           # training/
PROJECT_ROOT = _TRAINING_DIR.parent          # 项目根目录
ROOT = PROJECT_ROOT / "ai_sport_labels"
OUT  = PROJECT_ROOT / "yolo_pose_dataset"


def convert_labelme_to_yolo_pose(labelme_json: dict) -> str:
    """将 labelme JSON 转换为 YOLO-pose 格式字符串。"""
    img_w = labelme_json["imageWidth"]
    img_h = labelme_json["imageHeight"]

    groups: dict[int, dict] = {}
    for shape in labelme_json["shapes"]:
        gid = shape.get("group_id", 0)
        if gid not in groups:
            groups[gid] = {"bbox": None, "kpts": {}}

        if shape["shape_type"] == "rectangle" and shape["label"] == "person":
            pts = shape["points"]
            xs = [p[0] for p in pts]
            ys = [p[1] for p in pts]
            groups[gid]["bbox"] = (min(xs), min(ys), max(xs), max(ys))

        elif shape["shape_type"] == "point":
            label = shape["label"]
            if label in KPT_LABEL_TO_IDX:
                idx = KPT_LABEL_TO_IDX[label]
                px, py = shape["points"][0]
                score = shape.get("score") or 0.0
                groups[gid]["kpts"][idx] = (px, py, score)

    lines = []
    for gid, data in groups.items():
        bbox = data["bbox"]
        kpts = data["kpts"]

        # 没有 person bbox 时从关键点推算
        if bbox is None and kpts:
            kx_min = min(p[0] for p in kpts.values())
            ky_min = min(p[1] for p in kpts.values())
            kx_max = max(p[0] for p in kpts.values())
            ky_max = max(p[1] for p in kpts.values())
            pad_w = (kx_max - kx_min) * 0.1
            pad_h = (ky_max - ky_min) * 0.1
            bbox = (kx_min - pad_w, ky_min - pad_h, kx_max + pad_w, ky_max + pad_h)

        if bbox is None:
            continue

        x1, y1, x2, y2 = bbox
        cx = max(0.0, min(1.0, ((x1 + x2) / 2) / img_w))
        cy = max(0.0, min(1.0, ((y1 + y2) / 2) / img_h))
        w  = max(0.0, min(1.0, (x2 - x1) / img_w))
        h  = max(0.0, min(1.0, (y2 - y1) / img_h))

        kpt_parts = []
        for ki in range(NUM_KPTS):
            if ki in kpts:
                px, py, score = kpts[ki]
                kx = max(0.0, min(1.0, px / img_w))
                ky = max(0.0, min(1.0, py / img_h))
                v = 2 if score > 0.3 else 1
                kpt_parts.append(f"{kx:.6f} {ky:.6f} {v}")
            else:
                kpt_parts.append("0.000000 0.000000 0")

        line = f"{PERSON_CLASS_ID} {cx:.6f} {cy:.6f} {w:.6f} {h:.6f} " + " ".join(kpt_parts)
        lines.append(line)

    return "\n".join(lines)


def collect_annotated_frames() -> list[dict]:
    """扫描所有标注目录，返回配对列表。"""
    pairs = []
    for sub in sorted(ROOT.iterdir()):
        if not sub.is_dir() or sub.name.startswith("."):
            continue
        frames_dir = sub / "frames"
        if not frames_dir.is_dir():
            continue

        json_files = {
            f.stem: f
            for f in frames_dir.glob("*.json")
            if f.stem not in ("manifest", "samples")
        }
        if not json_files:
            continue

        count = 0
        for stem, json_path in sorted(json_files.items()):
            img_candidates = list(frames_dir.glob(f"{stem}.jpg")) + \
                             list(frames_dir.glob(f"{stem}.png"))
            if not img_candidates:
                continue
            pairs.append({
                "video_id": sub.name,
                "stem": stem,
                "json_path": json_path,
                "img_path": img_candidates[0],
            })
            count += 1

        if count > 0:
            print(f"  [{sub.name}] {count} 个标注帧")

    return pairs


def split_train_val(pairs: list[dict], val_ratio: float, seed: int) -> tuple[list[dict], list[dict]]:
    """按视频维度切分 train/val，避免数据泄漏。"""
    video_ids = sorted(set(p["video_id"] for p in pairs))
    rng = random.Random(seed)
    rng.shuffle(video_ids)

    val_count = max(1, round(len(video_ids) * val_ratio))
    val_videos = set(video_ids[:val_count])

    train_pairs = [p for p in pairs if p["video_id"] not in val_videos]
    val_pairs   = [p for p in pairs if p["video_id"] in val_videos]
    return train_pairs, val_pairs


def write_split(pairs: list[dict], split_dir: Path) -> int:
    """将配对数据写入 split 目录。"""
    img_dir = split_dir / "images"
    lbl_dir = split_dir / "labels"
    img_dir.mkdir(parents=True, exist_ok=True)
    lbl_dir.mkdir(parents=True, exist_ok=True)

    written = 0
    for p in pairs:
        unique_name = f"{p['video_id']}__{p['stem']}"
        dst_img = img_dir / f"{unique_name}.jpg"
        dst_lbl = lbl_dir / f"{unique_name}.txt"

        try:
            with open(p["json_path"], "r", encoding="utf-8") as f:
                data = json.load(f)
            yolo_str = convert_labelme_to_yolo_pose(data)
            if not yolo_str.strip():
                continue

            with open(dst_lbl, "w", encoding="utf-8") as f:
                f.write(yolo_str + "\n")
            shutil.copy2(p["img_path"], dst_img)
            written += 1
        except Exception as e:
            print(f"  [ERROR] {p['stem']}: {e}")

    return written


def generate_dataset_yaml(out_dir: Path) -> Path:
    """生成 ultralytics dataset.yaml。"""
    yaml_path = out_dir / "dataset.yaml"
    content = f"""\
# YOLO-Pose 微调数据集 (自动生成)
# 由 prepare_yolo_pose_dataset.py 生成

path: {out_dir.as_posix()}
train: train/images
val: val/images

# 关键点定义 (COCO 17 点)
kpt_shape: [17, 3]  # [num_kpts, (x, y, visibility)]

# 类别
nc: 1
names:
  0: person

# 可视化时关键点颜色 (BGR, 0-255)
# COCO skeleton 连接关系 (可选, 用于可视化)
flip_idx: [0, 2, 1, 4, 3, 6, 5, 8, 7, 10, 9, 12, 11, 14, 13, 16, 15]
"""
    yaml_path.write_text(content, encoding="utf-8")
    return yaml_path


def main():
    val_ratio = 0.2
    seed = 42

    print("=" * 60)
    print("YOLO-Pose 微调数据集准备")
    print("=" * 60)

    # 清理旧输出
    if OUT.exists():
        shutil.rmtree(OUT)
    OUT.mkdir(parents=True)

    # 1. 扫描标注
    print(f"\n[1/4] 扫描 {ROOT} ...")
    pairs = collect_annotated_frames()
    print(f"  总计: {len(pairs)} 个有效标注帧")

    if len(pairs) < 5:
        print("标注数据太少，建议至少标注 50+ 帧后再训练")
        return

    # 2. 切分 train/val
    print(f"\n[2/4] 按视频切分 train/val (val_ratio={val_ratio}, seed={seed}) ...")
    train_pairs, val_pairs = split_train_val(pairs, val_ratio, seed)
    train_videos = set(p["video_id"] for p in train_pairs)
    val_videos   = set(p["video_id"] for p in val_pairs)
    print(f"  train: {len(train_pairs)} 帧 / {len(train_videos)} 个视频")
    print(f"  val:   {len(val_pairs)} 帧 / {len(val_videos)} 个视频")

    # 3. 写入文件
    print(f"\n[3/4] 转换标注并复制图片 ...")
    train_count = write_split(train_pairs, OUT / "train")
    val_count   = write_split(val_pairs, OUT / "val")
    print(f"  train: {train_count} 对")
    print(f"  val:   {val_count} 对")

    # 4. 生成 dataset.yaml
    print(f"\n[4/4] 生成 dataset.yaml ...")
    yaml_path = generate_dataset_yaml(OUT)
    print(f"  -> {yaml_path}")

    # 汇总
    print("\n" + "=" * 60)
    print("数据集准备完成!")
    print(f"  输出目录: {OUT}")
    print(f"  dataset.yaml: {yaml_path}")
    print(f"  train: {train_count} images + labels")
    print(f"  val:   {val_count} images + labels")
    print()
    print("下一步: 运行训练脚本")
    print(f"  python training/yolo_pose_train/train.py")
    print("=" * 60)


if __name__ == "__main__":
    main()
