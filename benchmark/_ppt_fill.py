# -*- coding: utf-8 -*-
"""基于官方模板 HappyQwensday-ppt模版.pptx 生成决赛答辩 PPT（18 页版）。

- 8 页用模板背景（仅替换模板文本框文字，保留版式）
- 10 页新增（复制 slide2 版式 + 程序化渲染：色条标题 / 大数字 chip /
  斑马纹表格 / 卡片 / 重点数字橙色高亮），全部为独立文本框可直接手动编辑
- 内容源：doc/PPT答辩内容.md（18 页完整版）

输出：AI_Sport_决赛答辩.pptx
"""
import sys

sys.stdout.reconfigure(encoding="utf-8")
from pptx import Presentation
from pptx.dml.color import RGBColor
from pptx.enum.shapes import MSO_SHAPE
from pptx.enum.text import PP_ALIGN, MSO_ANCHOR
from pptx.oxml.ns import qn
from pptx.util import Cm, Pt
from lxml import etree

TEMPLATE = r"d:\open-project\ali_ai_match\ai_sport\HappyQwensday-ppt模版.pptx"
OUTPUT = r"d:\open-project\ali_ai_match\ai_sport\AI_Sport_决赛答辩.pptx"

# ============ 视觉规范（取自官方模板 theme） ============
BLUE = RGBColor(0x20, 0x59, 0xFB)        # 模板主蓝
BLUE_DARK = RGBColor(0x0B, 0x30, 0xFF)
ORANGE = RGBColor(0xEE, 0x82, 0x2F)      # 模板 accent2，强调数字
INK = RGBColor(0x1F, 0x29, 0x37)         # 标题深墨
BODY = RGBColor(0x3F, 0x4A, 0x5A)        # 正文
GREY = RGBColor(0x6B, 0x72, 0x80)        # 次要说明
CARD_BG = RGBColor(0xF3, 0xF6, 0xFD)     # 卡片/表格条纹底
ROW_ALT = RGBColor(0xEA, 0xF0, 0xFE)
FONT = "微软雅黑"

M_LEFT = Cm(1.8)          # 页边距
M_RIGHT = Cm(1.8)
CONTENT_TOP = Cm(3.1)     # 正文区起点
SLIDE_W = Cm(33.867)
CONTENT_W = SLIDE_W - M_LEFT - M_RIGHT


def set_run(run, size=14, bold=False, color=BODY, name=FONT):
    run.font.size = Pt(size)
    run.font.bold = bold
    run.font.color.rgb = color
    run.font.name = name
    rPr = run._r.get_or_add_rPr()
    ea = rPr.find(qn("a:ea"))
    if ea is None:
        ea = etree.SubElement(rPr, qn("a:ea"))
    ea.set("typeface", name)


def add_rich_text(tf, text, size=14, bold=False, color=BODY, align=None):
    """支持 **xxx** 标记：该段加粗并变橙色（重点数字高亮）。"""
    parts = text.split("**")
    for i, seg in enumerate(parts):
        if not seg:
            continue
        run = tf.paragraphs[0].add_run() if len(tf.paragraphs) == 1 and \
            not tf.paragraphs[0].runs else tf.add_paragraph().add_run()
        run.text = seg
        hot = i % 2 == 1
        set_run(run, size=size, bold=bold or hot, color=ORANGE if hot else color)
    if align is not None:
        for p in tf.paragraphs:
            p.alignment = align


def one_rich_para(tf, text, size=14, bold=False, color=BODY, align=None,
                  space_after=6):
    """单段富文本（** 高亮），供 bullets 使用。"""
    para = tf.add_paragraph() if tf.paragraphs[0].runs else tf.paragraphs[0]
    para.space_after = Pt(space_after)
    para.line_spacing = 1.15
    parts = text.split("**")
    for i, seg in enumerate(parts):
        if not seg:
            continue
        run = para.add_run()
        run.text = seg
        hot = i % 2 == 1
        set_run(run, size=size, bold=bold or hot, color=ORANGE if hot else color)
    if align is not None:
        para.alignment = align
    return para


