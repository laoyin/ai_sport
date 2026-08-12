# -*- coding: utf-8 -*-
"""
prepare_data.py — 一键数据准备脚本

用法:
    python prepare_data.py

功能:
    1. 扫描 raw/videos/ 下的视频和标注文件夹
    2a. 标注文件夹（新流程）：从 frames/ 中均匀选取 6~8 帧代表帧
    2b. 视频文件（旧流程）：用 OpenCV 均匀抽取 6~8 帧
    3. 保存帧图片到 data/images/{id}/
    4. 生成 contact sheet 拼图
    5. 生成待标注骨架 data/to_label.jsonl

支持的 raw/videos/ 目录结构:

    raw/videos/
    ├── live_workout_pushup_0ms_57970ms_20260807_012021/   ← 标注文件夹
    │   ├── manifest.json
    │   ├── samples.json
    │   └── frames/
    │       ├── 0000_000000ms.jpg
    │       ├── 0001_000299ms.jpg
    │       └── ...
    ├── album_video_squat_.../
    │   └── ...
    └── pushup_01.mp4                                       ← 旧视频文件（仍支持）
"""

import json
import math
import os
import re
import shutil
import sys
from pathlib import Path

try:
    import cv2
except ImportError:
    sys.exit("[ERROR] 需要安装 opencv-python: pip install opencv-python")

try:
    from PIL import Image
except ImportError:
    sys.exit("[ERROR] 需要安装 Pillow: pip install Pillow")

# ============ 路径配置 ============
SCRIPT_DIR = Path(__file__).resolve().parent
RAW_VIDEOS_DIR = SCRIPT_DIR / "raw" / "videos"
DATA_DIR = SCRIPT_DIR / "data"
IMAGES_DIR = DATA_DIR / "images"
TO_LABEL_PATH = DATA_DIR / "to_label.jsonl"

# 抽帧数量
MIN_FRAMES = 6
MAX_FRAMES = 8

# 支持的格式
VIDEO_EXTS = {".mp4", ".avi", ".mov", ".mkv", ".webm"}
IMAGE_EXTS = {".jpg", ".jpeg", ".png", ".bmp", ".webp"}

# 运动类型映射（目录名中可能出现的缩写 → 标准名）
SPORT_TYPE_MAP = {
    "pushup": "push_up",
    "push_up": "push_up",
    "squat": "squat",
    "boxing": "boxing",
    "jumping_jack": "jumping_jack",
    "lunge": "lunge",
    "plank": "plank",
    "running": "running",
    "yoga": "yoga",
    "auto": "auto",  # 需要从 manifest.json 推断
}

# ============ 与 SportAnalyzer.kt 一致的 Prompt 模板 ============

SYSTEM_TEXT = (
    "You are a professional on-device AI sports coach for AI Sport. "
    "Answer grounded only in the image and measured context."
)

# Task1: 运动检查战报 — 完整输出格式（与现有 train.jsonl 一致）
SPORT_PROMPT_TEMPLATE = """You are an AI sports poster assistant.
Analyze the single-person sports image and return JSON only.

Output format:
{{
  "sport_type": "squat | jumping_jack | push_up | lunge | plank | running | yoga | unknown",
  "summary_title": "short Chinese title, under 12 chars",
  "repetition_count": 0,
  "stage": "one short phrase about current movement stage",
  "pose_quality": "excellent | good | fair | needs_attention | unknown",
  "highlight": "one short Chinese sentence about the strongest visible point",
  "risk_tip": "one short Chinese sentence about a visible risk or improvement suggestion",
  "slogan": "one energetic Chinese slogan for a shareable poster",
  "confidence": 0.0
}}

Rules:
1. Return JSON only.
2. Focus only on what is visible in the image.
3. If repetition count cannot be inferred from a single image, return 1 when a clear action frame is visible, otherwise 0.
4. Do not invent medical diagnosis.
5. Prefer concise Chinese text.

Additional pose context from local pipeline:
- pose_engine: yolo26n-pose-finetuned.mnn
- keyframe_score: {keyframe_score:.3f}
- pose_quality_hint: {pose_quality_hint}
- stage_hint: {stage_hint}
- placeholder_pose: false

Additional video motion summary from local multi-frame pipeline:
- inferred_sport_type: {inferred_sport_type}
- inferred_repetition_count: {inferred_repetition_count}
- inferred_stage_hint: {inferred_stage_hint}
- inferred_confidence: {inferred_confidence:.3f}
- inferred_debug: {inferred_debug}

Important rules for this request:
- If local multi-frame pipeline says squat or push_up with confidence >= 0.50, do not output running.
- Prefer local inferred repetition count over single-image guessing."""

