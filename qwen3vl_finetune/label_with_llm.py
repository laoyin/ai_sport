# -*- coding: utf-8 -*-
"""
label_with_llm.py — 调用多模态大模型对 to_label.jsonl 中 pending 条目进行自动标注

用法:
    # 先编辑下方 CONFIG 配置区，填入你的 API key 和模型名称
    python label_with_llm.py

支持:
    - 任何 OpenAI 兼容 API（通义千问、Dashscope、vLLM、Ollama、OpenAI 等）
    - 多模态图文输入（base64 编码图片）
    - 断点续跑（已标注的不重复调用）
    - 失败自动重试（最多 3 次）
"""

import base64
import json
import os
import sys
import time
from pathlib import Path

try:
    import urllib.request
    import urllib.error
except ImportError:
    pass

# ============ CONFIG：在此配置你的大模型 API ============

API_CONFIG = {
    # API 地址（OpenAI 兼容格式）
    # 通义千问 Dashscope:  https://dashscope.aliyuncs.com/compatible-mode/v1
    # OpenAI:             https://api.openai.com/v1
    # 本地 Ollama:        http://localhost:11434/v1
    # 本地 vLLM:          http://localhost:8000/v1
    "base_url": os.environ.get("LLM_BASE_URL", "https://dashscope.aliyuncs.com/compatible-mode/v1"),

    # 模型名称
    # 通义千问: qwen-vl-max / qwen-vl-plus
    # OpenAI:   gpt-4o / gpt-4o-mini
    # Ollama:   llava / bakllava
    "model": os.environ.get("LLM_MODEL", "qwen-vl-max"),

    # API Key（也可通过环境变量 LLM_API_KEY 设置）
    "api_key": os.environ.get("LLM_API_KEY", ""),

    # 每次请求间隔（秒），避免触发限流
    "request_interval": 2.0,

    # 失败重试次数
    "max_retries": 3,

    # 请求超时（秒）
    "timeout": 120,
}

# ============ 路径配置 ============
SCRIPT_DIR = Path(__file__).resolve().parent
DATA_DIR = SCRIPT_DIR / "data"
TO_LABEL_PATH = DATA_DIR / "to_label.jsonl"

SYSTEM_TEXT = (
    "You are a professional on-device AI sports coach for AI Sport. "
    "Answer grounded only in the image and measured context."
)


def encode_image_base64(image_path: Path) -> str:
    """将图片编码为 base64。"""
    with open(str(image_path), "rb") as f:
        return base64.b64encode(f.read()).decode("utf-8")


def get_image_mime_type(image_path: Path) -> str:
    """根据扩展名返回 MIME 类型。"""
    ext = image_path.suffix.lower()
    mime_map = {
        ".jpg": "image/jpeg",
        ".jpeg": "image/jpeg",
        ".png": "image/png",
        ".bmp": "image/bmp",
        ".webp": "image/webp",
    }
    return mime_map.get(ext, "image/jpeg")


def build_messages(entry: dict, data_dir: Path) -> list:
    """构建 OpenAI Chat Completion 格式的 messages。"""
    messages = [
        {"role": "system", "content": SYSTEM_TEXT},
    ]

    # 构建 user content（多模态：图片 + 文本）
    user_content = []

    # 添加图片
    image_paths = entry.get("images", [])
    # 对于 report 任务，优先使用 frame_paths（多帧）；否则用 contact sheet
    if entry.get("task") == "report" and entry.get("frame_paths"):
        # 最多使用 6 帧，避免 token 超限
        frame_paths = entry["frame_paths"][:6]
        for fp in frame_paths:
            abs_path = data_dir / fp
            if abs_path.exists():
                b64 = encode_image_base64(abs_path)
                mime = get_image_mime_type(abs_path)
                user_content.append({
                    "type": "image_url",
                    "image_url": {"url": f"data:{mime};base64,{b64}"}
                })
    else:
        # 使用 contact sheet
        for img_rel in image_paths:
            abs_path = data_dir / img_rel
            if abs_path.exists():
                b64 = encode_image_base64(abs_path)
                mime = get_image_mime_type(abs_path)
                user_content.append({
                    "type": "image_url",
                    "image_url": {"url": f"data:{mime};base64,{b64}"}
                })

    # 添加文本 prompt
    user_content.append({
        "type": "text",
        "text": entry.get("user_prompt", "")
    })

    messages.append({"role": "user", "content": user_content})
    return messages


def call_llm(messages: list) -> str:
    """调用 OpenAI 兼容 API，返回 assistant 的文本回复。"""
    config = API_CONFIG
    url = f"{config['base_url'].rstrip('/')}/chat/completions"

    payload = {
        "model": config["model"],
        "messages": messages,
        "max_tokens": 2048,
        "temperature": 0.3,
    }

    headers = {
        "Content-Type": "application/json",
    }
    if config["api_key"]:
        headers["Authorization"] = f"Bearer {config['api_key']}"

    data = json.dumps(payload).encode("utf-8")
    req = urllib.request.Request(url, data=data, headers=headers, method="POST")

    try:
        with urllib.request.urlopen(req, timeout=config["timeout"]) as resp:
            result = json.loads(resp.read().decode("utf-8"))
            choices = result.get("choices", [])
            if choices:
                return choices[0].get("message", {}).get("content", "").strip()
            return ""
    except urllib.error.HTTPError as e:
        body = ""
        try:
            body = e.read().decode("utf-8", errors="replace")[:500]
        except Exception:
            pass
        raise RuntimeError(f"HTTP {e.code}: {body}")
    except urllib.error.URLError as e:
        raise RuntimeError(f"网络错误: {e.reason}")
    except Exception as e:
        raise RuntimeError(f"请求失败: {e}")


