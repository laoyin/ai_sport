"""
扫描 ai_sport_labels 下所有 frames 目录，
找到有对应 .json 标注文件的 .jpg 图片，
转换为 YOLO-pose 格式，复制到 yolo-pose-labels 目录。

输出结构:
  yolo-pose-labels/
    images/
      <source_dir>__<frame_name>.jpg
    labels/
      <source_dir>__<frame_name>.txt

YOLO-pose txt 格式 (每行一个人):
  class x_center y_center w h kpt1_x kpt1_y kpt1_v kpt2_x kpt2_y kpt2_v ...
  坐标和宽高均为归一化值 [0,1]，kpt_v: 0=不可见 1=可见 2=标注可见
"""

import json
import os
import shutil
from pathlib import Path

# ── 配置 ──────────────────────────────────────────────
ROOT = Path(__file__).parent / "ai_sport_labels"
OUT  = Path(__file__).parent / "yolo-pose-labels"

# labelme keypoint label → COCO kpt index (0-based)
KPT_LABEL_TO_IDX = {
    "nose":           0,
    "left_eye":       1,
    "right_eye":      2,
    "left_ear":       3,
    "right_ear":      4,
    "left_shoulder":  5,
    "right_shoulder": 6,
    "left_elbow":     7,
    "right_elbow":    8,
    "left_wrist":     9,
    "right_wrist":    10,
    "left_hip":       11,
    "right_hip":      12,
    "left_knee":      13,
    "right_knee":     14,
    "left_ankle":     15,
    "right_ankle":    16,
}
NUM_KPTS = 17
PERSON_CLASS_ID = 0


def convert_labelme_to_yolo_pose(labelme_json: dict) -> str:
    """将 labelme JSON 转换为 YOLO-pose 格式字符串。"""
    img_w = labelme_json["imageWidth"]
    img_h = labelme_json["imageHeight"]

    # 按 group_id 收集 shapes
    groups: dict[int, dict] = {}
    for shape in labelme_json["shapes"]:
        gid = shape.get("group_id", 0)
        if gid not in groups:
            groups[gid] = {"bbox": None, "kpts": {}}

        if shape["shape_type"] == "rectangle" and shape["label"] == "person":
            pts = shape["points"]  # 4 个角点 [[x1,y1],[x2,y2],[x3,y3],[x4,y4]]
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

        # 如果没有 person 矩形框，从关键点自动推算 bbox
        if bbox is None and kpts:
            kx_min = min(p[0] for p in kpts.values())
            ky_min = min(p[1] for p in kpts.values())
            kx_max = max(p[0] for p in kpts.values())
            ky_max = max(p[1] for p in kpts.values())
            # 扩展 10% padding
            pad_w = (kx_max - kx_min) * 0.1
            pad_h = (ky_max - ky_min) * 0.1
            bbox = (kx_min - pad_w, ky_min - pad_h, kx_max + pad_w, ky_max + pad_h)

        if bbox is None:
            continue

        x1, y1, x2, y2 = bbox
        # 归一化 xywh
        cx = ((x1 + x2) / 2) / img_w
        cy = ((y1 + y2) / 2) / img_h
        w  = (x2 - x1) / img_w
        h  = (y2 - y1) / img_h

        # 裁剪到 [0, 1]
        cx = max(0.0, min(1.0, cx))
        cy = max(0.0, min(1.0, cy))
        w  = max(0.0, min(1.0, w))
        h  = max(0.0, min(1.0, h))

        # 关键点 (归一化)
        kpt_parts = []
        for ki in range(NUM_KPTS):
            if ki in data["kpts"]:
                px, py, score = data["kpts"][ki]
                kx = max(0.0, min(1.0, px / img_w))
                ky = max(0.0, min(1.0, py / img_h))
                v = 2 if score > 0.3 else 1  # 2=labeled-visible, 1=labeled
                kpt_parts.append(f"{kx:.6f} {ky:.6f} {v}")
            else:
                kpt_parts.append("0.000000 0.000000 0")

        line = f"{PERSON_CLASS_ID} {cx:.6f} {cy:.6f} {w:.6f} {h:.6f} " + " ".join(kpt_parts)
        lines.append(line)

    return "\n".join(lines)


def main():
    img_dir  = OUT / "images"
    lbl_dir  = OUT / "labels"
    img_dir.mkdir(parents=True, exist_ok=True)
    lbl_dir.mkdir(parents=True, exist_ok=True)

    total_pairs = 0
    total_converted = 0
    skipped_no_json = 0
    errors = []

    # 遍历所有子目录的 frames 文件夹
    for sub in sorted(ROOT.iterdir()):
        if not sub.is_dir() or sub.name.startswith("."):
            continue
        frames_dir = sub / "frames"
        if not frames_dir.is_dir():
            continue

        # 找所有 .json 文件（排除 manifest.json / samples.json 等）
        json_files = {
            f.stem: f
            for f in frames_dir.glob("*.json")
            if f.stem not in ("manifest", "samples")
        }
        if not json_files:
            continue

        print(f"\n[{sub.name}] 发现 {len(json_files)} 个标注文件")

        for stem, json_path in sorted(json_files.items()):
            # 查找对应的 jpg
            img_candidates = list(frames_dir.glob(f"{stem}.jpg")) + \
                             list(frames_dir.glob(f"{stem}.png"))
            if not img_candidates:
                skipped_no_json += 1
                continue

            img_path = img_candidates[0]
            total_pairs += 1

            # 生成唯一文件名 (避免不同视频的同名帧冲突)
            unique_name = f"{sub.name}__{stem}"
            dst_img = img_dir / f"{unique_name}.jpg"
            dst_lbl = lbl_dir / f"{unique_name}.txt"

            # 转换标注
            try:
                with open(json_path, "r", encoding="utf-8") as f:
                    labelme_data = json.load(f)
                yolo_str = convert_labelme_to_yolo_pose(labelme_data)
                if not yolo_str.strip():
                    print(f"  [WARN] 空标注: {stem}")
                    continue

                with open(dst_lbl, "w", encoding="utf-8") as f:
                    f.write(yolo_str + "\n")

                shutil.copy2(img_path, dst_img)
                total_converted += 1

            except Exception as e:
                errors.append((str(json_path), str(e)))
                print(f"  [ERROR] {stem}: {e}")

    # ── 汇总 ──
    print("\n" + "=" * 60)
    print(f"扫描完成!")
    print(f"  有效配对 (jpg + json): {total_pairs}")
    print(f"  成功复制:              {total_converted}")
    print(f"  有json无jpg:           {skipped_no_json}")
    print(f"  转换错误:              {len(errors)}")
    print(f"  输出目录: {OUT}")
    print(f"    images/: {len(list(img_dir.glob('*.jpg')))} 张")
    print(f"    labels/: {len(list(lbl_dir.glob('*.txt')))} 个")
    if errors:
        print("\n错误列表:")
        for path, err in errors:
            print(f"  {path}: {err}")


if __name__ == "__main__":
    main()
