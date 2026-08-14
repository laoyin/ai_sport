# -*- coding: utf-8 -*-
"""
shrink_prompts.py — 训练数据 prompt token 精简（一次性转换脚本）

背景:
    实时教练场景下，原 user prompt（规则段落 + 双段 pipeline 上下文 + 引擎名等）
    约 350~400 tokens，prefill 太慢。本脚本按人工标注 assistant 实际引用的信息，
    将 prompt 压缩为 "schema + 一行 ctx (+ events)" 格式（约 90~120 tokens），
    并把 assistant JSON 压成单行（减少 decode tokens）。

只保留 assistant 标注真正用到的信息:
    sport / reps / stage / conf / quality / debug / events(时间+事件+严重度+证据)

删除:
    角色自述、Rules 段落、pose_engine 模型名、placeholder_pose、
    keyframe_score（与 conf 重复）、重复的 stage_hint、"Important rules" 段落

用法:
    python shrink_prompts.py

处理文件:
    annotation/drafts.json      web 标注草稿（user 精简 + assistant 压单行）
    annotation/seed_samples.json 初始种子（同上）
    data/train.jsonl            训练集（system 精简 + user 精简 + assistant 压单行）
    data/seed_examples.jsonl    种子训练集（同上）
"""

import json
import re
from pathlib import Path

HERE = Path(__file__).resolve().parent
DATA_DIR = HERE / "data"
ANNOTATION_DIR = HERE / "annotation"

# ============ 精简后的模板（与 App SportAnalyzer.kt / server.py 保持一致） ============

SYSTEM_TEXT = "端侧AI运动教练：只依据图像与实测ctx回答，中文简短，不编造诊断与次数。"

REPORT_SCHEMA = (
    '分析动作，只输出JSON:'
    '{"sport_type":"squat|jumping_jack|push_up|lunge|plank|running|yoga|unknown",'
    '"pose_quality":"excellent|good|fair|needs_attention|unknown",'
    '"highlight":"简短中文","risk_tip":"简短中文","confidence":0.0}'
)

COACH_QA_RULES = "两句内中文回答，给一条具体纠正；身体不完整则提示全身入镜。"


# ============ 解析与压缩 ============

def rx(text: str, pattern: str, default: str = "") -> str:
    m = re.search(pattern, text)
    return m.group(1).strip() if m else default


def compact_assistant(text: str) -> str:
    """assistant JSON 压成单行紧凑格式；纯文本则原样去除首尾空白。"""
    t = text.strip()
    start, end = t.find("{"), t.rfind("}")
    if start >= 0 and end > start:
        try:
            obj = json.loads(t[start:end + 1])
            return json.dumps(obj, ensure_ascii=False, separators=(",", ":"))
        except json.JSONDecodeError:
            pass
    return t


def parse_events(text: str) -> list:
    """提取实时教练事件行: - 5.2s: squat_knee_valgus, severity=0.62, <证据>"""
    events = []
    for m in re.finditer(r"- ([\d.]+)s: (\S+), severity=([\d.]+), (.+)", text):
        events.append(f"{m.group(1)}s {m.group(2)} sev={m.group(3)} {m.group(4).strip()}")
    return events


def shrink_report(text: str) -> str:
    sport = rx(text, r"inferred_sport_type:\s*(\S+)")
    reps = rx(text, r"inferred_repetition_count:\s*(\S+)")
    stage = rx(text, r"inferred_stage_hint:\s*(\S+)")
    conf_raw = rx(text, r"inferred_confidence:\s*(\S+)")
    quality = rx(text, r"pose_quality_hint:\s*(\S+)")
    debug = rx(text, r"inferred_debug:\s*(.+)")

    conf = f"{float(conf_raw):.2f}" if conf_raw else ""
    parts = [f"sport={sport}", f"reps={reps}", f"stage={stage}", f"conf={conf}"]
    if quality:
        parts.append(f"quality={quality}")
    if debug:
        parts.append(f"debug={debug}")

    out = REPORT_SCHEMA + "\nctx:" + ",".join(parts)
    events = parse_events(text)
    if events:
        out += "\nevents:" + ";".join(events)
    return out


def shrink_coach_qa(text: str) -> str:
    question = rx(text, r"User question:\s*(.+)").replace("<image>", "").strip()
    ctx_raw = rx(text, r"Local measured context:\s*(.+)")
    kv = dict(re.findall(r"(\w+)=([^,\s]+)", ctx_raw))
    parts = []
    for key in ("sport", "reps", "stage"):
        if key in kv:
            parts.append(f"{key}={kv[key]}")
    if "confidence" in kv:
        parts.append(f"conf={kv['confidence']}")
    return f"用户问:{question}\nctx:" + ",".join(parts) + f"\n{COACH_QA_RULES}"


def shrink_prompt(text: str) -> str:
    if "User question:" in text:
        return shrink_coach_qa(text)
    return shrink_report(text)


# ============ 文件处理 ============

def shrink_draft_file(path: Path) -> int:
    """处理 web 标注草稿格式: [{id, task, images, user, assistant, reviewed}]"""
    with open(path, encoding="utf-8") as f:
        drafts = json.load(f)
    for s in drafts:
        s["user"] = shrink_prompt(s.get("user", ""))
        s["assistant"] = compact_assistant(s.get("assistant", ""))
    with open(path, "w", encoding="utf-8") as f:
        json.dump(drafts, f, ensure_ascii=False, indent=1)
    return len(drafts)


def shrink_jsonl_file(path: Path) -> int:
    """处理 ms-swift 训练格式: {messages:[system,user,assistant], images, task, reviewed}"""
    samples = []
    with open(path, encoding="utf-8") as f:
        for line in f:
            line = line.strip()
            if not line:
                continue
            sample = json.loads(line)
            messages = sample["messages"]
            n_images = len(sample.get("images", []))
            user_text = messages[1]["content"]
            # 去掉原有 <image> 占位符（含误混入问题文本中的），统一按图片数前置补齐
            body = user_text.replace("<image>", "")
            messages[0]["content"] = SYSTEM_TEXT
            messages[1]["content"] = "<image>" * max(1, n_images) + shrink_prompt(body)
            messages[2]["content"] = compact_assistant(messages[2]["content"])
            samples.append(sample)
    with open(path, "w", encoding="utf-8") as f:
        for s in samples:
            f.write(json.dumps(s, ensure_ascii=False) + "\n")
    return len(samples)


def main():
    print("=" * 60)
    print("  Prompt token 精简")
    print("=" * 60)

    targets = [
        (ANNOTATION_DIR / "drafts.json", shrink_draft_file),
        (ANNOTATION_DIR / "seed_samples.json", shrink_draft_file),
        (DATA_DIR / "train.jsonl", shrink_jsonl_file),
        (DATA_DIR / "seed_examples.jsonl", shrink_jsonl_file),
    ]
    for path, handler in targets:
        if not path.exists():
            print(f"  [SKIP] 不存在: {path}")
            continue
        before = path.stat().st_size
        count = handler(path)
        after = path.stat().st_size
        print(f"  [OK] {path.name}: {count} 条, {before} -> {after} bytes "
              f"(-{(1 - after / before) * 100:.0f}%)")


if __name__ == "__main__":
    main()