# Task2: 教练问答
COACH_QA_TEMPLATE = """You are a concise professional AI sports coach. The image is a contact sheet of the user's most recent movement frames.
User question: {question}
Local measured context: sport={sport_type}, reps={reps}, stage={stage}, confidence={confidence:.2f}
Answer in Chinese using at most two short sentences. Base the answer only on visible frames and measured context.
Give one concrete correction. If the body or a complete action is not visible, ask the user to complete one action in frame.
Do not diagnose medical conditions and do not invent repetition counts."""

# 教练问答候选问题模板
COACH_QUESTIONS = {
    "push_up": [
        "我的俯卧撑动作有什么问题？",
        "帮我看看动作对不对",
        "我刚才做了多少个？",
    ],
    "squat": [
        "我的深蹲哪里做得不好？",
        "帮我看看动作对不对",
        "我刚才做了多少个？",
    ],
    "boxing": [
        "我的拳击动作有什么问题？",
        "帮我看看动作对不对",
        "我的出拳姿势怎么样？",
    ],
}


# ============ 目录名解析 ============

def parse_dirname(dirname: str):
    """解析标注文件夹名，提取 sport_type 原始值。

    支持格式:
        live_workout_{sport_type}_...
        album_video_{sport_type}_...

    返回 (sample_id, raw_sport_type) 或 (None, None)。
    sample_id 使用完整目录名（去掉尾部斜杠），保证唯一性。
    """
    # 尝试匹配 live_workout_{type}_... 或 album_video_{type}_...
    match = re.match(
        r"^(?:live_workout|album_video)_([a-zA-Z_]+?)_\d+ms_\d+ms_\d{8}_\d{6}$",
        dirname,
    )
    if match:
        raw_type = match.group(1).lower()
        return dirname, raw_type

    # 退而求其次：宽松匹配，只要能提取到 sport_type 片段
    match = re.match(
        r"^(?:live_workout|album_video)_([a-zA-Z_]+?)_",
        dirname,
    )
    if match:
        raw_type = match.group(1).lower()
        return dirname, raw_type

    return None, None


def parse_filename(filename: str):
    """解析文件名，提取 sport_type 和序号（旧流程：视频文件）。
    支持格式: pushup_01.mp4, squat_12.jpg, boxing_03/
    """
    stem = Path(filename).stem
    match = re.match(r"^([a-zA-Z_]+?)_(\d+)$", stem)
    if not match:
        return None, None
    raw_type = match.group(1).lower()
    seq = match.group(2)
    sport_type = SPORT_TYPE_MAP.get(raw_type, raw_type)
    sample_id = f"{raw_type}_{seq}"
    return sample_id, sport_type


# ============ Manifest 读取 ============

def read_manifest(folder_path: Path) -> dict:
    """读取 manifest.json，返回 dict。不存在或解析失败返回空 dict。"""
    manifest_path = folder_path / "manifest.json"
    if not manifest_path.exists():
        return {}
    try:
        with open(manifest_path, encoding="utf-8") as f:
            return json.load(f)
    except (json.JSONDecodeError, OSError):
        return {}


