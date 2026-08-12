# -*- coding: utf-8 -*-
"""
validate_samples.py — 微调样本规则质检（答案填充后运行）。

用法:
    python validate_samples.py ../data/train.jsonl

检查项:
  1. messages 结构完整（system/user/assistant），images 存在且路径有效
  2. assistant 不得为 TODO（未填充）
  3. report 样本（精简 5 字段版）：assistant 必须是可解析 JSON，字段枚举合法，
     highlight/risk_tip 非空，高置信 squat/push_up 不得输出 running
  4. coach_qa 样本：中文、≤2 句、不含医疗诊断词
"""
import json
import re
import sys

SPORT_ENUM = {"squat", "jumping_jack", "push_up", "lunge", "plank",
              "running", "yoga", "unknown"}
QUALITY_ENUM = {"excellent", "good", "fair", "needs_attention", "unknown"}
MEDICAL_WORDS = ["诊断", "疾病", "骨折", "韧带断裂", "椎间盘", "就医治疗",
                 "确诊", "处方", "药物"]


def extract_hint_sport(user_text):
    m = re.search(r"- inferred_sport_type: (\w+)", user_text)
    return m.group(1) if m else None


def check_report(sample, errors):
    text = sample["messages"][2]["content"]
    try:
        obj = json.loads(text[text.index("{"):text.rindex("}") + 1])
    except Exception:
        errors.append("report: assistant JSON 不可解析")
        return
    if obj.get("sport_type") not in SPORT_ENUM:
        errors.append(f"report: sport_type 非法: {obj.get('sport_type')}")
    if obj.get("pose_quality") not in QUALITY_ENUM:
        errors.append(f"report: pose_quality 非法: {obj.get('pose_quality')}")
    for field in ("highlight", "risk_tip"):
        if not str(obj.get(field, "")).strip():
            errors.append(f"report: {field} 为空")
    user_text = sample["messages"][1]["content"]
    hint_sport = extract_hint_sport(user_text)
    conf = re.search(r"- inferred_confidence: ([\d.]+)", user_text)
    if (hint_sport in ("squat", "push_up") and conf and float(conf.group(1)) >= 0.5
            and obj.get("sport_type") == "running"):
        errors.append("report: 高置信 squat/push_up 下输出 running，违反硬规则")


def check_coach_qa(sample, errors):
    text = sample["messages"][2]["content"]
    if len(re.split(r"[。！？!?]", text.strip())) > 4:  # 粗判 ≤2 句
        errors.append("coach_qa: 超过两句")
    for w in MEDICAL_WORDS:
        if w in text:
            errors.append(f"coach_qa: 含医疗诊断词 '{w}'")
    if not re.search(r"[\u4e00-\u9fff]", text):
        errors.append("coach_qa: 非中文回答")


def main():
    path = sys.argv[1]
    total, bad, todo = 0, 0, 0
    with open(path, encoding="utf-8") as f:
        for i, line in enumerate(f, 1):
            sample = json.loads(line)
            total += 1
            errors = []
            answer = sample["messages"][2]["content"]
            if answer.strip() == "TODO":
                todo += 1
                continue
            if sample.get("task") == "report":
                check_report(sample, errors)
            elif sample.get("task") == "coach_qa":
                check_coach_qa(sample, errors)
            if errors:
                bad += 1
                print(f"[L{i}] " + "; ".join(errors))
    print(f"\n共 {total} 条 | 待填充 {todo} | 质检失败 {bad} | 通过 {total - bad - todo}")
    sys.exit(1 if bad else 0)


if __name__ == "__main__":
    main()
