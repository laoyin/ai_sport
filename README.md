# AI Sport —— 端侧 AI 运动教练

## 喜报 - 2026年8月15 拿下阿里手机端的AI应用比赛 第二名

> 完全离线运行的 Android AI 运动助手：看得懂动作、数得准次数、喊得出纠正、答得了问题。
> 姿态识别、动作计数、语音交互、大模型问答全部在手机本地完成，无需网络。

## Open Source

- GitHub: [https://github.com/laoyin/ai_sport](https://github.com/laoyin/ai_sport)
- 产品官网: [https://laoyin.github.io/ai_sport/](https://laoyin.github.io/ai_sport/)

## APP 页面

<p align="center">
  <img src="doc/app-页面1.jpg" alt="APP页面1" width="42%" />
  <img src="doc/APP页面2.jpg" alt="APP页面2" width="42%" />
</p>

<p align="center">
  <img src="doc/app实时.jpg" alt="APP实时页面" width="50%" />
</p>

<p><img src="doc/标注平台.png" alt="标注平台" width="80%" />
</p>

---

## 一、本次版本升级（v2.0）

| 模块 | 升级内容 |
|---|---|
| **语音教练模式（新）** | ASR + TTS + 大模型三位一体：喊"教练"唤醒，语音提问、语音回答，运动中完全免提 |
| **实时动作纠正（新）** | 训练中实时检测身体不直 / 下蹲不够深 / 手臂没伸直，TTS 即时播报纠正口令 |
| **姿态模型升级** | 自标注数据微调的 YOLO26n-pose（fp16 MNN），替换通用模型，俯卧撑等俯视角动作检测更准 |
| **计数模型升级** | 基于 ConvTinyTransformer 的 rep_counter 序列计数模型（滑窗投票），战报级计数 |
| **关键系统 bug 修复** | 见下方"系统稳定性修复"章节 |
| **性能优化** | SME2 指令集加速（Prefill +25%~+50%）、关键点时序平滑、置信度门控、状态机迟滞带 |
| **UI 商业化改造** | 首页 / 实时训练 / 战报 / 个人中心 / 开发者页全套商业级视觉重构 |

---

## 二、系统总览

AI Sport 打通了 **"采集 → 感知 → 认知 → 表达"** 的完整端侧闭环：

```
┌─────────────────────────────────────────────────────────────┐
│  采集层   相机实时流 / 相册视频 / 相册图片 / 麦克风 16kHz 音频流  │
├─────────────────────────────────────────────────────────────┤
│  感知层   YOLO26n-pose MNN（12 关键点）                        │
│           ConvTinyTransformer rep_counter（滑窗计数）          │
│           Sherpa Paraformer MNN（离线中文 ASR）+ 能量 VAD      │
├─────────────────────────────────────────────────────────────┤
│  认知层   规则引擎：角度/躯干线性度 → 实时教练口令（毫秒级）      │
│           Qwen3-VL-MNN：多帧连拍 + 运动摘要 → 教练问答/点评      │
├─────────────────────────────────────────────────────────────┤
│  表达层   TTS 中文语音播报 / 骨架叠加实时预览 / 运动战报          │
│           宣传海报合成 / 训练历史与洞察                          │
└─────────────────────────────────────────────────────────────┘
```

### 核心功能

1. **实时运动训练**：相机实时姿态识别 + 骨架叠加渲染，俯卧撑 / 深蹲自动计数，
   卡路里与时长实时统计，停止后自动生成运动战报（含关键帧回放、时间线、AI 点评）。
2. **语音教练（免提）**：训练中说"教练，我做了多少个"、"教练，我动作标准吗"，
   ASR 识别后：数据类问题本地即时回答；动作类问题把最近数帧连拍送 Qwen3-VL
   大模型分析，回答通过 TTS 播报，全程不用碰手机。
3. **实时动作纠正**：连续 4 帧确认动作错误 + 8 秒冷却防轰炸，
   训练中即时语音提醒（"收紧核心，让肩、髋和脚踝保持一条直线"）。
4. **视频/图片分析**：自动抽取关键帧，Qwen3-VL 生成结构化运动点评，
   骨架叠加宣传海报一键保存到相册。
5. **训练数据闭环**：labelme 标注平台 → YOLO26n-pose 微调 → ONNX → MNN，
   数据、训练、部署全链路自有；Qwen3-VL 微调实验见 `qwen3vl_finetune/`。

---

## 三、语音教练模式（本版重点）

### 交互流程

```
用户说"教练……" ──► 能量 VAD 分段 ──► Sherpa ASR 离线识别
                                          │
        ┌─────────────────────────────────┤
        ▼                                 ▼
  本地命令直达（毫秒级）           动作问题 → Qwen3-VL 大模型
  · 多少个 / 卡路里 / 多久          · 最近动作连拍(contact sheet)
  · 结束训练 / 关闭语音             · + 当前运动摘要作上下文
        │                                 │
        └────────────► TTS 中文播报 ◄─────┘
                    （播报期间暂停拾音，播完自动恢复，防自激）
```

### 技术要点

- **离线 ASR**：sherpa-mnn Paraformer 中文模型（`assets/sherpa-asr/`），
  反射式适配器设计，模型缺失时优雅降级不影响主流程。
- **免提 VAD**：自适应噪声底校准 + 动态阈值，800ms 尾静音截断，
  最短 450ms 有效语音过滤咳嗽/杂音；Silero 神经 VAD 已预留接口
  （与 sherpa 的 MNN 线程池并发存在冲突，默认关闭，代码中标注）。
- **唤醒词**："教练 / 小Q"，无唤醒词的语音自动忽略，避免误触发。
- **大模型问答**：`SportAnalyzer.answerCoachQuestion()` 将最近动作关键帧
  拼成连拍图 + 运动摘要（次数/阶段/置信度）注入 prompt，
  约束"不诊断疾病、不编造次数"，回答经 TTS 播报。
- **实时纠正引擎**：`RealtimeCoach` 基于躯干线性度与肘角规则，
  4 帧连续确认 + 单条 8 秒冷却 + 全局冷却，防误报防轰炸。

---

## 四、模型矩阵（全部端侧 MNN）

| 模型 | 用途 | 规格 |
|---|---|---|
| `yolo26n-pose-finetuned.mnn` | 姿态估计（12 关键点） | 自标注数据微调，fp16，约 6MB |
| `rep_counter.mnn` | 动作次数序列计数 | ConvTinyTransformer，55 维特征，SEQ_LEN=32 |
| `qwen3-vl-mnn` | 视觉问答 / 运动点评 / 教练问答 | 多模态大模型，SME2 加速构建 |
| `sherpa-asr` (Paraformer) | 离线中文语音识别 | MNN 后端 |
| TTS | 中文语音播报 | Android 系统 TextToSpeech |

模型缓存机制：App 启动时按 APK `lastUpdateTime` 校验内部缓存，
模型更新后自动重新释放，杜绝"装了新包跑旧模型"。

---

## 五、性能数据（真机实测）

### SME2 指令集加速（Qwen3-VL-MNN，两台 ARMv9 设备 A/B）

| 设备 | Prefill OFF | Prefill ON | 提升 |
|---|---|---|---|
| REDMI 2604FRK1EC（天玑9500） | 95.80 tok/s | **143.57 tok/s** | **+49.9%** |
| vivo V2509A | 82.39 tok/s | **102.94 tok/s** | **+25.0%** |

- 三次独立复测加速比稳定在 +47%~+54%，跨机型可复现；开启 SME2 峰值内存反而 -4.4%。
- App 内嵌 `libMNN.so` 即 SME2-ON 优胜构建，运行时参数与 benchmark 完全一致。
- 详见 [benchmark/A_B_汇报数据.md](benchmark/A_B_汇报数据.md)。

### 端侧性能埋点（logcat 现场可验证）

- `PERF_INIT`：模型加载耗时 + RSS/峰值内存（tag `AI_SPORT_JNI`）
- `PERF`：单次推理 ttft_ms / prefill tok/s / decode tok/s / 内存
- `POSE_PERF`：姿态识别单帧平均/最大耗时（每 30 帧一条，tag `AI_SPORT_POSE`）

```bash
adb logcat -c && adb logcat -s AI_SPORT_JNI AI_SPORT_POSE MNNJNI
```

---

## 六、系统稳定性修复（v2.0 已解决）

| 问题 | 根因 | 修复 |
|---|---|---|
| 新模型装机不生效，计数一直是 0/1 | 模型缓存只判断文件存在，同名同大小永不刷新 | APK `lastUpdateTime` 版本标记，更新即强制重释放 |
| 姿态检测全错 | CameraX 内置 `toBitmap()` 成员方法屏蔽了同名扩展函数，旋转/缩放从未执行，模型一直收横置帧 | 重命名为 `imageToBitmap()`，旋转 + 降采样恢复生效 |
| 实时画面一帧一帧卡顿 | 分析流分辨率被 HAL 解析成裁剪限速流 + RGBA 输出退化 + 录像三流挤占 | 去掉分辨率指定、改回 YUV、录像流 A/B 调优 |
| 实时计数与战报不一致 | 实时滑窗状态机与全序列投票两条链路独立 | 战报以实时累计值为下限（live_floor），双向对齐 |
| 遮挡时骨架瞬移、幻影计数 | 低置信度关键点参与计算 | One Euro 时序平滑 + 检测分 <0.25 门控 + 状态机 ±6° 迟滞带 |

---

## 七、代码入口

| 模块 | 文件 |
|---|---|
| App UI / 导航 | [app/src/main/java/com/aisport/ui/MainActivity.kt](app/src/main/java/com/aisport/ui/MainActivity.kt) |
| 实时训练会话 | [camera/LiveWorkoutSession.kt](app/src/main/java/com/aisport/camera/LiveWorkoutSession.kt) |
| 相机帧分析 | [camera/RealtimeFrameAnalyzer.kt](app/src/main/java/com/aisport/camera/RealtimeFrameAnalyzer.kt) |
| 实时纠正教练 | [coach/RealtimeCoach.kt](app/src/main/java/com/aisport/coach/RealtimeCoach.kt) |
| 免提语音监听（VAD） | [voice/HandsFreeVoiceMonitor.kt](app/src/main/java/com/aisport/voice/HandsFreeVoiceMonitor.kt) |
| 离线 ASR 适配 | [voice/SherpaAsrDecoder.kt](app/src/main/java/com/aisport/voice/SherpaAsrDecoder.kt) |
| TTS 播报 | [voice/TtsSpeaker.kt](app/src/main/java/com/aisport/voice/TtsSpeaker.kt) |
| 姿态估计 JNI | [pose/NativePoseEstimator.kt](app/src/main/java/com/aisport/pose/NativePoseEstimator.kt) |
| 计数模型 JNI | [rep/NativeRepCounter.kt](app/src/main/java/com/aisport/rep/NativeRepCounter.kt) |
| 动作分析/计数规则 | [exercise/ExerciseAnalyzer.kt](app/src/main/java/com/aisport/exercise/ExerciseAnalyzer.kt) |
| Qwen3-VL 分析/问答 | [vision/SportAnalyzer.kt](app/src/main/java/com/aisport/vision/SportAnalyzer.kt) |
| MNN JNI 层 | [app/src/main/cpp/mnn_jni.cpp](app/src/main/cpp/mnn_jni.cpp) |
| 训练与数据管线 | [training/README.md](training/README.md) |

---

## 八、编译与运行

1. 使用 Android Studio 打开 `ai_sport/` 工程（含 gradle wrapper）。
2. 模型资源由 Gradle 任务自动同步：
   - 姿态模型：工作区根目录 `yolo26n-pose-finetuned.mnn`
   - 计数模型：`rep_counter.mnn`
   - Qwen3-VL：`../qwen3-vl-mnn/`
   - MNN 运行时：`../MNN/MNN/build-android-arm64-4b-sme2-on`（SME2 优胜构建）
3. 直接 Run 到 ARMv9 真机（推荐支持 SME2 的天玑 9500 平台）。

模型转换（Docker 内 MNNConvert）：

```bash
docker exec busy_cori /workspace/MNN/build-linux-converter/MNNConvert \
  -f ONNX \
  --modelFile /workspace/ai_sport/yolo26n-pose-finetuned.onnx \
  --MNNModel /workspace/ai_sport/yolo26n-pose-finetuned.mnn \
  --fp16 --bizCode AI_SPORT
```


```bash
Set-Location "D:\open-project\ali_ai_match\ai_sport\qwen3vl_finetune\data"

$env:CUDA_VISIBLE_DEVICES="0"
$env:PYTORCH_CUDA_ALLOC_CONF="expandable_segments:True"

swift sft `
  --model "Qwen/Qwen3-VL-2B-Instruct" `
  --use_hf true `
  --dataset ".\train.jsonl" `
  --split_dataset_ratio 0 `
  --tuner_type lora `
  --torch_dtype bfloat16 `
  --freeze_vit true `
  --freeze_aligner true `
  --target_modules all-linear `
  --lora_rank 8 `
  --lora_alpha 32 `
  --lora_dropout 0.05 `
  --learning_rate 5e-5 `
  --num_train_epochs 15 `
  --per_device_train_batch_size 1 `
  --gradient_accumulation_steps 4 `
  --max_length 4096 `
  --max_pixels 200704 `
  --warmup_ratio 0.1 `
  --gradient_checkpointing true `
  --logging_steps 1 `
  --save_strategy epoch `
  --save_total_limit 3 `
  --dataset_num_proc 1 `
  --dataloader_num_workers 0 `
  --load_from_cache_file false `
  --output_dir "..\output\qwen3vl_2b_sport_lora"
```


---

## 九、项目进展

- [x] 数据标注平台 + 100 个俯卧撑视频标注
- [x] YOLO26n-pose 微调训练（自标注数据）并部署端侧
- [x] ConvTinyTransformer 序列计数模型训练与部署
- [x] 实时训练：姿态叠加、自动计数、卡路里/时长统计、运动战报
- [x] 实时动作纠正（TTS 口令播报）
- [x] 语音教练：免提唤醒 + 离线 ASR + 大模型问答 + TTS 回答
- [x] SME2 指令集加速 A/B 验证并落地 App
- [x] 关键系统 bug 清零（模型缓存 / 图像旋转 / 实时帧率 / 计数一致性）
- [x] Qwen3-VL LoRA 微调实验（ms-swift 框架）：自建多图标注系统产出
      coach_qa / 运动点评样本；当前标注数据量太少，效果提升不明显，
      待扩充标注规模后再验证
- [ ] 完成 1000 个俯卧撑视频标注，进一步提升计数泛化
- [ ] 扩充 Qwen3-VL 微调数据，强化小模型运动教练纠正能力
- [ ] 扩展更多动作类型（开合跳、波比跳、拳击）
