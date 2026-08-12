# -*- coding: utf-8 -*-
"""
export_train.py — 将已标注数据导出为 ms-swift 训练格式

用法:
    python export_train.py
    python export_train.py --ratio 0.9          # 自定义训练集比例
    python export_train.py --out_suffix _v2      # 输出文件加后缀

输出:
    data/train_new.jsonl  — 训练集
    data/val_new.jsonl    — 验证集
"""

import argparse
import json
import random
import sys
from pathlib import Path

# ============ 路径配置 ============
SCRIPT_DIR = Path(__file__).resolve().parent
DATA_DIR = SCRIPT_DIR / "data"
TO_LABEL_PATH = DATA_DIR / "to_label.jsonl"

SYSTEM_TEXT = (
    "You are a professional on-device AI sports coach for AI Sport. "
    "Answer grounded only in the image and measured context."
)


def load_labeled_entries() -> list:
    """从 to_label.jsonl 加载已标注条目。"""
    if not TO_LABEL_PATH.exists():
        print(f"[ERROR] 未找到 {TO_LABEL_PATH}")
        print("  请先运行: python prepare_data.py")
        sys.exit(1)

    entries = []
    with open(TO_LABEL_PATH, encoding="utf-8") as f:
        for line in f:
            line = line.strip()
            if not line:
                continue
            try:
                entry = json.loads(line)
                if entry.get("status") == "labeled":
                    entries.append(entry)
            except json.JSONDecodeError:
                continue

    return entries


def build_image_tokens(image_count: int) -> str:
    """生成 <image> 占位符前缀。"""
    return "<image>" * max(1, image_count)


def normalize_assistant_response(entry: dict) -> str:
    """标准化 assistant 回复内容。

    对于 Task1 (report)：确保是合法 JSON 字符串
    对于 Task2 (coach_qa)：确保是纯文本
    """
    raw = entry.get("assistant", "").strip()
    task = entry.get("task", "report")

    if task == "report":
        # 尝试提取 JSON 块
        text = raw
        if "```" in text:
            lines = text.split("\n")
            json_lines = []
            in_block = False
            for line in lines:
                stripped = line.strip()
                if stripped.startswith("```"):
                    in_block = not in_block
                    continue
                if in_block:
                    json_lines.append(line)
            if json_lines:
                text = "\n".join(json_lines)

        start = text.find("{")
        end = text.rfind("}")
        if start >= 0 and end > start:
            json_str = text[start:end + 1]
            try:
                # 重新格式化确保合法 JSON
                obj = json.loads(json_str)
                return json.dumps(obj, ensure_ascii=False, indent=1)
            except json.JSONDecodeError:
                return json_str
        return raw

    return raw


def convert_to_train_format(entry: dict) -> dict:
    """将 to_label.jsonl 条目转换为 ms-swift 训练格式。

    输出格式与现有 train.jsonl 完全一致：
    {
        "messages": [
            {"role": "system", "content": "..."},
            {"role": "user", "content": "<image>..."},
            {"role": "assistant", "content": "..."}
        ],
        "images": ["images/..."],
        "task": "report" | "coach_qa",
        "reviewed": true
    }
    """
    task = entry.get("task", "report")

    # 确定图片列表和数量
    # 对于 report 任务，优先使用 frame_paths（多帧训练更有价值）
    if task == "report" and entry.get("frame_paths"):
        images = entry["frame_paths"]
    else:
        images = entry.get("images", [])

    # 构建 user content：<image> 前缀 + user_prompt
    image_tokens = build_image_tokens(len(images))
    user_content = image_tokens + entry.get("user_prompt", "")

    # 标准化 assistant 回复
    assistant_content = normalize_assistant_response(entry)

    # 构建训练样本
    sample = {
        "messages": [
            {"role": "system", "content": SYSTEM_TEXT},
            {"role": "user", "content": user_content},
            {"role": "assistant", "content": assistant_content},
        ],
        "images": [p.replace("\\", "/") for p in images],
        "task": task,
        "reviewed": True,
    }

    return sample