def resolve_sport_type(raw_type: str, manifest: dict) -> str:
    """根据目录名中的 raw_type 和 manifest 解析最终 sport_type。"""
    mapped = SPORT_TYPE_MAP.get(raw_type, raw_type)
    if mapped == "auto" or mapped == "unknown":
        # 从 manifest 的 inferred_sport_type 读取
        inferred = manifest.get("inferred_sport_type", "").strip()
        if inferred:
            return inferred
        return "unknown"
    return mapped


# ============ 帧选取 ============

def select_representative_frames(frame_paths: list, num_frames: int = MAX_FRAMES) -> list:
    """从大量帧中均匀选取 num_frames 张代表帧。

    策略：均匀采样，尽量覆盖整个运动过程。
    """
    n = len(frame_paths)
    if n <= num_frames:
        return list(frame_paths)

    # 均匀分布的索引
    indices = [int(i * (n - 1) / (num_frames - 1)) for i in range(num_frames)]
    # 去重
    indices = sorted(set(indices))
    return [frame_paths[i] for i in indices]


# ============ 视频抽帧（旧流程） ============

def extract_frames_from_video(video_path: Path, num_frames: int = MAX_FRAMES) -> list:
    """从视频中均匀抽取关键帧。"""
    cap = cv2.VideoCapture(str(video_path))
    if not cap.isOpened():
        print(f"  [WARN] 无法打开视频: {video_path}")
        return []

    total_frames = int(cap.get(cv2.CAP_PROP_FRAME_COUNT))
    if total_frames <= 0:
        print(f"  [WARN] 视频帧数为0: {video_path}")
        cap.release()
        return []

    if total_frames <= MIN_FRAMES:
        actual_frames = total_frames
    else:
        actual_frames = min(num_frames, total_frames)

    indices = [int(i * (total_frames - 1) / (actual_frames - 1)) for i in range(actual_frames)]
    indices = sorted(set(indices))

    frames = []
    for idx in indices:
        cap.set(cv2.CAP_PROP_POS_FRAMES, idx)
        ret, frame = cap.read()
        if ret:
            frames.append(frame)

    cap.release()
    return frames


def save_frames(frames: list, output_dir: Path) -> list:
    """保存帧图片（OpenCV BGR），返回相对路径列表。"""
    output_dir.mkdir(parents=True, exist_ok=True)
    paths = []
    for i, frame in enumerate(frames):
        filename = f"frame_{i + 1:03d}.jpg"
        filepath = output_dir / filename
        cv2.imwrite(str(filepath), frame, [cv2.IMWRITE_JPEG_QUALITY, 92])
        rel_path = f"images/{output_dir.name}/{filename}"
        paths.append(rel_path)
    return paths


# ============ 标注文件夹处理（新流程） ============

def collect_frames_from_folder(folder_path: Path) -> list:
    """从标注文件夹的 frames/ 子目录收集所有 .jpg 文件路径（已排序）。

    返回绝对路径列表。
    """
    frames_dir = folder_path / "frames"
    if not frames_dir.exists():
        # 兼容：帧直接在文件夹根目录下
        frames_dir = folder_path

    imgs = sorted([
        f for f in frames_dir.iterdir()
        if f.is_file() and f.suffix.lower() in IMAGE_EXTS
    ])
    return imgs


def copy_selected_frames(src_paths: list, output_dir: Path) -> list:
    """将选中的帧复制到 data/images/{id}/，返回相对路径列表。"""
    output_dir.mkdir(parents=True, exist_ok=True)
    rel_paths = []
    for i, src in enumerate(src_paths):
        filename = f"frame_{i + 1:03d}.jpg"
        dest = output_dir / filename
        if not dest.exists():
            shutil.copy2(str(src), str(dest))
        rel_path = f"images/{output_dir.name}/{filename}"
        rel_paths.append(rel_path)
    return rel_paths


# ============ Contact Sheet ============

