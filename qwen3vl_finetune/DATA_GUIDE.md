# Qwen3-VL 微调数据准备指南

> 三步完成数据准备：**准备素材 → LLM 自动标注 → 导出训练数据**

---

## 快速开始

```powershell
# 1. 安装依赖
pip install opencv-python Pillow

# 2. 准备素材（放入视频/图片）
# 放到 qwen3vl_finetune/raw/videos/ 目录下

# 3. 一键准备
python prepare_data.py

# 4. 配置 API key 后自动标注
$env:LLM_API_KEY="your-api-key"
python label_with_llm.py

# 5. 导出训练数据
python export_train.py
```

---

## 第一步：准备素材

### 目录

```
qwen3vl_finetune/raw/videos/
├── pushup_01.mp4       # 俯卧撑视频
├── pushup_02.mp4
├── ...
├── pushup_20.mp4
├── squat_01.mp4        # 深蹲视频
├── ...
├── squat_15.mp4
├── boxing_01.mp4       # 拳击视频
├── ...
└── boxing_05.mp4
```

### 命名规则

```
{sport_type}_{序号}.{mp4|jpg|png}
```

- `sport_type`: `pushup` / `squat` / `boxing`（也支持 `jumping_jack` / `lunge` 等）
- `序号`: 两位数，如 `01`、`02`
- 支持格式: `.mp4`, `.avi`, `.mov`, `.mkv`, `.jpg`, `.png`

### 图片序列

也可以把一组帧图片放到目录中：

```
raw/videos/pushup_01/
├── frame_001.jpg
├── frame_002.jpg
└── ...
```

---

## 第二步：运行 prepare_data.py

```powershell
cd qwen3vl_finetune
python prepare_data.py
```

**处理内容：**
1. 扫描 `raw/videos/` 目录
2. 视频均匀抽取 6~8 帧（OpenCV）
3. 保存帧到 `data/images/{id}/frame_001.jpg` ...
4. 生成 contact sheet 拼图：`data/images/{id}_contact.jpg`
5. 生成待标注骨架：`data/to_label.jsonl`

**输出 to_label.jsonl 每条格式：**

```json
{
  "id": "pushup_01_report",
  "sport_type": "push_up",
  "task": "report",
  "images": ["images/pushup_01_contact.jpg"],
  "frame_paths": ["images/pushup_01/frame_001.jpg", ...],
  "frame_count": 8,
  "user_prompt": "（与App端一致的完整prompt，含占位hints）",
  "assistant": "TODO: 请用大模型标注",
  "status": "pending"
}
```

**断点续跑：** 已标注（`status=labeled`）的条目不会重复处理。

---

## 第三步：LLM 自动标注

### 配置 API

编辑 `label_with_llm.py` 中的 `API_CONFIG`，或使用环境变量：

```powershell
# 通义千问 Dashscope
$env:LLM_BASE_URL="https://dashscope.aliyuncs.com/compatible-mode/v1"
$env:LLM_MODEL="qwen-vl-max"
$env:LLM_API_KEY="sk-xxxxxxxxxxxxxxxx"

# OpenAI
$env:LLM_BASE_URL="https://api.openai.com/v1"
$env:LLM_MODEL="gpt-4o"
$env:LLM_API_KEY="sk-xxxxxxxxxxxxxxxx"

# 本地 Ollama
$env:LLM_BASE_URL="http://localhost:11434/v1"
$env:LLM_MODEL="llava"
$env:LLM_API_KEY=""
```

### 运行

```powershell
python label_with_llm.py
```

- 自动处理所有 `status=pending` 的条目
- 多模态输入：将帧图片 base64 编码发送给 LLM
- 失败自动重试（最多 3 次）
- 每 5 条保存一次进度（支持断点续跑）

### 人工审核

标注完成后，可打开 `data/to_label.jsonl` 逐条检查 `assistant` 字段：
- Task1 (report): 应为合法 JSON，包含 sport_type/pose_quality/highlight/risk_tip 等字段
- Task2 (coach_qa): 应为简洁中文回答（≤2句）

如需修改，直接编辑 `assistant` 字段，保持 `status=labeled`。

---

## 第四步：导出训练数据

```powershell
python export_train.py
```

**输出：**
- `data/train_new.jsonl` — 训练集（85%）
- `data/val_new.jsonl` — 验证集（15%）

**格式与现有 `data/train.jsonl` 完全兼容：**

```json
{
  "messages": [
    {"role": "system", "content": "..."},
    {"role": "user", "content": "<image>..."},
    {"role": "assistant", "content": "..."}
  ],
  "images": ["images/pushup_01/frame_001.jpg", ...],
  "task": "report",
  "reviewed": true
}
```

**可选参数：**

```powershell
python export_train.py --ratio 0.9              # 自定义训练集比例
python export_train.py --out_suffix _v2         # 输出文件加后缀
python export_train.py --seed 123               # 自定义随机种子
```

---

## 目录结构

```
qwen3vl_finetune/
├── prepare_data.py          # 一键数据准备
├── label_with_llm.py        # LLM 自动标注
├── export_train.py          # 导出训练格式
├── raw/
│   ├── videos/              # 用户放入的视频/图片
│   └── hints/               # 本地流水线 hint（已有）
├── data/
│   ├── to_label.jsonl       # 待标注骨架（prepare_data.py 生成）
│   ├── train_new.jsonl      # 训练集（export_train.py 生成）
│   ├── val_new.jsonl        # 验证集（export_train.py 生成）
│   ├── train.jsonl          # 原有训练集（不修改）
│   └── images/              # 帧图片和 contact sheet
│       ├── pushup_01/
│       │   ├── frame_001.jpg
│       │   └── ...
│       └── pushup_01_contact.jpg
└── scripts/
    └── build_samples.py     # 原有拼装脚本（不修改）
```

---

## 常见问题

**Q: 如何合并新旧训练数据？**  
将 `data/train_new.jsonl` 内容追加到 `data/train.jsonl`，注意去重。

**Q: 标注质量不满意怎么办？**  
直接编辑 `data/to_label.jsonl` 中的 `assistant` 字段，然后重新运行 `export_train.py`。

**Q: 如何处理 LLM 标注失败的条目？**  
失败的条目保持 `status=pending`，重新运行 `label_with_llm.py` 即可只处理未完成的。

**Q: 支持哪些运动类型？**  
内置支持：`pushup`(俯卧撑)、`squat`(深蹲)、`boxing`(拳击)。  
扩展：在 `prepare_data.py` 的 `SPORT_TYPE_MAP` 和 `COACH_QUESTIONS` 中添加。
