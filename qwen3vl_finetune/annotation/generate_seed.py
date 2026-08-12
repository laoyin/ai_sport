# -*- coding: utf-8 -*-
"""
generate_seed.py — 生成 10 条种子样例（含多图样本）。

产出:
  annotation/seed_samples.json   工具草稿格式（标注系统首次启动自动加载）
  data/seed_examples.jsonl       最终训练格式（messages + images，供格式参考）

运行:  python generate_seed.py
"""
import json
import os

HERE = os.path.dirname(os.path.abspath(__file__))
ROOT = os.path.dirname(HERE)

SYSTEM_TEXT = ("You are a professional on-device AI sports coach for AI Sport. "
               "Answer grounded only in the image and measured context.")

SPORT_PROMPT = """You are an AI sports coach.
Analyze the movement in the image together with the measured context below. Return JSON only:
{"sport_type":"squat|jumping_jack|push_up|lunge|plank|running|yoga|unknown","pose_quality":"excellent|good|fair|needs_attention|unknown","highlight":"one short Chinese sentence","risk_tip":"one short Chinese sentence","confidence":0.0}
Rules: return JSON only; ground every claim in visible evidence or measured context; never invent medical diagnosis; keep Chinese text short."""


def report_user(sport, reps, stage, conf, quality, debug, events=()):
    parts = [SPORT_PROMPT]
    parts.append(
        "Additional pose context from local pipeline:\n"
        "- pose_engine: yolo26n-pose-finetuned.mnn\n"
        f"- keyframe_score: {conf:.3f}\n"
        f"- pose_quality_hint: {quality}\n"
        f"- stage_hint: {stage}\n"
        "- placeholder_pose: false")
    parts.append(
        "Additional video motion summary from local multi-frame pipeline:\n"
        f"- inferred_sport_type: {sport}\n"
        f"- inferred_repetition_count: {reps}\n"
        f"- inferred_stage_hint: {stage}\n"
        f"- inferred_confidence: {conf:.3f}\n"
        f"- inferred_debug: {debug}\n"
        "\n"
        "Important rules for this request:\n"
        "- If local multi-frame pipeline says squat or push_up with confidence >= 0.50, do not output running.")
    if events:
        lines = ["Realtime coaching events detected from pose measurements:"]
        for t, eid, sev, ev in events:
            lines.append(f"- {t}s: {eid}, severity={sev:.2f}, {ev}")
        lines.append("Use these measured events as evidence. Mention the most important "
                     "issue and when it happened.")
        parts.append("\n".join(lines))
    return "\n\n".join(parts)


def qa_user(question, sport, reps, stage, conf):
    return (
        "You are a concise professional AI sports coach. The image is a contact sheet "
        "of the user's most recent movement frames.\n"
        f"User question: {question}\n"
        f"Local measured context: sport={sport}, reps={reps}, stage={stage}, confidence={conf:.2f}\n"
        "Answer in Chinese using at most two short sentences. Base the answer only on "
        "visible frames and measured context.\n"
        "Give one concrete correction. If the body or a complete action is not visible, "
        "ask the user to complete one action in frame.\n"
        "Do not diagnose medical conditions and do not invent repetition counts.")


def report_answer(obj):
    return json.dumps(obj, ensure_ascii=False, indent=1)