def create_contact_sheet(frame_paths: list, output_path: Path, max_width: int = 1200):
    """将多帧拼成一张 contact sheet。"""
    if not frame_paths:
        return

    abs_paths = [DATA_DIR / p for p in frame_paths]
    images = []
    for p in abs_paths:
        if p.exists():
            img = Image.open(str(p))
            images.append(img)

    if not images:
        return

    n = len(images)
    cols = math.ceil(math.sqrt(n * 2))
    rows = math.ceil(n / cols)

    cell_w = max_width // cols
    cell_h = int(cell_w * 0.75)

    sheet = Image.new("RGB", (cols * cell_w, rows * cell_h), (0, 0, 0))

    for idx, img in enumerate(images):
        r, c = divmod(idx, cols)
        resized = img.resize((cell_w, cell_h), Image.LANCZOS)
        sheet.paste(resized, (c * cell_w, r * cell_h))

    output_path.parent.mkdir(parents=True, exist_ok=True)
    sheet.save(str(output_path), "JPEG", quality=90)

    for img in images:
        img.close()
    sheet.close()


# ============ Prompt 构建 ============

def build_report_prompt(sport_type: str, sample_id: str, manifest: dict = None):
    """构建 Task1 运动检查战报的 user_prompt。

    如果有 manifest 信息，会填入真实的 repetition_count 和 confidence。
    """
    rep_count = 0
    confidence = 0.85
    if manifest:
        rep_count = manifest.get("repetition_count", 0)
        confidence = manifest.get("confidence", 0.85)

    return SPORT_PROMPT_TEMPLATE.format(
        keyframe_score=0.85,
        pose_quality_hint="good",
        stage_hint="rhythm_steady",
        inferred_sport_type=sport_type,
        inferred_repetition_count=rep_count,
        inferred_stage_hint="rhythm_steady",
        inferred_confidence=confidence,
        inferred_debug="auto_generated_placeholder",
    )


def build_coach_qa_entries(sport_type: str, sample_id: str, contact_path: str,
                           manifest: dict = None):
    """构建 Task2 教练问答的待标注条目。"""
    questions = COACH_QUESTIONS.get(sport_type, COACH_QUESTIONS.get("squat", []))
    rep_count = manifest.get("repetition_count", 0) if manifest else 0
    confidence = manifest.get("confidence", 0.85) if manifest else 0.85

    entries = []
    for i, q in enumerate(questions):
        qa_id = f"{sample_id}_qa{i + 1}"
        prompt = COACH_QA_TEMPLATE.format(
            question=q,
            sport_type=sport_type,
            reps=rep_count,
            stage="rhythm_steady",
            confidence=confidence,
        )
        entries.append({
            "id": qa_id,
            "sport_type": sport_type,
            "task": "coach_qa",
            "images": [contact_path],
            "frame_paths": [],
            "frame_count": 0,
            "question": q,
            "user_prompt": prompt,
            "assistant": "TODO: 请用大模型标注",
            "status": "pending",
        })
    return entries


# ============ 断点续跑 ============

def load_existing_to_label() -> dict:
    """加载已有的 to_label.jsonl，用于断点续跑。"""
    existing = {}
    if TO_LABEL_PATH.exists():
        with open(TO_LABEL_PATH, encoding="utf-8") as f:
            for line in f:
                line = line.strip()
                if not line:
                    continue
                try:
                    entry = json.loads(line)
                    existing[entry["id"]] = entry
                except (json.JSONDecodeError, KeyError):
                    continue
    return existing


# ============ 素材扫描 ============

