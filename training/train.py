from __future__ import annotations

import argparse
import random
from pathlib import Path

import torch
import torch.nn.functional as F
from torch.utils.data import DataLoader

from dataset import PoseSequenceDataset, group_by_video, load_records
from model import ConvTinyTransformer


def parse_args() -> argparse.Namespace:
    parser = argparse.ArgumentParser()
    parser.add_argument("--data", required=True, help="Path to one samples.json or a label root directory")
    parser.add_argument("--seq-len", type=int, default=32)
    parser.add_argument("--stride", type=int, default=4)
    parser.add_argument("--epochs", type=int, default=20)
    parser.add_argument("--batch-size", type=int, default=16)
    parser.add_argument("--lr", type=float, default=5e-4)
    parser.add_argument("--weight-decay", type=float, default=5e-4)
    parser.add_argument("--val-ratio", type=float, default=0.2)
    parser.add_argument("--split-seed", type=int, default=42)
    parser.add_argument("--patience", type=int, default=10)
    parser.add_argument("--save-dir", default="ai_sport/training/checkpoints")
    return parser.parse_args()


def compute_loss(
    outputs: dict[str, torch.Tensor],
    action_target: torch.Tensor,
    stage_target: torch.Tensor,
    stage_weights: torch.Tensor | None = None,
) -> tuple[torch.Tensor, dict[str, float]]:
    action_loss = F.cross_entropy(outputs["action_logits"], action_target)
    stage_loss = F.cross_entropy(
        outputs["stage_logits"].reshape(-1, outputs["stage_logits"].size(-1)),
        stage_target.reshape(-1),
        weight=stage_weights,
    )
    loss = 0.4 * action_loss + 0.6 * stage_loss
    return loss, {
        "action_loss": float(action_loss.detach().cpu()),
        "stage_loss": float(stage_loss.detach().cpu()),
    }


