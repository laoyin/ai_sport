# SME2 优化与 Kernel 级探索总结汇报

> 项目：AI Sport（阿里 AI 比赛决赛）· Qwen3-VL 端侧推理加速线
> 设备：① REDMI 2604FRK1EC（天玑9500，mt6993） ② vivo V2509A（mt6993），均 ARMv9 + sme/sme2
> 模型：Qwen3-VL-MNN（1.15GiB，权重 int4，`aMaxOrBits=4`）
> 引擎：MNN（`-DMNN_SME2=ON`，运行时 `division_ratio=41, sme_core_num=2, dynamic_option=8`）
> 关联原始数据：`A_B_汇报数据.md`、`算子级Profiling分析.md`

---

## 〇、一页结论（答辩速览）

| 优化项 | 阶段 | 实测收益 | 状态 |
|---|---|---|---|
| **开启 SME2（官方 GEMM 内核）** | Prefill | **+25% ~ +50%**（双设备复现） | ✅ 已落地 App |
| 开启 SME2 | Decode | 持平（访存墙，符合理论） | ✅ 符合预期 |
| SME2/NEON 混合比调优（ratio=41） | 全链路 | 多线程最优调度配比 | ✅ 已落地 App |
| **KV-Cache Int8（attention_mode 9）** | Decode | **+4~5%（REDMI）/ +12%（vivo）** | ✅ 已落地 App |
| 自研流式 SVE Softmax 内核 | Attention | **负结论**（布局锁死 8 宽） | 证据留档 |
| Q 动态量化 SME2 化 | Attention | **负结论**（占比 ≈0.003%） | 证据留档 |

**一句话版**：SME2 打在 prefill 92% 计算量的 GEMM 上，实测提速 25%~50%；decode 是权重带宽墙，
用 KV int8 再取 5%~12%；kernel 级继续下钻的两个自研方向均以实测数据证伪——
**每一步"做"与"不做"都有算子级数据支撑。**

---

## 一、开启 / 不开启 SME2 的 A/B 结论

### 1.1 方法（严格单变量）

- 两组构建**仅差 `-DMNN_SME2=ON/OFF`**（KleidiAI 均关闭），运行时配置完全一致
- warmup 1 轮丢弃 + on/off 交替各 3 轮 + 轮间冷却 12~25s 抑制温控漂移
- 复现脚本：`benchmark/sme2_bench.ps1`

### 1.2 结果

| 设备 | Prefill OFF | Prefill ON | **提升** | Decode OFF | Decode ON | Decode |
|---|---:|---:|---:|---:|---:|---|
| REDMI（天玑9500） | 95.80 | **143.57** | **+49.9%** | 22.92 | 22.47 | -2.0%（噪声内） |
| vivo V2509A | 82.39 | **102.94** | **+25.0%** | 14.90 | 14.02 | -5.9%（噪声内） |

- REDMI 三次独立复测：**+49.9% / +54.0% / +46.7%**，加速比稳定在 +47%~+54%
- **峰值内存 ON 1899MB vs OFF 1985MB（-4.4%）**：SME2 开启后内存反而更省
- vivo 机 decode 轮间方差大（14.17/16.73/13.81），判定为温控/功耗限制，
  但 Prefill 各自轮间极稳定，+25% 结论可信；双机型方向一致、可复现

### 1.3 排障亮点（首测反常的根因定位）

首测曾出现 SME2 ON 反而慢（decode -9.3%）。排查发现 sme2-on 构建目录额外开启了
`MNN_KLEIDIAI_DEFAULT_ON=ON`，运行时 **KleidiAI kernel 与 MNN 原生 SME2 kernel
竞争派发**拖慢推理。将构建严格隔离为单变量后重测，加速恢复至 +49.9%。

**经验**：端侧指令集 A/B 必须保证「编译期单变量 + 运行时同配置 + warmup/交替/冷却」。

### 1.4 为什么 Prefill 大涨而 Decode 持平（算子级证据）

`llm_bench --profile` 实测耗时分布：

| 场景 | Convolution（线性层/GEMM） | Attention | 其余 |
|---|---:|---:|---:|
| Prefill（p=1024） | **83.7% 时间 / 92.5% Flops** | 11.2% | <5.1% |
| Decode（p=128,n=256） | **89.3% 时间 / 99.7% Flops** | 5.3% | <5.4% |

- **Prefill**：92.5% 计算集中在大矩阵 GEMM，正是 SME2 可伸缩矩阵指令
  （ZA tile + 外积指令）的目标负载 → 加速发生在占比最高的算子上，不是碰运气
- **Decode**：线性层退化为 GEMV（权重×单向量），每 token 需流式读取全部 1.15GiB
  权重，属 **weight-streaming 带宽墙**；计算指令再快也要等内存，持平符合理论
- 推论：decode 的对症手段是**降访存**（KV int8、低比特权重），而非继续堆计算指令

---

## 二、SME2 运行时调优

### 2.1 SME2/NEON 混合比（`cpu_sme2_neon_division_ratio`）

MNN SME2 线程与 NEON 线程的分工比例。在 4 线程配置下遍历候选（41/49/33），
**ratio=41 为本模型多线程最优**，与 `cpu_sme_core_num=2`（SME 大核数）配套，
已写入 App `mnn_jni.cpp` 运行时下发参数。

### 2.2 KV-Cache Int8 量化（attention_mode 8 → 9）

`-qatten 1` 开启 Int8 Q,K，KV cache 访存减半 + QK GEMM 走官方 int8 SME2 内核：

| 设备 | Decode 收益 | Prefill 收益 | 备注 |
|---|---|---|---|
| REDMI | **+4~5%**（σ≤0.18，一致性高） | +15~40%（方差大） | 理论上限 ≈ Attention 占比 5.3%，实测打满 |
| vivo | **+12%** | 持平 | 慢设备上 KV 访存相对占比更高，收益放大 |