def scan_raw_videos() -> list:
    """扫描 raw/videos/ 目录。

    返回 (sample_id, sport_type, source_path, source_type, manifest) 列表。
    source_type: "annotated_folder" | "video" | "image_dir"
    """
    results = []

    if not RAW_VIDEOS_DIR.exists():
        print(f"[WARN] 目录不存在: {RAW_VIDEOS_DIR}")
        return results

    for item in sorted(RAW_VIDEOS_DIR.iterdir()):
        # ---- 视频文件（旧流程） ----
        if item.is_file() and item.suffix.lower() in VIDEO_EXTS:
            sample_id, sport_type = parse_filename(item.name)
            if sample_id:
                results.append((sample_id, sport_type, item, "video", {}))
            else:
                print(f"  [SKIP] 文件名不符合规则: {item.name}")
            continue

        # ---- 目录 ----
        if not item.is_dir():
            continue

        # 检查是否为标注文件夹（有 frames/ 子目录）
        frames_dir = item / "frames"
        is_annotated = frames_dir.exists() and any(
            f.suffix.lower() in IMAGE_EXTS for f in frames_dir.iterdir() if f.is_file()
        )

        if is_annotated:
            # 新流程：标注文件夹
            sample_id, raw_type = parse_dirname(item.name)
            if sample_id is None:
                print(f"  [SKIP] 目录名无法解析: {item.name}")
                continue

            manifest = read_manifest(item)
            sport_type = resolve_sport_type(raw_type, manifest)
            results.append((sample_id, sport_type, item, "annotated_folder", manifest))

        else:
            # 旧流程：纯图片目录
            sample_id, sport_type = parse_filename(item.name)
            if sample_id:
                imgs = [f for f in item.iterdir() if f.suffix.lower() in IMAGE_EXTS]
                if imgs:
                    results.append((sample_id, sport_type, item, "image_dir", {}))
                else:
                    print(f"  [SKIP] 目录内无图片: {item.name}")
            else:
                print(f"  [SKIP] 目录名不符合规则: {item.name}")

    return results


# ============ 主流程 ============

