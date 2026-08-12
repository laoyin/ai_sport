"""
训练后导出 YOLO-Pose 模型为 ONNX 格式

用法:
  python training/yolo_pose_train/export_onnx.py
  python training/yolo_pose_train/export_onnx.py --weights runs/yolo_pose/train/weights/best.pt
  python training/yolo_pose_train/export_onnx.py --opset 17 --simplify
"""

from __future__ import annotations

import argparse
import sys
from pathlib import Path

PROJECT_ROOT = Path(__file__).parent.parent.parent
DEFAULT_WEIGHTS = PROJECT_ROOT / "runs" / "yolo_pose" / "train" / "weights" / "best.pt"
OUTPUT_PATH     = PROJECT_ROOT / "yolo26n-pose-finetuned.onnx"


def parse_args():
    p = argparse.ArgumentParser(description="导出 YOLO-Pose 为 ONNX")
    p.add_argument("--weights",  default=str(DEFAULT_WEIGHTS), help="训练好的 .pt 权重路径")
    p.add_argument("--output",   default=str(OUTPUT_PATH),     help="输出 ONNX 路径")
    p.add_argument("--opset",    type=int, default=17,         help="ONNX opset 版本")
    p.add_argument("--simplify", action="store_true",          help="使用 onnxsim 简化模型")
    p.add_argument("--imgsz",    type=int, default=640,        help="导出图片尺寸")
    p.add_argument("--half",     action="store_true",          help="FP16 半精度导出")
    return p.parse_args()


def main():
    args = parse_args()

    try:
        from ultralytics import YOLO
    except ImportError:
        print("错误: 未安装 ultralytics，请先运行: pip install ultralytics")
        sys.exit(1)

    weights_path = Path(args.weights)
    if not weights_path.exists():
        print(f"错误: 权重文件不存在: {weights_path}")
        print("请先训练模型，或指定正确的权重路径")
        sys.exit(1)

    print(f"加载权重: {weights_path}")
    model = YOLO(str(weights_path))

    print(f"导出 ONNX: {args.output}")
    export_path = model.export(
        format="onnx",
        imgsz=args.imgsz,
        opset=args.opset,
        simplify=args.simplify,
        half=args.half,
    )

    # 移动到目标路径
    export_path = Path(export_path)
    target_path = Path(args.output)
    if export_path != target_path:
        target_path.parent.mkdir(parents=True, exist_ok=True)
        export_path.replace(target_path)

    print(f"\n导出完成!")
    print(f"  ONNX 模型: {target_path}")
    print(f"  文件大小: {target_path.stat().st_size / 1024 / 1024:.1f} MB")
    print()
    print("下一步: 转换为 MNN")
    print(f"  使用 MNNConvert 工具:")
    print(f"  MNNConvert -f ONNX --modelFile {target_path} --MNNModel yolo26n-pose-finetuned.mnn --bizCode AI_SPORT")


if __name__ == "__main__":
    main()
