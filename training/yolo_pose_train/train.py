"""
YOLO26n-Pose 微调训练脚本

使用 ultralytics YOLO API 对 yolo26n-pose 模型进行微调。

前置步骤:
  1. pip install ultralytics
  2. python training/yolo_pose_train/prepare_dataset.py

用法:
  python training/yolo_pose_train/train.py
  python training/yolo_pose_train/train.py --epochs 100 --batch 16 --imgsz 640
  python training/yolo_pose_train/train.py --resume   # 从上次中断恢复
"""

from __future__ import annotations

import argparse
import sys
from pathlib import Path

# 确保能找到 ultralytics
PROJECT_ROOT = Path(__file__).parent.parent.parent
MODEL_PATH   = PROJECT_ROOT / "yolo26n-pose.pt"
DATASET_YAML = PROJECT_ROOT / "yolo_pose_dataset" / "dataset.yaml"
RUNS_DIR     = PROJECT_ROOT / "runs" / "yolo_pose"


def parse_args():
    p = argparse.ArgumentParser(description="YOLO26n-Pose 微调训练")
    p.add_argument("--model",    default=str(MODEL_PATH),   help="预训练模型路径 (.pt)")
    p.add_argument("--data",     default=str(DATASET_YAML), help="dataset.yaml 路径")
    p.add_argument("--epochs",   type=int, default=100,     help="训练轮数")
    p.add_argument("--batch",    type=int, default=16,      help="batch size")
    p.add_argument("--imgsz",    type=int, default=640,     help="输入图片尺寸")
    p.add_argument("--device",   default="0",               help="训练设备 (0=cuda:0, cpu)")
    p.add_argument("--workers",  type=int, default=4,       help="数据加载线程数")
    p.add_argument("--patience", type=int, default=20,      help="early stop 耐心值")
    p.add_argument("--project",  default=str(RUNS_DIR),     help="输出目录")
    p.add_argument("--name",     default="train",           help="实验名称")
    p.add_argument("--resume",   action="store_true",       help="从上次中断恢复训练")
    p.add_argument("--lr0",      type=float, default=0.01,  help="初始学习率 (SGD)")
    p.add_argument("--lrf",      type=float, default=0.01,  help="最终学习率系数 (lr0 * lrf)")
    p.add_argument("--optimizer",default="SGD",             help="优化器: SGD / Adam / AdamW")
    p.add_argument("--augment",  action="store_true",       help="启用数据增强")
    p.add_argument("--freeze",   type=int, default=10,      help="冻结 backbone 前 N 层 (0=不冻结)")
    return p.parse_args()


def main():
    args = parse_args()

    try:
        from ultralytics import YOLO
    except ImportError:
        print("=" * 60)
        print("错误: 未安装 ultralytics")
        print()
        print("请先安装:")
        print("  pip install ultralytics")
        print()
        print("如果有 GPU 还需要安装对应 CUDA 版本的 PyTorch:")
        print("  pip install torch torchvision --index-url https://download.pytorch.org/whl/cu121")
        print("=" * 60)
        sys.exit(1)

    # 检查数据集
    data_path = Path(args.data)
    if not data_path.exists():
        print(f"错误: 数据集不存在: {data_path}")
        print("请先运行: python training/yolo_pose_train/prepare_dataset.py")
        sys.exit(1)

    # 加载模型
    print(f"加载模型: {args.model}")
    model = YOLO(args.model)

    # 训练参数
    train_kwargs = dict(
        data=str(data_path),
        epochs=args.epochs,
        batch=args.batch,
        imgsz=args.imgsz,
        device=args.device,
        workers=args.workers,
        patience=args.patience,
        project=args.project,
        name=args.name,
        exist_ok=True,
        # 学习率
        lr0=args.lr0,
        lrf=args.lrf,
        optimizer=args.optimizer,
        # 冻结 backbone (微调时推荐冻结前几层)
        freeze=args.freeze,
        # 数据增强 (小数据集建议适度)
        augment=args.augment,
        # 保存
        save=True,
        save_period=10,  # 每 10 个 epoch 保存一次
        # 可视化
        plots=True,
        verbose=True,
    )

    if args.resume:
        # 恢复训练
        print("恢复训练...")
        results = model.train(resume=True)
    else:
        print("\n" + "=" * 60)
        print("YOLO26n-Pose 微调训练")
        print("=" * 60)
        print(f"  模型:     {args.model}")
        print(f"  数据集:   {data_path}")
        print(f"  epochs:   {args.epochs}")
        print(f"  batch:    {args.batch}")
        print(f"  imgsz:    {args.imgsz}")
        print(f"  device:   {args.device}")
        print(f"  optimizer:{args.optimizer}")
        print(f"  lr0:      {args.lr0}")
        print(f"  freeze:   {args.freeze} 层")
        print(f"  输出目录: {args.project}/{args.name}")
        print("=" * 60 + "\n")

        results = model.train(**train_kwargs)

    print("\n训练完成!")
    print(f"最佳模型: {args.project}/{args.name}/weights/best.pt")
    print(f"最后模型: {args.project}/{args.name}/weights/last.pt")


if __name__ == "__main__":
    main()