def no_shadow(shape):
    try:
        shape.shadow.inherit = False
    except Exception:
        pass


# ============ 页面骨架：色条 + 标题 + 章节角标 ============
def slide_frame(prs, kicker, title):
    layout = prs.slides[1].slide_layout
    slide = prs.slides.add_slide(layout)
    for ph in list(slide.placeholders):
        ph._element.getparent().remove(ph._element)
    # 品牌色条
    bar = slide.shapes.add_shape(MSO_SHAPE.ROUNDED_RECTANGLE,
                                 M_LEFT, Cm(1.15), Cm(0.22), Cm(1.35))
    bar.fill.solid()
    bar.fill.fore_color.rgb = BLUE
    bar.line.fill.background()
    no_shadow(bar)
    # 标题
    tb = slide.shapes.add_textbox(Cm(2.35), Cm(1.0), CONTENT_W - Cm(4), Cm(1.7))
    tf = tb.text_frame
    tf.word_wrap = True
    run = tf.paragraphs[0].add_run()
    run.text = title
    set_run(run, size=26, bold=True, color=INK)
    # 章节角标
    kb = slide.shapes.add_textbox(SLIDE_W - Cm(5.2), Cm(1.25), Cm(3.4), Cm(0.9))
    ktf = kb.text_frame
    krun = ktf.paragraphs[0].add_run()
    krun.text = kicker
    set_run(krun, size=12, bold=True, color=BLUE)
    ktf.paragraphs[0].alignment = PP_ALIGN.RIGHT
    return slide


