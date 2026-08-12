"""
快速测试 YOLO-Pose 微调模型效果

用法:
  # 测试单张图片
  python training/yolo_pose_train/quick_test.py --source path/to/image.jpg

  # 测试整个验证集
  python training/yolo_pose_train/quick_test.py --source yolo_pose_dataset/val/images

  # 测试视频
  python training/yolo_pose_train/quick_test.py --source path/to/video.mp4

  # 指定模型
  python training/yolo_pose_train/quick_test.py --source test.jpg --weights runs/yolo_pose/train/weights/best.pt

  # 保存可视化结果
  python training/yolo_pose_train/quick_test.py --source test.jpg --save-visual
"""

from __future__ import annotations

import argparse
import sys
from pathlib import Path

PROJECT_ROOT = Path(__file__).parent.parent.parent
DEFAULT_WEIGHTS = PROJECT_ROOT / "runs" / "yolo_pose" / "train" / "weights" / "best.pt"


def parse_args():
    p = argparse.ArgumentParser(description="快速测试 YOLO-Pose 模型")
    p.add_argument("--source",   required=True, help="测试源: 图片/视频/目录")
    p.add_argument("--weights",  default=str(DEFAULT_WEIGHTS), help="模型权重路径")
    p.add_argument("--imgsz",    type=int, default=640, help="推理尺寸")
    p.add_argument("--conf",     type=float, default=0.5, help="置信度阈值")
    p.add_argument("--save-visual", action="store_true", help="保存可视化结果")
    p.add_argument("--output-dir", default="test_results", help="输出目录")
    return p.parse_args()


def test_single_image(model, source: Path, conf: float, save_visual: bool, output_dir: Path):
    """测试单张图片。"""
    print(f"\n测试图片: {source}")
    results = model.predict(
        source=str(source),
        conf=conf,
        imgsz=640,
        verbose=False,
    )

    for result in results:
        boxes = result.boxes
        keypoints = result.keypoints

        print(f"  检测到 {len(boxes)} 个人")
        for i, (box, kpts) in enumerate(zip(boxes, keypoints)):
            conf_val = float(box.conf[0])
            bbox = box.xyxy[0].tolist()
            print(f"    人 #{i+1}: 置信度={conf_val:.3f}, bbox={bbox}")

            if kpts is not None and kpts.data is not None:
                kpt_data = kpts.data[0]  # [17, 3]
                visible_count = int((kpt_data[:, 2] > 0.3).sum())
                print(f"      关键点: {visible_count}/17 可见")

        # 保存可视化
        if save_visual:
            output_dir.mkdir(parents=True, exist_ok=True)
            result.save(filename=str(output_dir / f"{source.stem}_result.jpg"))
            print(f"  可视化已保存: {output_dir / f'{source.stem}_result.jpg'}")


def test_directory(model, source_dir: Path, conf: float, save_visual: bool, output_dir: Path):
    """测试目录下的所有图片。"""
    print(f"\n测试目录: {source_dir}")
    image_files = list(source_dir.glob("*.jpg")) + list(source_dir.glob("*.png"))

    if not image_files:
        print(f"  未找到图片文件")
        return

    print(f"  找到 {len(image_files)} 张图片")

    total_persons = 0
    for img_path in sorted(image_files):
        test_single_image(model, img_path, conf, save_visual, output_dir)
        results = model.predict(source=str(img_path), conf=conf, imgsz=640, verbose=False)
        for result in results:
            total_persons += len(result.boxes)

    print(f"\n汇总: {len(image_files)} 张图片, 共检测到 {total_persons} 个人")


def main():
    args = parse_args()

    try:
        from ultralytics import YOLO
    except ImportError:
        print("错误: 未安装 ultralytics，请先运行: pip install ultralytics")
        sys.exit(1)

    # 检查模型
    weights_path = Path(args.weights)
    if not weights_path.exists():
        print(f"错误: 模型不存在: {weights_path}")
        sys.exit(1)

    print(f"加载模型: {weights_path}")
    model = YOLO(str(weights_path))

    source = Path(args.source)
    if not source.exists():
        print(f"错误: 测试源不存在: {source}")
        sys.exit(1)

    output_dir = Path(args.output_dir)

    if source.is_file():
        # 单张图片
        if source.suffix.lower() in ['.mp4', '.avi', '.mov', '.mkv']:
            print(f"\n测试视频: {source}")
            results = model.predict(
                source=str(source),
                conf=args.conf,
                imgsz=args.imgsz,
                save=args.save_visual,
                project=str(output_dir),
                name="video_test",
                exist_ok=True,
            )
            print(f"  结果已保存: {output_dir / 'video_test'}")
        else:
            test_single_image(model, source, args.conf, args.save_visual, output_dir)
    elif source.is_dir():
        test_directory(model, source, args.conf, args.save_visual, output_dir)


if __name__ == "__main__":
    main()
