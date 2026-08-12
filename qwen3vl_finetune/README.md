# Qwen3-VL 运动检查微调 —— 数据准备与训练方案

> 目标：微调端侧 Qwen3-VL，让"运动检查战报"与"教练问答"输出可靠（解决"乱说"问题）
> 基座：**Qwen3-VL-2B-Instruct**（hidden 2048 / 28 层 / heads 16 / kv_head 8 / head_dim 128 /
> intermediate 6144 / vocab 151936 tie embeddings，已与 HF 官方 config.json 逐项核对；
> 当前端侧部署 llm 权重 int4 ≈ 1176MB + visual 228MB）
> **微调必须基于同版本 HF 权重，训练后经 llmexport 同参数（int4）重新导出 MNN，
> 才能与现有 SME2/int8-KV 优化链路对比。**

---

## 〇、任务定义（两类，与 App 现有调用点一一对齐）

微调样本的 prompt **必须与 App 线上拼装逐字一致**，否则训完不迁移。

### Task 1：运动检查战报（SportAnalyzer.analyze）
- 输入图：单帧运动图（PNG）
- 输入文本：`SPORT_PROMPT`（JSON 输出规范）+ 三段可选 hint：
  - poseHint（pose_engine / keyframe_score / pose_quality_hint / stage_hint / placeholder_pose）
  - motionHint（inferred_sport_type / repetition_count / stage_hint / confidence / debug + 两条硬规则）
  - coachingHint（最多 12 条实测纠正事件：时间戳、id、severity、evidence）
- 期望输出：严格 JSON（sport_type / summary_title / repetition_count / stage /
  pose_quality / highlight / risk_tip / slogan / confidence）
- 关键学习点：
  1. **repetition_count 服从 motionHint 实测值**，单图不可臆造
  2. **risk_tip / highlight 必须锚定 coachEvents 证据**（提到事件与发生时间）
  3. sport_type 与 motionHint 高置信结论一致（squat/push_up 置信≥0.5 时不得输出 running）

### Task 2：教练问答（SportAnalyzer.answerCoachQuestion）
- 输入图：contact sheet（多帧拼图）
- 输入文本：用户问题 + 实测上下文（sport/reps/stage/confidence）
- 期望输出：中文 ≤2 句，含一条具体纠正；画面不完整时引导补拍；
  不做医疗诊断、不臆造次数

---

## 一、样本格式（ms-swift / Qwen-VL SFT 标准）

```json
{"messages": [
  {"role": "system", "content": "<system 文本>"},
  {"role": "user", "content": "<image>用户输入全文（与 App 拼装一致）"},
  {"role": "assistant", "content": "<标准答案>"}],
 "images": ["samples/images/xxx.jpg"]}
```

- system 统一为：`You are a professional on-device AI sports coach for AI Sport. Answer grounded only in the image and measured context.`
- 一行一个 JSON（train.jsonl / val.jsonl / eval.jsonl）

## 二、样本量与配比（目标）

| 类型 | 数量 | 来源 |
|---|---:|---|
| Task1 深蹲战报 | 300 | 真机视频抽帧 + 本地流水线真实 hint |
| Task1 俯卧撑战报 | 300 | 同上 |
| Task1 负样本（无人/遮挡/模糊） | 100 | 答案输出 unknown/低置信 |
| Task2 教练问答 | 300 | 基于上述素材构造问题 |
| 通用对话保鲜样本 | ~100 | 防止灾难性遗忘（开源中文图文 QA 抽样） |

> LoRA SFT 对格式类任务 500~1000 条足够；质量 > 数量，全部答案需人工审核。

## 三、数据生产流水线

```
1. 采集     真机录深蹲/俯卧撑/开合跳视频（含正误动作各若干组）
            → raw/videos/，命名 {运动}_{正误}_{编号}.mp4
2. 抽帧     每视频抽 8~16 关键帧 → raw/frames/<video_id>/
            （live_workout_* 历史目录可作存量素材）
3. 产 hint  用已微调 yolo26n-pose + ExerciseAnalyzer 跑每段视频，
            导出真实 motionHint / coachingHint 文本 → raw/hints/<video_id>.json
            （关键：hint 必须是真实流水线产出，不可手写伪造）
4. 拼样本   scripts/build_samples.py 按 App 逐字模板拼装 user 输入
5. 写答案   云端大模型（Qwen-VL-Max）看图+hint 生成候选答案
            → 人工逐条审核修正 → assistant 标准答案
6. 质检     规则校验：JSON 可解析、字段枚举合法、reps 与 hint 一致、
            无医疗诊断词 → scripts/validate_samples.py
7. 划分     85/15 train/val；eval.jsonl 独立不参与训练
```