SEEDS = [
    # 1. 深蹲标准（单图 report）
    dict(task="report", images=["raw/frames/demo_squat_good/f006_bottom.jpg"],
         user=report_user("squat", 12, "rhythm_steady", 0.86, "good", "knee_angle_min=71,depth_ok=12/12"),
         assistant=report_answer({
             "sport_type": "squat", "pose_quality": "excellent",
             "highlight": "背脊保持中立位，髋膝踝联动协调。",
             "risk_tip": "底部时上身略有前倾，建议挺胸收腹保持重心居中。",
             "confidence": 0.86})),
    # 2. 深蹲膝内扣（单图 report + coaching 事件）
    dict(task="report", images=["raw/frames/demo_squat_bad/f004_valgus.jpg"],
         user=report_user("squat", 10, "grinding", 0.78, "needs_attention", "knee_angle_min=64,valgus_frames=3",
                          events=[(5.2, "squat_knee_valgus", 0.62, "knee alignment inward at rep 3 bottom")]),
         assistant=report_answer({
             "sport_type": "squat", "pose_quality": "needs_attention",
             "highlight": "蹲起节奏完整，全程未中断动作。",
             "risk_tip": "5.2秒第3次下蹲底部出现膝内扣，注意膝盖对准脚尖方向。",
             "confidence": 0.78})),
    # 3. 深蹲弯腰弓背（单图 report + 安全事件，腰椎受伤风险）
    dict(task="report", images=["raw/frames/demo_squat_bad/f005_back_round.jpg"],
         user=report_user("squat", 8, "grinding", 0.72, "needs_attention",
                          "hip_flex_angle_min=58,knee_angle_min=88",
                          events=[(3.6, "squat_back_round", 0.72,
                                   "hip flexion too small at rep 2 bottom, torso folding forward")]),
         assistant=report_answer({
             "sport_type": "squat", "pose_quality": "needs_attention",
             "highlight": "蹲起节奏稳定，重心未后仰。",
             "risk_tip": "3.6秒第2次下蹲底部腰部过度弯曲弓背，有腰椎受伤风险，请挺胸直背再蹲。",
             "confidence": 0.75})),
    # 4. 俯卧撑标准（单图 report）
    dict(task="report", images=["raw/frames/demo_pushup_good/f009_down.jpg"],
         user=report_user("push_up", 15, "rhythm_steady", 0.88, "good", "elbow_min=82,depth_ok=15/15"),
         assistant=report_answer({
             "sport_type": "push_up", "pose_quality": "good",
             "highlight": "躯干全程保持一条直线，核心稳定。",
             "risk_tip": "后半程肩胛有轻微耸肩，注意沉肩发力。",
             "confidence": 0.88})),
    # 5. 俯卧撑深度不足（单图 report + 事件）
    dict(task="report", images=["raw/frames/demo_pushup_bad/f007_shallow.jpg"],
         user=report_user("push_up", 12, "irregular", 0.74, "fair", "elbow_min=98,depth_ok=7/12",
                          events=[(8.1, "pushup_shallow_depth", 0.55, "elbow angle stays above 90 deg at rep 5")]),
         assistant=report_answer({
             "sport_type": "push_up", "pose_quality": "fair",
             "highlight": "动作连贯，全程无塌腰。",
             "risk_tip": "8.1秒第5次下放深度不足，肘角未到90度，建议放慢节奏下放到胸贴近地面。",
             "confidence": 0.74})),
    # 6. 负样本：画面无人（单图 report）
    dict(task="report", images=["raw/frames/demo_negative/f001_empty.jpg"],
         user=report_user("unknown", 0, "none", 0.12, "unknown", "no_person_detected=1"),
         assistant=report_answer({
             "sport_type": "unknown", "pose_quality": "unknown",
             "highlight": "画面光线充足，适合重新拍摄。",
             "risk_tip": "未检测到人体，请全身入镜后重新完成一组动作。",
             "confidence": 0.15})),
    # 7. 多图 report：深蹲三个关键帧（下落/底部/站起）
    dict(task="report",
         images=["raw/frames/demo_squat_good/f005_down.jpg",
                 "raw/frames/demo_squat_good/f006_bottom.jpg",
                 "raw/frames/demo_squat_good/f008_up.jpg"],
         user=report_user("squat", 12, "rhythm_steady", 0.86, "good", "knee_angle_min=71,depth_ok=12/12"),
         assistant=report_answer({
             "sport_type": "squat", "pose_quality": "excellent",
             "highlight": "三帧连续观察：重心始终落在足中，背部中立位保持良好。",
             "risk_tip": "站起阶段膝盖有轻微前移，建议臀腿同时发力蹬地。",
             "confidence": 0.86})),
    # 8. coach_qa：深蹲哪里不好（contact sheet）
    dict(task="coach_qa", images=["raw/frames/demo_squat_bad/contact.jpg"],
         user=qa_user("我的深蹲哪里做得不好？", "squat", 10, "grinding", 0.78),
         assistant="整体节奏可以，但5.2秒第3次下蹲底部出现膝内扣。下蹲时让膝盖对准脚尖方向，重心压在全脚掌中部即可改善。"),
    # 9. coach_qa 多图：两帧对比
    dict(task="coach_qa",
         images=["raw/frames/demo_pushup_bad/f003_frame_a.jpg",
                 "raw/frames/demo_pushup_bad/f007_shallow.jpg"],
         user=qa_user("我的动作有什么问题？", "push_up", 12, "irregular", 0.74),
         assistant="对比两帧可见第二张下放明显变浅，肘角没到90度。放慢节奏，让胸部接近地面后再推起，保持躯干平直。"),
    # 10. coach_qa：问次数（必须依据 measured context）
    dict(task="coach_qa", images=["raw/frames/demo_squat_good/contact.jpg"],
         user=qa_user("我刚才做了多少个？", "squat", 12, "rhythm_steady", 0.86),
         assistant="根据实测，你刚完成了12次深蹲，节奏稳定。继续保持背部挺直，下一组试试放慢下放速度。"),
    # 11. coach_qa 负样本：身体不完整 → 引导补拍
    dict(task="coach_qa", images=["raw/frames/demo_negative/f002_partial.jpg"],
         user=qa_user("帮我看看动作对不对", "unknown", 0, "none", 0.15),
         assistant="当前画面没有拍到完整身体，无法判断动作。请把全身纳入镜头后再完成一次完整动作，我再帮你分析。"),
]


def main():
    drafts = []
    for i, s in enumerate(SEEDS, 1):
        drafts.append({"id": f"seed{i:02d}", "task": s["task"], "images": s["images"],
                       "user": s["user"], "assistant": s["assistant"], "reviewed": True})
    seed_path = os.path.join(HERE, "seed_samples.json")
    with open(seed_path, "w", encoding="utf-8") as f:
        json.dump(drafts, f, ensure_ascii=False, indent=1)

    data_dir = os.path.join(ROOT, "data")
    os.makedirs(data_dir, exist_ok=True)
    jsonl_path = os.path.join(data_dir, "seed_examples.jsonl")
    with open(jsonl_path, "w", encoding="utf-8") as f:
        for s in drafts:
            f.write(json.dumps({
                "messages": [
                    {"role": "system", "content": SYSTEM_TEXT},
                    {"role": "user", "content": "<image>" * len(s["images"]) + s["user"]},
                    {"role": "assistant", "content": s["assistant"]},
                ],
                "images": s["images"],
                "task": s["task"],
            }, ensure_ascii=False) + "\n")
    print(f"seed_samples.json: {len(drafts)} 条 -> {seed_path}")
    print(f"seed_examples.jsonl: {len(drafts)} 条 -> {jsonl_path}")


if __name__ == "__main__":
    main()