def main():
    print("=" * 60)
    print("  Qwen3-VL 微调数据准备工具")
    print("=" * 60)

    # 确保目录存在
    RAW_VIDEOS_DIR.mkdir(parents=True, exist_ok=True)
    DATA_DIR.mkdir(parents=True, exist_ok=True)
    IMAGES_DIR.mkdir(parents=True, exist_ok=True)

    # 扫描素材
    print("\n[1/4] 扫描素材...")
    materials = scan_raw_videos()
    if not materials:
        print(f"\n[INFO] 未在 {RAW_VIDEOS_DIR} 找到素材。")
        print(f"请将视频或标注文件夹放入: {RAW_VIDEOS_DIR}")
        print(f"支持的格式:")
        print(f"  - 标注文件夹: live_workout_{{sport}}_.../ (含 frames/ 子目录)")
        print(f"  - 视频文件:   pushup_01.mp4, squat_01.mp4 等")
        return

    print(f"  发现 {len(materials)} 个素材:")
    for sid, stype, path, stype_src, manifest in materials:
        extra = ""
        if manifest:
            rep = manifest.get("repetition_count", "?")
            conf = manifest.get("confidence", 0)
            extra = f"  reps={rep} conf={conf:.3f}"
        print(f"    - {sid} ({stype}) [{stype_src}]{extra}")

    # 断点续跑：加载已有标注
    print("\n[2/4] 处理帧图片...")
    existing = load_existing_to_label()
    processed_count = 0
    skipped_count = 0

    all_entries = []

    for sample_id, sport_type, source_path, source_type, manifest in materials:
        # 检查是否已处理（断点续跑）
        report_id = f"{sample_id}_report"
        if report_id in existing and existing[report_id].get("status") == "labeled":
            print(f"  [SKIP] {sample_id} 已标注，跳过")
            skipped_count += 1
            for eid, entry in existing.items():
                if eid.startswith(sample_id):
                    all_entries.append(entry)
            continue

        frame_dir = IMAGES_DIR / sample_id

        if source_type == "annotated_folder":
            # ---- 新流程：从标注文件夹的 frames/ 中选取代表帧 ----
            all_frame_paths = collect_frames_from_folder(source_path)
            if not all_frame_paths:
                print(f"  [WARN] {sample_id}: frames/ 中无图片，跳过")
                continue

            selected = select_representative_frames(all_frame_paths, MAX_FRAMES)
            frame_paths = copy_selected_frames(selected, frame_dir)
            print(f"  [OK] {sample_id}: 从 {len(all_frame_paths)} 帧中选取 {len(frame_paths)} 帧代表帧")

        elif source_type == "video":
            # ---- 旧流程：OpenCV 抽帧 ----
            frames = extract_frames_from_video(source_path)
            if not frames:
                print(f"  [WARN] {sample_id} 抽帧失败，跳过")
                continue
            frame_paths = save_frames(frames, frame_dir)
            print(f"  [OK] {sample_id}: 抽取 {len(frame_paths)} 帧")

        elif source_type == "image_dir":
            # ---- 旧流程：纯图片目录 ----
            frame_dir.mkdir(parents=True, exist_ok=True)
            frame_paths = []
            imgs = sorted([f for f in source_path.iterdir() if f.suffix.lower() in IMAGE_EXTS])
            for i, img_path in enumerate(imgs):
                filename = f"frame_{i + 1:03d}{img_path.suffix}"
                dest = frame_dir / filename
                if not dest.exists():
                    shutil.copy2(str(img_path), str(dest))
                rel_path = f"images/{sample_id}/{filename}"
                frame_paths.append(rel_path)
            print(f"  [OK] {sample_id}: 复制 {len(frame_paths)} 张图片")

        else:
            continue

        if not frame_paths:
            continue

        # 生成 contact sheet
        contact_path = f"images/{sample_id}_contact.jpg"
        contact_abs = DATA_DIR / contact_path
        create_contact_sheet(frame_paths, contact_abs)
        print(f"  [OK] {sample_id}: contact sheet → {contact_path}")

        # 构建 Task1: 战报样本
        report_prompt = build_report_prompt(sport_type, sample_id, manifest)
        report_entry = {
            "id": f"{sample_id}_report",
            "sport_type": sport_type,
            "task": "report",
            "images": [contact_path],
            "frame_paths": frame_paths,
            "frame_count": len(frame_paths),
            "user_prompt": report_prompt,
            "assistant": "TODO: 请用大模型标注",
            "status": "pending",
        }
        # 附加 manifest 元数据（如有）
        if manifest:
            report_entry["metadata"] = {
                "video_id": manifest.get("video_id", ""),
                "source_label": manifest.get("source_label", ""),
                "repetition_count": manifest.get("repetition_count", 0),
                "confidence": manifest.get("confidence", 0),
                "original_frame_count": manifest.get("frame_count", 0),
            }
        all_entries.append(report_entry)

        # 构建 Task2: 教练问答样本
        qa_entries = build_coach_qa_entries(sport_type, sample_id, contact_path, manifest)
        all_entries.extend(qa_entries)

        processed_count += 1

    # 写入 to_label.jsonl
    print("\n[3/4] 生成待标注文件...")
    with open(TO_LABEL_PATH, "w", encoding="utf-8") as f:
        for entry in all_entries:
            f.write(json.dumps(entry, ensure_ascii=False) + "\n")

    # 统计
    pending = sum(1 for e in all_entries if e.get("status") == "pending")
    labeled = sum(1 for e in all_entries if e.get("status") == "labeled")

    # 按 sport_type 统计
    sport_counts = {}
    for e in all_entries:
        if e.get("task") == "report":
            st = e.get("sport_type", "unknown")
            sport_counts[st] = sport_counts.get(st, 0) + 1

    print(f"\n[4/4] 完成！")
    print(f"  新增处理: {processed_count} 个素材")
    print(f"  跳过已有: {skipped_count} 个素材")
    print(f"  待标注:   {pending} 条")
    print(f"  已标注:   {labeled} 条")
    if sport_counts:
        print(f"  运动类型分布:")
        for st, cnt in sorted(sport_counts.items()):
            print(f"    {st}: {cnt} 条")
    print(f"\n  输出文件: {TO_LABEL_PATH}")
    print(f"\n下一步:")
    print(f"  1. 配置大模型 API，运行: python label_with_llm.py")
    print(f"  2. 导出训练数据: python export_train.py")


if __name__ == "__main__":
    main()