## 四、训练（ms-swift LoRA）

```bash
# 显存参考：Qwen3-VL-2B + LoRA + 图像输入 ≈ 单卡 16~24GB 可跑
swift sft \
  --model Qwen/Qwen3-VL-2B-Instruct \
  --train_type lora --lora_rank 16 --lora_alpha 32 \
  --dataset data/train.jsonl --val_dataset data/val.jsonl \
  --num_train_epochs 3 --learning_rate 1e-4 \
  --max_length 4096 --gradient_accumulation_steps 4
```

## 五、部署与验证（对齐现有优化链路）

1. `llmexport` 导出 MNN（**int4 量化参数与当前版本一致**，visual 模块同步导出）
2. 推送到真机，用 `llm_bench` 复测：prefill/decode 速度、内存，
   与 SME2 总结汇报基线对比（性能不得退化）
3. 跑 eval.jsonl 评测（见下）
4. 替换 App assets，真机走一遍完整运动流程回归

## 六、评测集（eval.jsonl，固定 50 条，训练永不参与）

| 维度 | 条数 | 通过标准 |
|---|---:|---|
| 深蹲战报（含错误动作） | 15 | JSON 合法 + reps 与 hint 一致 + risk_tip 锚定证据 |
| 俯卧撑战报 | 10 | 同上 |
| 负样本（无人/遮挡） | 8 | sport_type=unknown 或低置信，不编造 |
| 教练问答 | 12 | ≤2 句、有具体纠正、无医疗诊断 |
| 通用保鲜 | 5 | 中文常识问答不退化 |

自动可判指标：JSON 合法率、枚举合法率、reps 准确率；
人工判指标：risk_tip 证据锚定率、话术专业度 1~5 分。
**基线先跑一遍（未微调模型）留档**，微调后同集对比才有意义。

## 七、目录结构

```
qwen3vl_finetune/
├── README.md                  本文档
├── data/
│   ├── train.jsonl            训练集
│   ├── val.jsonl              验证集
│   ├── eval.jsonl             固定评测集（50 条）
│   └── images/                样本引用图片（相对路径）
├── raw/
│   ├── videos/                采集视频
│   ├── frames/                抽帧
│   └── hints/                 本地流水线真实 hint 导出
├── scripts/
│   ├── build_samples.py       按 App 模板拼装样本骨架
│   └── validate_samples.py    规则质检
├── annotation/                多图文本标注系统（web+后端）
│   ├── server.py              零依赖后端（python server.py → http://127.0.0.1:8765）
│   ├── web/index.html         标注页面（图库多选/模板拼装/样本管理/导出）
│   ├── seed_samples.json      10 条种子样例（首次启动自动加载）
│   └── generate_seed.py       种子样例生成脚本
└── eval/                      评测输出（基线 vs 微调）
```

## 七-2、标注系统使用（annotation/）

```powershell
python qwen3vl_finetune\annotation\server.py
# 浏览器打开 http://127.0.0.1:8765
```

- **左栏图库**：自动扫描 `raw/` 下所有图片，点击加入当前样本（支持多图，按序对应 `<image>` 占位符，可排序/删除）
- **中间表单**：选 task 后填 hints 表单 → 一键拼装与 App 逐字一致的 user 文本；assistant 填人工审核后的标准答案；Ctrl+S 保存全部
- **右栏列表**：草稿/已审核状态、多图标记，点击加载编辑
- **导出**：顶部按钮导出 train/val/eval.jsonl（自动拷贝图片到 `data/images/`、重写相对路径、补齐 `<image>` 占位符）
- 样例格式参考：`data/seed_examples.jsonl`（10 条含多图样本，可直接喂 validate_samples.py 质检）

## 八、里程碑

1. ✅ 方案定稿（本文档）
2. ⬜ 采集 10 段真机视频（深蹲正/误、俯卧撑正/误、负样本场景）
3. ⬜ 本地流水线导出 hints + 拼装样本骨架
4. ⬜ 云端生成候选答案 + 人工审核（最耗时，目标一周内）
5. ⬜ 基线模型跑 eval.jsonl 留档
6. ⬜ ms-swift LoRA 训练
7. ⬜ llmexport 导出 + 真机性能/质量双验证