- 零开发成本的运行时开关，两台 SME2 设备方向一致、均为正收益
- 已落地 `mnn_jni.cpp`（attention_mode 9）；Int8 Q,K 为有损量化，
  **待办：真机验证教练问答回复质量无退化**

---

## 三、Kernel 级自主探索（创新点与负结论）

在官方 SME2 GEMM 之上，对 Attention 流水线空白点做了两轮 kernel 级下钻，
均以**实测数据闭环**——负结论本身就是分析深度的证据。

### 3.1 尝试一：流式 SVE Softmax 内核（MNNSoftmaxFp16_SME2.S）

**动机**：Attention 融合算子内 Softmax 无 SME2 版本，prefill 占比可观。

**过程**：
1. 写成流式 SVE 汇编内核并接入 MNN fp16 dispatcher（`rdvl` 守卫 + 回落机制）
2. 上机 A/B（交错跑序 6 轮 + llm_demo 正确性验证）→ 数据无差异
3. 深挖根因：写探针实测发现设备 **普通 SVE VL=128bit、流式 SVL=512bit**，
   内核守卫静默回落 C++——先修正守卫，再按 SVL=512 重写内核（V2）
4. V2 探针确认 lane 映射（widen：fcvtlt=偶/fcvt=奇 lane；narrow：全向量交错）
5. **最终证伪**：重读参考实现发现 pack-8 score 布局中，同一行的块按
   `outside×16` 字节 stride 散布——**宽向量无法连续加载一行，per-row 归约
   被布局锁死在 8 fp16 = 128bit = NEON 宽度**，SME2 对该布局无收益

**结论（布局判据）**：Softmax 保持官方 C++ 实现；V1 内核保留在源码树
（编译全绿，注册行注释关闭，`make_baseline.py on/off` 可切换）作为能力储备。

### 3.2 尝试二：Q 动态量化 SME2 化（DynamicQuanInput_ARM82）

**动机**：element-wise、内存连续、decode 热路径，看似满足宽向量条件。

**过程（工作量审计）**：
1. 定位调用点：仅 `-qatten 1` 且 fp16 路径启用（`CPUAttention.cpp` L440-482）
2. 计算单次工作量：`seqLen×numHead` 行 × 128 fp16 ≈ **15KB 访存**，
   decode 每 token 仅 ~1μs / 45ms ≈ **0.003%**
3. 现有实现已是官方深度优化 NEON 汇编（224 fp16/趟展开）
4. 旁证：整个 qatten=1 模式开启后 decode 也仅 +3~5%

**结论（占比判据）**：即使内核提速 10 倍，整机收益 0.003%，不值得投入。

### 3.3 沉淀的方法论：Kernel 级优化四条铁律

| # | 判据 | Softmax（证伪点） | Q 量化（证伪点） |
|---|---|---|---|
| 1 | 访存连续性（element-wise/按行连续） | ✗ stride 散布 | ✓ |
| 2 | 归约粒度 ≫ 向量宽 | ✗ 锁死 8 宽 | ✓ |
| 3 | 时间占比（profiling ≥2%） | 边缘 | ✗ ≈0.003% |
| 4 | 算术强度（compute-bound 优先） | — | ✗ 访存型 |

**决策公式**：`宽向量收益 = 连续访存 × (归约粒度 ÷ 向量宽) × 时间占比`，
任一项趋零即放弃。

### 3.4 硬件事实库（探针实测，答辩可引用）

- 流式 **SVL=512bit**（32 fp16 lane）、普通 SVE VL=128bit，8 核全支持、多线程稳定
- widen 映射：`fcvtlt`=偶 lane、`fcvt`=奇 lane；narrow 为全向量交错
  （`h[2i]←z1[i]`）——均与文档直觉相反，探针实机确认
- CPU 拓扑 4+3+1（2.7/3.5/4.21GHz）
- 设备陷阱：libc `printf` 在流式模式下 SIGILL，探针程序必须用 raw `write()`

---

## 四、工程现状与落地清单

| 项 | 状态 |
|---|---|
| App 内嵌 `libMNN.so` | SME2-ON、KleidiAI-OFF，与 benchmark 优胜组一致 |
| `mnn_jni.cpp` 运行时参数 | dynamic_option=8 / power=high / division_ratio=41 / sme_core_num=2 / attention_mode=9 |
| Softmax SME2 内核 | 源码树保留（编译通过），注册关闭，生产走已验证 C++ 路径 |
| 性能埋点 | `PERF_INIT` / `PERF`（ttft、tok/s、内存）/ `POSE_PERF`，logcat 现场可验证 |
| 复现资产 | `benchmark/sme2_bench.ps1`、设备端 `/data/local/tmp/qwenbench/` 探针与脚本 |

**现场验证命令**：
```bash
adb logcat -c && adb logcat -s AI_SPORT_JNI AI_SPORT_POSE MNNJNI
```

## 五、结论与后续方向

1. **kernel 级空间在本机型已基本穷尽**：GEMM 官方 SME2 化 + 混合比调优吃掉了
   算力侧收益；decode 天花板是权重带宽，两轮自研探索从「布局」「占比」两个
   维度完成了穷尽性论证
2. **答辩叙事**：不止"用了 SME2"，而是完成了 profiling 下钻 → 自研内核 →
   A/B 实测 → 负结论归因的完整 kernel 级工程闭环，每个决策有数据支撑
3. **剩余收益在产品维度**：Int8 Q,K 生成质量验证、AI 教练 prompt 归因修正、
   固定评测集、深蹲实机计数验证