def main() -> None:
    args = parse_args()
    device = torch.device("cpu")

    records = load_records(args.data)
    videos = sorted(group_by_video(records))
    if len(videos) < 2:
        raise ValueError("At least two videos are required for a video-level split")

    rng = random.Random(args.split_seed)
    rng.shuffle(videos)
    val_video_count = max(1, round(len(videos) * args.val_ratio))
    val_video_ids = set(videos[:val_video_count])
    train_video_ids = set(videos[val_video_count:])

    train_set = PoseSequenceDataset(
        data_path=args.data,
        seq_len=args.seq_len,
        stride=args.stride,
        video_ids=train_video_ids,
    )
    val_set = PoseSequenceDataset(
        data_path=args.data,
        seq_len=args.seq_len,
        stride=args.stride,
        video_ids=val_video_ids,
    )

    print(
        f"video_split train_videos={len(train_video_ids)} "
        f"val_videos={len(val_video_ids)} "
        f"train_windows={len(train_set)} val_windows={len(val_set)}"
    )

    # Background frames are common at the beginning/end of videos. Use a
    # gentle inverse-frequency weight so the model still learns up/down
    # boundaries without making every noisy frame look like motion.
    stage_counts = torch.zeros(4, dtype=torch.float32)
    for sample in train_set.samples:
        stage_counts += torch.bincount(sample["stage"], minlength=4).float()
    stage_weights = torch.sqrt(stage_counts.sum() / stage_counts.clamp_min(1.0))
    stage_weights = stage_weights / stage_weights.mean().clamp_min(1e-6)
    stage_weights = stage_weights.clamp(max=2.5)
    stage_weights = stage_weights / stage_weights.mean().clamp_min(1e-6)
    print(
        "stage_counts=" + ",".join(str(int(value)) for value in stage_counts.tolist())
        + " stage_weights="
        + ",".join(f"{value:.3f}" for value in stage_weights.tolist())
    )

    train_loader = DataLoader(train_set, batch_size=args.batch_size, shuffle=True)
    val_loader = DataLoader(val_set, batch_size=args.batch_size, shuffle=False)

    model = ConvTinyTransformer(
        input_dim=55,
        seq_len=args.seq_len,
        d_model=96,
        num_heads=4,
        num_layers=2,
        mlp_ratio=2.0,
        dropout=0.15,
        num_action_classes=3,
        num_stage_classes=4,
    ).to(device)

    optimizer = torch.optim.AdamW(
        model.parameters(),
        lr=args.lr,
        weight_decay=args.weight_decay,
    )

    save_dir = Path(args.save_dir)
    save_dir.mkdir(parents=True, exist_ok=True)

    best_selection_score = float("-inf")
    bad_epochs = 0
    for epoch in range(1, args.epochs + 1):
        model.train()
        train_loss = 0.0
        for batch in train_loader:
            x = batch["x"].to(device)
            action = batch["action"].to(device)
            stage = batch["stage"].to(device)

            optimizer.zero_grad()
            outputs = model(x)
            loss, _ = compute_loss(outputs, action, stage, stage_weights=stage_weights)
            loss.backward()
            optimizer.step()
            train_loss += float(loss.detach().cpu())

        train_loss /= max(1, len(train_loader))

        model.eval()
        val_loss = 0.0
        correct_action = 0
        total_action = 0
        correct_stage = 0
        total_stage = 0
        stage_correct_by_class = torch.zeros(4, dtype=torch.float32)
        stage_total_by_class = torch.zeros(4, dtype=torch.float32)
        active_stage_correct = 0
        active_stage_total = 0
        with torch.no_grad():
            for batch in val_loader:
                x = batch["x"].to(device)
                action = batch["action"].to(device)
                stage = batch["stage"].to(device)
                outputs = model(x)
                loss, _ = compute_loss(outputs, action, stage, stage_weights=stage_weights)
                val_loss += float(loss.detach().cpu())

                pred_action = outputs["action_logits"].argmax(dim=-1)
                correct_action += int((pred_action == action).sum().cpu())
                total_action += int(action.numel())
                pred_stage = outputs["stage_logits"].argmax(dim=-1)
                correct_stage += int((pred_stage == stage).sum().cpu())
                total_stage += int(stage.numel())
                for class_id in range(4):
                    mask = stage == class_id
                    stage_total_by_class[class_id] += mask.sum().cpu()
                    stage_correct_by_class[class_id] += ((pred_stage == class_id) & mask).sum().cpu()
                active_mask = stage != 0
                active_stage_total += int(active_mask.sum().cpu())
                active_stage_correct += int(((pred_stage == stage) & active_mask).sum().cpu())

        val_loss /= max(1, len(val_loader))
        action_acc = correct_action / max(1, total_action)
        stage_acc = correct_stage / max(1, total_stage)
        active_stage_acc = active_stage_correct / max(1, active_stage_total)
        stage_balanced_acc = float(
            (stage_correct_by_class / stage_total_by_class.clamp_min(1.0)).mean()
        )
        # Overall stage accuracy is dominated by background frames. Select the
        # checkpoint using active-stage quality so it cannot collapse to all-bg.
        selection_score = 0.70 * active_stage_acc + 0.30 * stage_balanced_acc - 0.05 * val_loss

        print(
            f"epoch={epoch:03d} "
            f"train_loss={train_loss:.4f} "
            f"val_loss={val_loss:.4f} "
            f"val_action_acc={action_acc:.4f} "
            f"val_stage_acc={stage_acc:.4f} "
            f"val_active_stage_acc={active_stage_acc:.4f} "
            f"val_stage_balanced_acc={stage_balanced_acc:.4f}"
        )

        if selection_score > best_selection_score:
            best_selection_score = selection_score
            bad_epochs = 0
            ckpt_path = save_dir / "best_conv_tiny_transformer.pt"
            torch.save(
                {
                    "model_state": model.state_dict(),
                    "seq_len": args.seq_len,
                    "input_dim": 55,
                },
                ckpt_path,
            )
            print(f"saved: {ckpt_path}")
        else:
            bad_epochs += 1
            if bad_epochs >= args.patience:
                print(
                    f"early_stop epoch={epoch:03d} best_selection_score={best_selection_score:.4f} "
                    f"patience={args.patience}"
                )
                break


if __name__ == "__main__":
    main()
