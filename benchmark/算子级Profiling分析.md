# Qwen3-VL 算子级 Profiling 分析（决赛答辩材料）

> 设备：REDMI 2604FRK1EC（天玑9500，sme2:1）
> 工具：MNN 官方 `llm_bench --profile`（SME2-ON / SME2-OFF 两组构建，与 A/B benchmark 同源）
> 模型：Qwen3-VL-MNN（llm.mnn，1.15GiB 权重）
> 运行时配置与 App `mnn_jni.cpp` 完全一致：thread_num=4, precision=low, dynamic_option=8,
> sme_core_num=2, division_ratio=41, kv_cache=true
> 场景：PREFILL = prompt 1024 tok + decode 32 tok；DECODE = prompt 128 tok + decode 256 tok
> 日期：2026-08-06

## 一、算子耗时分布（Profiler 按类型聚合，loops=1）

### Prefill 主导场景（p=1024, n=32）

| 算子类型 | 耗时占比 | Flops 占比 | 解读 |
|---|---:|---:|---|
| **Convolution（含全部线性层）** | **83.7%** | **92.5%** | QKV/O 投影 + MLP，prefill 大 GEMM 主战场 |
| **Attention（融合算子）** | **11.2%** | 7.4% | 已用融合 kernel（attention_mode=8），含 Softmax |
| Raster（布局变换） | 2.6% | 0.07% | 纯访存：转置/切片/重排 |
| UnaryOp | 1.1% | 0.01% | 激活/类型运算，逐元素 |
| LayerNorm | 0.6% | 0.01% | 逐行归约，访存型 |
| BinaryOp | 0.5% | 0.02% | 逐元素 |
| While / Cast | <0.4% | ~0 | 控制流开销可忽略 |

### Decode 主导场景（p=128, n=256，真实 KV-cache 逐步生成）

| 算子类型 | 耗时占比 | Flops 占比 | 每步调用 |
|---|---:|---:|---:|
| **Convolution（线性层，GEMV 形态）** | **89.3%** | **99.7%** | 366 次/token |
| Attention（融合算子） | 5.3% | 0.3% | 52 次/token |
| Raster | 2.1% | 0.07% | 858 次/token |
| LayerNorm / UnaryOp / BinaryOp | ~2.3% | ~0.05% | 逐元素为主 |

## 二、结论（答辩口径）

### 1. SME2 打的就是正确的位置
Prefill 阶段 92.5% 的计算量集中在 Convolution/线性层（大矩阵 GEMM），
这正是 SME2 可伸缩矩阵指令（ZA tile + MMLA 外积指令）的目标负载。
官方 A/B 实测 Prefill +25%~+50%（见 `A_B_汇报数据.md`），与算子分布自洽：
**加速发生在占 92% flops 的算子上，而不是边缘算子碰运气。**

### 2. Decode 持平是"访存墙"，不是优化缺位
Decode 每 token 的线性层是 GEMV（权重矩阵 × 单向量）：
flops 占比 99.7% 但单算子每次仅 ~240μs，时间消耗在**流式读取权重**
（1.15GiB 权重每个 token 都要过一遍），算力指令再快也要等内存。
这是 weight-streaming 型负载的理论上限，业界（llama.cpp/GGML、
KleidiAI）对 decode 的提速手段同样不是计算指令，而是**降权重位宽**。

### 3. 剩余优化空间的诚实排序（kernel 级路线图）

| 方向 | 目标算子 | 预期收益 | 说明 |
|---|---|---|---|
| **权重低比特量化**（int4/int8） | Convolution-decode | Decode 显著 | 直接砍访存量，是对 decode 唯一对症的 kernel 级手段；MNN 已支持，可作为下一步 |
| SME2 GEMV 打包流水线 | Convolution-decode | Decode 小幅 | 多向量加载+MOPA 累加，缓解加载延迟 |
| Attention SME2 化（MMLA 做 score×V） | Attention | 5%×提升系数 | 收益上限被占比锁死，优先级低 |
| Raster 消除/融合 | Raster | ≤2.6% | 图优化层面，非 kernel |
| LayerNorm/Unary | 逐元素 | ≤2% | 不值得 |

### 4. 一句话答辩版
"我们对 Qwen3-VL 做了算子级 profiling：prefill 92% 的计算在 GEMM，
SME2 矩阵指令精准覆盖这部分，实测提速 25%~50%；decode 是权重访存瓶颈型负载，
计算指令收益有限符合理论，下一步方向是低比特量化而不是继续堆指令集——
**每一步优化决策都有算子级数据支撑。**"

## 三、方法学与数据可信度

- `--profile` 在每个算子前后插入回调并对输出张量做 `wait()` 强同步，
  绝对耗时被放大（本数据 total ≈ 真实端到端的 2 倍），
  **占比结构可信，绝对值不可与 A/B benchmark 直接对比**。
- Profiling 模式下 SME2 ON/OFF 的逐算子差值落在轮间噪声内
  （同构建同场景两次运行 Convolution 亦有 ±7% 漂移，温控所致），
  因此 SME2 收益结论以**phase-level A/B**（`A_B_汇报数据.md`，
  warmup+交替+冷却的严格方法）为准，本文档只回答"时间花在哪、为什么"。
- 原始输出：`qwen_profile_out.txt`（速度汇总）+ `qwen_profile_logcat.txt`
  （Android 构建下 MNN_PRINT 走 logcat tag `MNNJNI`，已留档）。

## 四、复现命令

```bash
# 设备端（二进制与模型已由 sme2_bench.ps1 / 手工推送至 /data/local/tmp/qwenbench）
cd /data/local/tmp/qwenbench/on   # 或 off
export LD_LIBRARY_PATH=$PWD
./llm_bench -m ../model/config.json -t 4 -c 2 -p 1024 -n 32 \
  -rep 1 -kv true -scn 2 -mr 41 -dyo 8 -load false --profile
# 表格输出在 logcat：
adb logcat -d -s MNNJNI:V
```

注意：`-load false` 必需（`-load true` 会在 debug 回调设置前完成模块加载，
导致 profiling 表为空）。