def validate_sample(sample: dict) -> bool:
    """基本格式校验。"""
    messages = sample.get("messages", [])
    if len(messages) != 3:
        return False

    roles = [m.get("role") for m in messages]
    if roles != ["system", "user", "assistant"]:
        return False

    # user content 必须包含 <image>
    user_content = messages[1].get("content", "")
    if "<image>" not in user_content:
        return False

    # assistant 不能为空
    assistant_content = messages[2].get("content", "").strip()
    if not assistant_content or assistant_content.startswith("TODO"):
        return False

    # Task1 的 assistant 必须是合法 JSON
    if sample.get("task") == "report":
        try:
            start = assistant_content.find("{")
            end = assistant_content.rfind("}")
            if start < 0 or end <= start:
                return False
            json.loads(assistant_content[start:end + 1])
        except json.JSONDecodeError:
            return False

    # images 不能为空
    if not sample.get("images"):
        return False

    return True


def main():
    parser = argparse.ArgumentParser(description="导出已标注数据为 ms-swift 训练格式")
    parser.add_argument("--ratio", type=float, default=0.85,
                        help="训练集比例 (默认 0.85)")
    parser.add_argument("--out_suffix", type=str, default="",
                        help="输出文件后缀 (例如 _v2)")
    parser.add_argument("--seed", type=int, default=42,
                        help="随机种子")
    args = parser.parse_args()

    print("=" * 60)
    print("  导出训练数据")
    print("=" * 60)

    # 加载已标注条目
    entries = load_labeled_entries()
    if not entries:
        print("\n[ERROR] 没有已标注的条目。")
        print("  请先运行: python label_with_llm.py")
        sys.exit(1)

    print(f"\n  已标注条目: {len(entries)}")

    # 转换格式
    samples = []
    invalid = []
    for entry in entries:
        sample = convert_to_train_format(entry)
        if validate_sample(sample):
            samples.append(sample)
        else:
            invalid.append(entry.get("id", "unknown"))

    if invalid:
        print(f"\n  [WARN] {len(invalid)} 条未通过校验，已跳过:")
        for eid in invalid[:10]:
            print(f"    - {eid}")
        if len(invalid) > 10:
            print(f"    ... 共 {len(invalid)} 条")

    if not samples:
        print("\n[ERROR] 没有通过校验的样本。")
        sys.exit(1)

    # 按任务类型统计
    report_count = sum(1 for s in samples if s["task"] == "report")
    qa_count = sum(1 for s in samples if s["task"] == "coach_qa")
    print(f"\n  有效样本: {len(samples)}")
    print(f"    - report:    {report_count}")
    print(f"    - coach_qa:  {qa_count}")

    # 划分 train/val
    random.seed(args.seed)
    random.shuffle(samples)

    split_idx = max(1, int(len(samples) * args.ratio))
    train_samples = samples[:split_idx]
    val_samples = samples[split_idx:]

    # 确保 val 至少有 1 条
    if not val_samples and len(train_samples) > 1:
        val_samples = [train_samples.pop()]

    print(f"\n  训练集: {len(train_samples)} 条")
    print(f"  验证集: {len(val_samples)} 条")

    # 写出
    suffix = args.out_suffix
    train_path = DATA_DIR / f"train_new{suffix}.jsonl"
    val_path = DATA_DIR / f"val_new{suffix}.jsonl"

    DATA_DIR.mkdir(parents=True, exist_ok=True)

    with open(train_path, "w", encoding="utf-8") as f:
        for s in train_samples:
            f.write(json.dumps(s, ensure_ascii=False) + "\n")

    with open(val_path, "w", encoding="utf-8") as f:
        for s in val_samples:
            f.write(json.dumps(s, ensure_ascii=False) + "\n")

    print(f"\n  输出文件:")
    print(f"    {train_path}")
    print(f"    {val_path}")

    # 格式对比提示
    print(f"\n提示:")
    print(f"  - 生成的格式与现有 data/train.jsonl 完全兼容")
    print(f"  - 如需合并到现有训练集，手动追加即可")
    print(f"  - 图片路径相对于 data/ 目录")
    print(f"  - 训练前确保 data/images/ 下所有图片存在")


if __name__ == "__main__":
    main()