def validate_report_response(response: str) -> bool:
    """验证 Task1 战报回复是否为合法 JSON。"""
    # 尝试提取 JSON 块
    text = response.strip()
    if text.startswith("```"):
        # 去掉 markdown 代码块
        lines = text.split("\n")
        json_lines = []
        in_block = False
        for line in lines:
            if line.strip().startswith("```"):
                in_block = not in_block
                continue
            if in_block:
                json_lines.append(line)
        text = "\n".join(json_lines)

    start = text.find("{")
    end = text.rfind("}")
    if start < 0 or end <= start:
        return False

    try:
        json.loads(text[start:end + 1])
        return True
    except json.JSONDecodeError:
        return False


def load_to_label() -> list:
    """加载 to_label.jsonl。"""
    if not TO_LABEL_PATH.exists():
        return []
    entries = []
    with open(TO_LABEL_PATH, encoding="utf-8") as f:
        for line in f:
            line = line.strip()
            if line:
                try:
                    entries.append(json.loads(line))
                except json.JSONDecodeError:
                    continue
    return entries


def save_to_label(entries: list):
    """保存 to_label.jsonl。"""
    with open(TO_LABEL_PATH, "w", encoding="utf-8") as f:
        for entry in entries:
            f.write(json.dumps(entry, ensure_ascii=False) + "\n")


def main():
    print("=" * 60)
    print("  LLM 自动标注工具")
    print("=" * 60)

    config = API_CONFIG
    if not config["api_key"]:
        print("\n[ERROR] 未配置 API Key！")
        print("  请设置环境变量: $env:LLM_API_KEY='your-key'")
        print("  或直接编辑脚本中的 API_CONFIG['api_key']")
        sys.exit(1)

    print(f"\n  API: {config['base_url']}")
    print(f"  模型: {config['model']}")

    # 加载数据
    entries = load_to_label()
    if not entries:
        print(f"\n[ERROR] 未找到 {TO_LABEL_PATH}")
        print("  请先运行: python prepare_data.py")
        sys.exit(1)

    pending = [e for e in entries if e.get("status") == "pending"]
    labeled = [e for e in entries if e.get("status") == "labeled"]

    print(f"\n  总条目: {len(entries)}")
    print(f"  待标注: {len(pending)}")
    print(f"  已标注: {len(labeled)}")

    if not pending:
        print("\n[INFO] 所有条目已标注，无需处理。")
        return

    # 开始标注
    print(f"\n开始标注 {len(pending)} 条...\n")
    success_count = 0
    fail_count = 0

    for i, entry in enumerate(pending):
        entry_id = entry.get("id", f"unknown_{i}")
        task = entry.get("task", "unknown")
        print(f"  [{i + 1}/{len(pending)}] {entry_id} ({task})...", end=" ", flush=True)

        # 构建 messages
        try:
            messages = build_messages(entry, DATA_DIR)
        except Exception as e:
            print(f"构建消息失败: {e}")
            fail_count += 1
            continue

        # 调用 LLM（带重试）
        response = None
        last_error = None
        for attempt in range(config["max_retries"]):
            try:
                response = call_llm(messages)
                if response:
                    break
            except Exception as e:
                last_error = e
                if attempt < config["max_retries"] - 1:
                    wait = (attempt + 1) * 3
                    print(f"重试({attempt + 1}/{config['max_retries']}, {wait}s)...", end=" ", flush=True)
                    time.sleep(wait)

        if not response:
            print(f"失败: {last_error}")
            fail_count += 1
            continue

        # 验证回复
        if task == "report" and not validate_report_response(response):
            print(f"回复非合法JSON，保存原始回复供人工审核")

        # 更新条目
        entry["assistant"] = response
        entry["status"] = "labeled"
        success_count += 1
        print(f"OK ({len(response)} chars)")

        # 每处理 5 条保存一次（断点续跑）
        if (i + 1) % 5 == 0:
            save_to_label(entries)

        # 限流间隔
        if i < len(pending) - 1:
            time.sleep(config["request_interval"])

    # 最终保存
    save_to_label(entries)

    # 统计
    final_pending = sum(1 for e in entries if e.get("status") == "pending")
    final_labeled = sum(1 for e in entries if e.get("status") == "labeled")

    print(f"\n{'=' * 60}")
    print(f"  标注完成！")
    print(f"  本次成功: {success_count}")
    print(f"  本次失败: {fail_count}")
    print(f"  总计已标注: {final_labeled}")
    print(f"  剩余待标注: {final_pending}")
    print(f"\n下一步: python export_train.py")


if __name__ == "__main__":
    main()