# ============ 内容块渲染 ============
def render_bullets(slide, items, y, size=13.5):
    h = Cm(0.9 * sum(1 + len(it) // 46 for it in items) + 0.6)
    tb = slide.shapes.add_textbox(M_LEFT, y, CONTENT_W, h)
    tf = tb.text_frame
    tf.word_wrap = True
    for i, it in enumerate(items):
        para = tf.paragraphs[0] if i == 0 else tf.add_paragraph()
        para.space_after = Pt(6)
        para.line_spacing = 1.15
        parts = ("▪  " + it).split("**")
        for j, seg in enumerate(parts):
            if not seg:
                continue
            run = para.add_run()
            run.text = seg
            hot = j % 2 == 1
            set_run(run, size=size, bold=hot, color=ORANGE if hot else BODY)
    return y + h


def render_chips(slide, chips, y):
    """大数字指标 chip：圆角卡片 + 橙色大数字 + 灰色说明。"""
    n = len(chips)
    gap = Cm(0.5)
    w = (CONTENT_W - gap * (n - 1)) / n
    h = Cm(3.1)
    for i, (num, label) in enumerate(chips):
        left = M_LEFT + i * (w + gap)
        card = slide.shapes.add_shape(MSO_SHAPE.ROUNDED_RECTANGLE, left, y, w, h)
        card.adjustments[0] = 0.10
        card.fill.solid()
        card.fill.fore_color.rgb = CARD_BG
        card.line.fill.background()
        no_shadow(card)
        tf = card.text_frame
        tf.word_wrap = True
        tf.margin_top = Cm(0.25)
        p1 = tf.paragraphs[0]
        p1.alignment = PP_ALIGN.CENTER
        set_run(p1.add_run(), size=11)  # 空行占位微调
        r = tf.add_paragraph().add_run()
        r.text = num
        set_run(r, size=27, bold=True, color=ORANGE)
        tf.paragraphs[1].alignment = PP_ALIGN.CENTER
        p3 = tf.add_paragraph()
        p3.alignment = PP_ALIGN.CENTER
        set_run(p3.add_run(), size=12, color=GREY)
        p3.runs[0].text = label
    return y + h + Cm(0.55)


def render_table(slide, header, rows, y, col_ratios=None, row_h=Cm(0.85)):
    n_rows, n_cols = len(rows) + 1, len(header)
    h = row_h * n_rows
    gfx = slide.shapes.add_table(n_rows, n_cols, M_LEFT, y, CONTENT_W, h)
    tbl = gfx.table
    tbl.first_row = False
    tbl.horz_banding = False
    if col_ratios:
        total = sum(col_ratios)
        for i, r_ in enumerate(col_ratios):
            tbl.columns[i].width = int(CONTENT_W * r_ / total)
    def fill_cell(cell, text, bg, fg, bold, size=12.5, center=False):
        cell.fill.solid()
        cell.fill.fore_color.rgb = bg
        cell.vertical_anchor = MSO_ANCHOR.MIDDLE
        cell.margin_left = Cm(0.18)
        cell.margin_right = Cm(0.12)
        cell.margin_top = Cm(0.02)
        cell.margin_bottom = Cm(0.02)
        tf = cell.text_frame
        tf.word_wrap = True
        para = tf.paragraphs[0]
        if center:
            para.alignment = PP_ALIGN.CENTER
        parts = text.split("**")
        for j, seg in enumerate(parts):
            if not seg:
                continue
            run = para.add_run()
            run.text = seg
            hot = j % 2 == 1
            set_run(run, size=size, bold=bold or hot,
                    color=ORANGE if (hot and bg != BLUE) else fg)
    for c, htext in enumerate(header):
        fill_cell(tbl.cell(0, c), htext, BLUE, RGBColor(0xFF, 0xFF, 0xFF), True)
    for ri, row in enumerate(rows):
        bg = RGBColor(0xFF, 0xFF, 0xFF) if ri % 2 == 0 else ROW_ALT
        for c, val in enumerate(row):
            fill_cell(tbl.cell(ri + 1, c), val, bg, BODY, False)
    return y + h + Cm(0.5)


def render_card(slide, title, body, x, y, w, h):
    card = slide.shapes.add_shape(MSO_SHAPE.ROUNDED_RECTANGLE, x, y, w, h)
    card.adjustments[0] = 0.08
    card.fill.solid()
    card.fill.fore_color.rgb = CARD_BG
    card.line.fill.background()
    no_shadow(card)
    tf = card.text_frame
    tf.word_wrap = True
    tf.margin_left = Cm(0.45)
    tf.margin_right = Cm(0.4)
    tf.margin_top = Cm(0.35)
    p = tf.paragraphs[0]
    set_run(p.add_run(), size=14.5, bold=True, color=BLUE)
    p.runs[0].text = title
    p.space_after = Pt(6)
    one_rich_para(tf, body, size=12.5, color=BODY, space_after=0)
    return card


def render_quote(slide, lines, y, size=20):
    tb = slide.shapes.add_textbox(Cm(3.2), y, SLIDE_W - Cm(6.4), Cm(2.0 * len(lines)))
    tf = tb.text_frame
    tf.word_wrap = True
    for i, line in enumerate(lines):
        para = tf.paragraphs[0] if i == 0 else tf.add_paragraph()
        para.alignment = PP_ALIGN.CENTER
        para.line_spacing = 1.35
        para.space_after = Pt(10)
        run = para.add_run()
        run.text = line
        set_run(run, size=size, bold=(i == 0), color=INK)
    return y + Cm(2.0 * len(lines))


# ============ 模板 8 页文案（按模板文本框顺序匹配） ============
PAGES = {
    2: [
        "01",
        "痛点&创意",
        "运动工具「能识别，不好用」：只有类别/次数，没有过程分析，结果不可解释；\n"
        "日常锻炼缺低门槛反馈：没有教练和设备，动作标不标准、做了多少次没人知道；\n"
        "运动结果「记录容易，分享难看」：只有数字和截图，缺少可传播的内容；\n"
        "云端依赖：网络不稳就卡，相机识别/现场演示体验被破坏；\n"
        "隐私焦虑：运动视频和过程数据全量上传服务器，卧室/健身房的每一帧都成了企业数据资产——不想被收集。\n"
        "一句话痛点：工具停留在「识别」，没走到「理解与表达」，还要拿走你的隐私",
    ],
    3: [
        "02",
        "技术架构",
        "三模型职责分离（架构核心，全自标注/自微调/自部署）：\n"
        "① 看见身体：YOLO26n-pose（自标注数据微调，MNN fp16 ~6MB）—— 关键点实时检测、诊断图\n"
        "② 看懂过程：ConvTinyTransformer（自训练序列计数模型）+ 规则状态机—— 计数/关键帧/曲线\n"
        "③ 说清楚：Qwen3-VL-2B-Instruct-MNN —— 图文理解、总结、文案（不直接计数）\n"
        "④ 实时交互：状态机毫秒级纠正/安全拦截 + 语音教练全免手（多运动语音切换）\n"
        "模型资源与 App 解耦：升级 = 下发新模型包，微调管线已就绪可持续变强",
    ],
    4: [
        "03",
        "端侧证明",
        "真机数据（天玑9500，严格单变量 A/B，REDMI/vivo 双设备）：\n"
        "· Prefill：95.80 → 143.57 tok/s（REDMI +49.9%，三次复测稳定 +47~54%）；\n"
        "  vivo 82.39 → 102.94（+25.0%），跨设备可复现\n"
        "· Decode 持平（-2%，噪声内）—— 权重访存墙，符合理论预期\n"
        "· 峰值内存 1985 → 1899 MB（-4.4%，开启 SME2 反而更省）\n"
        "· KV-Cache Int8（attention 8→9）：decode +4~12%，零开发成本\n"
        "体验翻译：首字延迟 ~10s → 3s；权重 int4，模型仅 1.15GiB\n"
        "方法学：编译期单变量 + warmup/交替/冷却 + 现场 logcat 可验证",
    ],
    5: [
        "04",
        "用户价值在哪？",
        "① 识别→传播闭环：不只有识别，直接产出可分享的宣传卡片\n"
        "② 三模型自研闭环：YOLO 自微调 + ConvTiny 计数 + VL 多图微调，比「拼装通用模型」更准更稳\n"
        "③ 纯端侧落地：本地推理、无网络依赖、数据不出手机（隐私即信任）\n"
        "④ 内容视角：从「识别准不准」到「用户愿不愿意分享」\n"
        "⑤ 可复现优化方法学：单变量 A/B + 算子级 Profiling + 决策公式，\n"
        "  每一步「做与不做」都有数据支撑\n"
        "⑥ 全免手实时交互：语音教练唤醒问答 + 运动中语音切换运动项目\n"
        "对用户的价值公式：随时 × 私密 × 免费起步 × 无网可用",
    ],
    6: [
        "05",
        "未来路线图",
        "短期（产品）：计数稳定性调优、分享体验补齐、订阅支付链路\n"
        "中期（技术）：关键帧/时序数据集建设、深度学习计数模型、动作类型扩展\n"
        "长期（商业）：硬件生态落地、企业/校园版（体育作业 AI 批改）、开源社区共建\n"
        "数据资产是护城河：用户运动视频 → 关键帧标注 → 更强计数/质量模型 →\n"
        "更高订阅价值（正循环）",
    ],
    # slide7 文本框顺序：大标题 → 卡片1正文 → 卡片1标题 → 卡片2正文 → 卡片2标题
    7: [
        "商业模式：免费 → 订阅 → 硬件",
        "免费 App（现有功能全免费）→ 零边际成本获客；\n"
        "端侧推理算力成本≈0，数据不出手机（隐私卖点）",
        "01、免费层：现有功能全免费（获客）",
        "升级模型 = 下发新模型包（模型与 App 解耦），天然适配订阅制；\n"
        "SME2 优化让 2B VLM 流畅跑在手机 → 订阅用户无需云端成本",
        "02、订阅层：升级模型年费（主变现）",
    ],
    # slide8 文本框顺序：正文1 → 01标题 → 正文2 → 02标题
    8: [
        "模式：硬件采集数据，App 端侧 AI 分析；\n"
        "硬件不内置 AI（便宜、迭代快），AI 全跑在手机端侧 —— 成本低、毛利高",
        "01、硬件生态：AI 硬件 + App 大脑",
        "AI 跳绳 / 智能哑铃 / 体态镜 / 心率带；\n"
        "收入 = 硬件销售利润 + 买硬件送 1 年订阅，硬件用户自然转化订阅",
        "02、延展：企业/校园版（体育作业 AI 批改 SaaS）+ 开源社区引流开发者生态",
    ],
}


def add_cover_text(prs):
    """模板 slide1 为纯背景封面：新增主/副标题独立文本框。"""
    slide = prs.slides[0]
    w, h = prs.slide_width, prs.slide_height
    tb = slide.shapes.add_textbox(int(w * 0.10), int(h * 0.36), int(w * 0.80), int(h * 0.12))
    run = tb.text_frame.paragraphs[0].add_run()
    run.text = "AI Sport —— 看懂运动，生成内容"
    set_run(run, size=40, bold=True, color=INK)
    bb = slide.shapes.add_textbox(int(w * 0.10), int(h * 0.50), int(w * 0.80), int(h * 0.10))
    run2 = bb.text_frame.paragraphs[0].add_run()
    run2.text = "基于 Qwen3-VL + MNN/SME2 的端侧运动智能产品 · 端侧推理 · 数据不出手机"
    set_run(run2, size=20, color=GREY)


# ============ 新增 8 页（按 doc/PPT答辩内容.md） ============
def build_new_slides(prs):
    # P3 产品闭环
    s = slide_frame(prs, "产品", "产品闭环：实时训练 × 内容生成")
    y = render_bullets(s, [
        "**链路一 · 实时训练**（现场演示主打）：相机 30fps → YOLO 姿态 → 状态机实时计数 / 语音纠正 / 腰部安全拦截 → 语音全免手交互（唤醒问答 + 多运动切换）→ 3 秒战报",
        "**链路二 · 拍照/视频**：YOLO 姿态检测 → 关键帧+曲线分析 → Qwen3-VL 图文总结 → 宣传卡片 → 保存/分享",
    ], CONTENT_TOP)
    half = (CONTENT_W - Cm(0.6)) / 2
    render_card(s, "端侧完成", "姿态关键点 · 代表帧 · 监测曲线 · 动作计数 —— 全部可解释、可调试",
                M_LEFT, y, half, Cm(3.2))
    render_card(s, "AI 生成", "运动总结 · 亮点 · 建议 · 宣传标语 —— Qwen3-VL 只负责表达，不负责计数",
                M_LEFT + half + Cm(0.6), y, half, Cm(3.2))

    # P4 语音交互场景
    s = slide_frame(prs, "产品", "语音交互：健身房/家里的免手教练")
    y = render_bullets(s, [
        "**场景痛点**：健身房手上全是汗/粉，家里做俯卧撑手撐着地——碰不了手机",
        "**语音唤醒**：“教练 / 小Q” 唤醒，无唤醒词自动忽略防误触",
        "**免提控制**：语音切换运动项目（“换深蹲”/“做俯卧撐”）、语音结束训练、数据直达（“多少个/多久/卡路里”→本地毫秒级回答）",
        "**免提动作指导**：问“我动作标准吗” → 最近动作连拍送 Qwen3-VL → TTS 语音纠正；实时纠正 4 帧确认 + 8 秒冷却防轰炸；腰部过度弯曲毫秒级安全拦截",
    ], CONTENT_TOP, size=13.5)
    half = (CONTENT_W - Cm(0.6)) / 2
    render_card(s, "技术底座", "Sherpa Paraformer 离线 ASR（MNN）+ 能量 VAD（800ms 尾静音/450ms 最短）+ Qwen3-VL 多帧分析 + TTS 中文播报 —— 全程离线，数据不出手机",
                M_LEFT, y, half, Cm(3.2))
    render_card(s, "防自激", "播报期间暂停拾音，播完自动恢复 —— 防止 TTS 输出被 ASR 误识别为用户指令",
                M_LEFT + half + Cm(0.6), y, half, Cm(3.2))

    # P6 优化总览
    s = slide_frame(prs, "端侧性能", "优化主线：从「能跑」到「快、省、稳」")
    y = render_chips(s, [
        ("+49.9%", "Prefill · REDMI 天玑9500"),
        ("+25.0%", "Prefill · vivo（跨设备复现）"),
        ("-4.4%", "峰值内存 1985→1899 MB"),
        ("+4~12%", "Decode · KV-Cache Int8"),
    ], CONTENT_TOP)
    render_bullets(s, [
        "**指令集加速**：SME2 ON/OFF 严格单变量 A/B，三次复测稳定 +47%~+54%",
        "**KV-Cache Int8**（attention 8→9）：零开发成本运行时开关，prefill 最高 +40%",
        "**模型体积**：权重 int4（aMaxOrBits=4），模型仅 1.15GiB，中端机可装",
        "**方法学**：编译期单变量 · warmup/交替/冷却 · 跨设备复现 · logcat 现场可验证",
    ], y)

    # P6 算子级 Profiling
    s = slide_frame(prs, "端侧性能", "算子级 Profiling：加速打在正确的算子上")
    y = render_table(s,
        ["场景", "GEMM 时间占比", "GEMM Flops 占比", "Attention", "关键结论"],
        [
            ["Prefill（p=1024）", "**83.7%**", "**92.5%**", "11.2%", "92% 计算在大矩阵 GEMM —— SME2 主战场"],
            ["Decode（真实 KV）", "**89.3%**", "**99.7%**", "5.3%", "GEMV 权重流式带宽墙，单算子仅 ~240μs"],
        ], CONTENT_TOP, col_ratios=[16, 13, 14, 11, 46])
    render_bullets(s, [
        "为什么 SME2 能提速 50%：加速命中占 **92% 计算量**的算子，不是碰运气",
        "为什么 Decode 不提速：每 token 流式读取全部 1.15GiB 权重，计算指令要等内存",
        "推论：decode 的对症手段是**降访存**（KV int8），而非继续堆计算指令",
    ], y, size=13)

    # P8 四铁律
    s = slide_frame(prs, "工程深度", "Kernel 级决策方法论：四条铁律")
    bar = s.shapes.add_shape(MSO_SHAPE.ROUNDED_RECTANGLE,
                             M_LEFT, CONTENT_TOP, CONTENT_W, Cm(1.7))
    bar.adjustments[0] = 0.14
    bar.fill.solid()
    bar.fill.fore_color.rgb = CARD_BG
    bar.line.fill.background()
    no_shadow(bar)
    tf = bar.text_frame
    tf.word_wrap = True
    tf.margin_top = Cm(0.3)
    p = tf.paragraphs[0]
    p.alignment = PP_ALIGN.CENTER
    r = p.add_run()
    r.text = "决策公式：宽向量收益 = 连续访存 × (归约粒度 ÷ 向量宽) × 时间占比"
    set_run(r, size=16, bold=True, color=BLUE_DARK)
    y = CONTENT_TOP + Cm(2.2)
    y = render_bullets(s, [
        "**1. 访存连续性** —— 优先按行连续布局的算子（Softmax stride 散布 ✗）",
        "**2. 归约粒度** —— 归约长度须显著大于向量宽 SVL=512（被锁死在 8 宽 ✗）",
        "**3. 时间占比** —— 只优化 profiling 占比 ≥2% 的热点（Q 量化 ≈0.003% ✗）",
        "**4. 算术强度** —— compute-bound（GEMM）优先于 memory-bound",
    ], y)
    render_bullets(s, [
        "应用案例：基于公式**否决**了 Softmax 流式 SVE、Q 动态量化两个候选 ——「不做」同样有数据依据",
    ], y, size=13)

    # P9 KV-Cache Int8
    s = slide_frame(prs, "端侧性能", "KV-Cache Int8：零成本收尾（已落地 App）")
    y = render_table(s,
        ["设备", "Decode 提升", "Prefill", "备注"],
        [
            ["REDMI 天玑9500", "**+4~5%**（σ≤0.18）", "+15~40%", "Attention 占比 5.3%，理论上限 ≈5% 实测打满"],
            ["vivo V2509A", "**+12%**", "持平", "慢设备 KV 访存占比更高，收益放大"],
        ], CONTENT_TOP, col_ratios=[18, 20, 14, 48])
    render_bullets(s, [
        "理论推导 → 实测验证闭环：KV 访存减半的上限被 Attention 占比锁死，REDMI 实测打满",
        "权重已是 int4，decode 剩余瓶颈是权重带宽 —— 优化空间已**系统收口**",
        "落地：mnn_jni.cpp attention_mode 8 → 9；Int8 Q,K 有损量化，真机验证问答质量无退化",
    ], y, size=13)

    # P10 模型训练与数据闭环
    s = slide_frame(prs, "技术升级", "模型训练与数据闭环：自标注 + 自微调")
    y = render_bullets(s, [
        "**小脑 · YOLO26n-pose 自标注微调**（已落地 App）：labelme 标注 → ultralytics YOLO API 微调；epochs=100/batch=16/imgsz=640/SGD lr0=0.01；freeze backbone 前 10 层；产物 yolo26n-pose-finetuned.mnn（fp16 ~6MB），已替换通用 COCO 模型",
        "**小脑时序 · ConvTinyTransformer 计数模型**（已落地 App）：55 维特征 → 2 层 Transformer d_model=96；video-level 划分防泄漏 + stage 类别加权解决背景帧多；损失 0.4·action+0.6·stage CE；产物 rep_counter.mnn 滑窗投票",
        "**大脑 · Qwen3-VL 多图标注+微调管线**（已就绪）：prepare_data.py 抽 6~8 帧+contact sheet → label_with_llm.py 多模态 LLM 自动标注（base64 送图/重试 3 次/断点续跑）→ export_train.py 导出 ms-swift SFT 格式（85/15 划分+严格校验）",
        "**训练-推理对齐**：训练 prompt 与 App 推理 prompt 完全同模板；report 任务优先用多帧序列（比 contact sheet 更有时序价值）",
        "**护城河**：三个模型全自标注/自微调/自部署，数据闭环可持续变强",
    ], CONTENT_TOP, size=13)

    # P12 免费层
    s = slide_frame(prs, "商业模式", "免费层：现有功能全免费（获客）")
    render_bullets(s, [
        "**免费提供**（当前 App 全部功能）：俯卧撑/深蹲/拳击姿态检测、动作计数、监测曲线、代表帧、诊断图、基础宣传海报、打卡分享",
        "**为什么免费层成立**（结构性成本优势）：云端 AI 教练产品 → 每用户每月 GPU 租用成本；AI Sport 端侧 → 算力成本 ≈ 0，无网络依赖、数据不出手机",
        "**免费的价值**：零边际成本获客 + 隐私安全信任卖点 → 免费用户规模是订阅转化的漏斗顶部",
    ], CONTENT_TOP, size=14)

    # P13 订阅层
    s = slide_frame(prs, "商业模式", "订阅层：AI 教练升级包（主变现）")
    y = render_table(s,
        ["功能", "免费版", "订阅版（年费）"],
        [
            ["姿态检测/计数/海报", "✅", "✅（更精细）"],
            ["Qwen3-VL 教练问答", "有限次数", "**不限次 + 更长回复**"],
            ["个性化训练周报", "—", "✅（历史数据 + 趋势分析）"],
            ["动作质量评分/错误提示", "基础", "**深度分析**（膝内扣/塌腰等）"],
            ["动作类型覆盖", "俯卧撑/深蹲/拳击", "开合跳/弓步蹲/平板支撑等"],
            ["历史记录云同步", "—", "✅"],
        ], CONTENT_TOP, col_ratios=[26, 24, 50], row_h=Cm(0.78))
    render_bullets(s, [
        "模型资源与 App 解耦 → 升级 = 下发新模型包，无需发版；Qwen 模型持续演进 → 每年新价值",
        "定价建议：对标健身类 App 年费（¥100~300），建议 **¥128/年**（首发 ¥98 促销）",
    ], y, size=12.5)

    # P16 结尾
    s = slide_frame(prs, "结尾", "一句话总结")
    y = render_quote(s, [
        "「我们用 YOLO-Pose 看懂动作、用 Qwen3-VL 表达结果、",
        "用 MNN+SME2 把整套能力压进手机，每一步优化都有真机数据支撑——",
        "并把它设计成从免费到订阅再到硬件的可持续商业模式。」",
    ], Cm(4.6), size=21)
    info = s.shapes.add_textbox(Cm(3.2), y + Cm(0.6), SLIDE_W - Cm(6.4), Cm(3.4))
    itf = info.text_frame
    itf.word_wrap = True
    for line in ["感谢聆听",
                 "GitHub: github.com/laoyin/ai_sport · 官网: laoyin.github.io/ai_sport",
                 "现场可演示：实时训练全流程（语音教练/多运动切换）+ adb logcat 实时性能数据"]:
        one_rich_para(itf, line, size=14 if line != "感谢聆听" else 18,
                      bold=(line == "感谢聆听"), color=GREY,
                      align=PP_ALIGN.CENTER, space_after=8)


# ============ 模板页文字替换 ============
def fill_shape_text(shape, text, max_pt=18):
    """替换文本框内容，保留首个 run 的字体样式。"""
    tf = shape.text_frame
    tmpl_font = None
    if tf.paragraphs and tf.paragraphs[0].runs:
        r = tf.paragraphs[0].runs[0]
        tmpl_font = {"name": r.font.name, "size": r.font.size,
                     "bold": r.font.bold, "color": None}
        try:
            if r.font.color and r.font.color.type is not None:
                tmpl_font["color"] = r.font.color.rgb
        except Exception:
            pass

    tf.clear()
    lines = text.split("\n")
    for i, line in enumerate(lines):
        para = tf.paragraphs[0] if i == 0 else tf.add_paragraph()
        run = para.add_run()
        run.text = line
        if tmpl_font:
            if tmpl_font["name"]:
                run.font.name = tmpl_font["name"]
            if tmpl_font["size"]:
                run.font.size = tmpl_font["size"]
            if tmpl_font["bold"] is not None:
                run.font.bold = tmpl_font["bold"]
            if tmpl_font["color"]:
                run.font.color.rgb = tmpl_font["color"]
    if tmpl_font and tmpl_font["size"]:
        base = tmpl_font["size"].pt
        if len(lines) > 5 and base > 14:
            for para in tf.paragraphs:
                for run in para.runs:
                    run.font.size = Pt(min(base, max_pt))


def iter_shapes(shapes):
    """递归展开组合图形，按文档顺序产出所有叶子 shape。"""
    for sh in shapes:
        if sh.shape_type == 6:  # MSO_SHAPE_TYPE.GROUP
            yield from iter_shapes(sh.shapes)
        else:
            yield sh


def main():
    prs = Presentation(TEMPLATE)
    add_cover_text(prs)
    for idx, slide in enumerate(prs.slides, start=1):
        fields = PAGES.get(idx)
        if not fields:
            continue
        text_shapes = [s for s in iter_shapes(slide.shapes)
                       if getattr(s, "has_text_frame", False)
                       and s.text_frame.text.strip()]
        for shape, new_text in zip(text_shapes, fields):
            fill_shape_text(shape, new_text)
        print(f"slide{idx}: 替换 {min(len(text_shapes), len(fields))}"
              f"/{len(text_shapes)} 个文本框")

    build_new_slides(prs)
    print("新增 10 页（设计渲染：色条标题/chip/表格/卡片）")

    # 重排为 18 页目标顺序
    # 当前: 0-7 模板(s1..s8), 8-17 新增(P3,P4,P6,P7,P9,P10,P11,P14,P15,P18)
    order = [0, 1, 8, 9, 2, 10, 11, 3, 12, 13, 14, 4, 6, 15, 16, 7, 5, 17]
    sldIdLst = prs.slides._sldIdLst
    els = list(sldIdLst)
    for el in els:
        sldIdLst.remove(el)
    for i in order:
        sldIdLst.append(els[i])
    print("页面已按 18 页方案重排")

    prs.save(OUTPUT)
    print(f"已生成: {OUTPUT}")


if __name__ == "__main__":
    main()
