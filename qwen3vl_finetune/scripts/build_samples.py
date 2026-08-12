# -*- coding: utf-8 -*-
"""
build_samples.py — 按 App SportAnalyzer.kt 的逐字模板拼装微调样本骨架。

用法:
    python build_samples.py --hints ../raw/hints/squat_good_01.json --out ../data/train.jsonl

hints JSON 由本地流水线导出（raw/hints/<video_id>.json），字段见 README 第三步。
生成的样本 assistant 字段为占位符 "TODO"，由云端大模型生成候选后人工审核填入。
"""
import argparse
import json
import os

# ============ 与 SportAnalyzer.kt 逐字一致的模板（改 App 时须同步！） ============

SPORT_PROMPT = """You are an AI sports coach.
Analyze the movement in the image together with the measured context below. Return JSON only:
{"sport_type":"squat|jumping_jack|push_up|lunge|plank|running|yoga|unknown","pose_quality":"excellent|good|fair|needs_attention|unknown","highlight":"one short Chinese sentence","risk_tip":"one short Chinese sentence","confidence":0.0}
Rules: return JSON only; ground every claim in visible evidence or measured context; never invent medical diagnosis; keep Chinese text short."""

SYSTEM_TEXT = ("You are a professional on-device AI sports coach for AI Sport. "
               "Answer grounded only in the image and measured context.")


def build_pose_hint(h):
    if not h:
        return ""
    return (
        "Additional pose context from local pipeline:\n"
        f"- pose_engine: {h['pose_engine']}\n"
        f"- keyframe_score: {h['keyframe_score']:.3f}\n"
        f"- pose_quality_hint: {h['pose_quality_hint']}\n"
        f"- stage_hint: {h['stage_hint']}\n"
        f"- placeholder_pose: {str(h['placeholder']).lower()}"
    )


def build_motion_hint(h):
    if not h:
        return ""
    return (
        "Additional video motion summary from local multi-frame pipeline:\n"
        f"- inferred_sport_type: {h['inferred_sport_type']}\n"
        f"- inferred_repetition_count: {h['inferred_repetition_count']}\n"
        f"- inferred_stage_hint: {h['inferred_stage_hint']}\n"
        f"- inferred_confidence: {h['inferred_confidence']:.3f}\n"
        f"- inferred_debug: {h['inferred_debug']}\n"
        "\n"
        "Important rules for this request:\n"
        "- If local multi-frame pipeline says squat or push_up with confidence >= 0.50, do not output running."
    )


def build_coaching_hint(events):
    if not events:
        return ""
    lines = ["Realtime coaching events detected from pose measurements:"]
    for e in events[-12:]:  # App 取最后 12 条
        lines.append(f"- {e['time_ms'] / 1000.0}s: {e['id']}, "
                     f"severity={e['severity']:.2f}, {e['evidence']}")
    lines.append("Use these measured events as evidence. Mention the most important "
                 "issue and when it happened.")
    return "\n".join(lines)


def build_coach_question_prompt(question, motion):
    ctx = ""
    if motion:
        ctx = (f"sport={motion['inferred_sport_type']}, "
               f"reps={motion['inferred_repetition_count']}, "
               f"stage={motion['inferred_stage_hint']}, "
               f"confidence={motion['inferred_confidence']:.2f}")
    return (
        "You are a concise professional AI sports coach. The image is a contact sheet "
        "of the user's most recent movement frames.\n"
        f"User question: {question}\n"
        f"Local measured context: {ctx}\n"
        "Answer in Chinese using at most two short sentences. Base the answer only on "
        "visible frames and measured context.\n"
        "Give one concrete correction. If the body or a complete action is not visible, "
        "ask the user to complete one action in frame.\n"
        "Do not diagnose medical conditions and do not invent repetition counts."
    )


def make_sample(task, image_rel, user_text, answer="TODO"):
    return {
        "messages": [
            {"role": "system", "content": SYSTEM_TEXT},
            {"role": "user", "content": "<image>" + user_text},
            {"role": "assistant", "content": answer},
        ],
        "images": [image_rel.replace("\\", "/")],
        "task": task,
    }


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--hints", required=True, help="raw/hints/<video_id>.json")
    ap.add_argument("--out", required=True, help="输出 jsonl 路径")
    args = ap.parse_args()

    with open(args.hints, encoding="utf-8") as f:
        meta = json.load(f)

    samples = []
    for frame in meta["frames"]:
        # Task 1：战报样本（逐帧一张图）
        parts = [SPORT_PROMPT]
        ph = build_pose_hint(frame.get("pose"))
        if ph:
            parts.append(ph)
        mh = build_motion_hint(meta.get("motion"))
        if mh:
            parts.append(mh)
        ch = build_coaching_hint(meta.get("coach_events"))
        if ch:
            parts.append(ch)
        user_text = "\n\n".join(p for p in parts if p).strip()
        img_rel = os.path.relpath(frame["image"], os.path.dirname(args.out))
        samples.append(make_sample("report", img_rel, user_text))

    # Task 2：教练问答样本（每视频用 contact sheet + 若干问题）
    for qa in meta.get("questions", []):
        user_text = build_coach_question_prompt(qa["question"], meta.get("motion"))
        img_rel = os.path.relpath(meta["contact_sheet"], os.path.dirname(args.out))
        samples.append(make_sample("coach_qa", img_rel, user_text))

    os.makedirs(os.path.dirname(args.out), exist_ok=True)
    with open(args.out, "a", encoding="utf-8") as f:
        for s in samples:
            f.write(json.dumps(s, ensure_ascii=False) + "\n")
    print(f"appended {len(samples)} samples to {args.out} (assistant=TODO, 待审核填充)")


if __name__ == "__main__":
    main()
