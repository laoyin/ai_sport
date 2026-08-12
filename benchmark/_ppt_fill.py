# -*- coding: utf-8 -*-
"""基于官方模板 HappyQwensday-ppt模版.pptx 填充答辩内容。
保留模板版式/配色，仅替换文本框文字；slide7/8 示例页文字置为处理说明。
输出：AI_Sport_决赛答辩.pptx
"""
import sys

sys.stdout.reconfigure(encoding="utf-8")
from pptx import Presentation
from pptx.util import Pt

TEMPLATE = r"d:\open-project\ali_ai_match\ai_sport\HappyQwensday-ppt模版.pptx"
OUTPUT = r"d:\open-project\ali_ai_match\ai_sport\AI_Sport_决赛答辩.pptx"

# ============ 各页文案（按模板文本框顺序匹配） ============

PAGES = {
    # slide2: [序号01, 章名, 正文]
    2: [
        "01",
        "痛点&创意",
        "3亿人在健身，但90%在「盲练」：动作没人纠正，错误积累成伤；\n"
        "请私教，一节课200~500元，普通人负担不起；\n"
        "现有AI健身产品全部把视频传上云——你在卧室、健身房的每一帧画面，\n"
        "都是别人的数据；且云端往返秒级延迟，根本来不及拦住一次受伤动作。\n"
        "我们的答案：端侧多模态范式革命——Qwen3-VL 完整跑在手机上，\n"
        "0 上传、0 网费、0 等待。手机即私教：你的画面，永远不出这部手机。",
    ],
    # slide3: [序号02, 章名, 正文]
    3: [
        "02",
        "技术架构",
        "架构哲学：大小脑协同 + Token 经济学——\n"
        "能实测的绝不让模型猜，每个 token 只花在刀刃上。\n"
        "① 感知（小脑，30fps）：自微调 YOLO26n-pose，17 关键点实时追踪\n"
        "② 决策（反射，毫秒级）：确定性规则引擎——计数/阶段/受伤风险拦截\n"
        "③ 认知（大脑，~3s）：Qwen3-VL-2B 多模态理解：战报生成 + 教练问答\n"
        "④ 交互：语音全免手，练的时候不用碰手机\n"
        "结果：输出 token 精简 55%，战报 3 秒即出；\n"
        "底座：MNN + ARM SME2 可伸缩矩阵指令 + KV-Cache Int8。",
    ],
    # slide4: [序号03, 章名, 正文]
    4: [
        "03",
        "端侧证明",
        "维度碾压：云端方案需联网/秒级延迟/画面出设备，我们全离线/毫秒纠正/0上传；\n"
        "现场可当场验证：飞行模式完整可用。\n"
        "真机数据（天玑9500，严格单变量A/B）：\n"
        "· Prefill 95.8→143.6 tok/s（+49.9%，三次复测稳定在 +47~54%）\n"
        "· 翻译成体验：战报从 ~10s → 3s，峰值内存 <2GB 还省了 4.4%\n"
        "· KV-Cache Int8 再提速 +5~12%；模型仅 1.15GiB，中端机可装\n"
        "· 深度：算子级 profiling + 两轮自研内核探索（含证伪闭环）——\n"
        "每个「做」与「不做」都有数据支撑",
    ],
    # slide5: [序号04, 章名, 正文]
    5: [
        "04",
        "用户价值在哪？",
        "把 300 元/节的私教课，装进每个人口袋：\n"
        "· 快：开拍即练，实时计数 + 语音纠正「再蹲深一点」\n"
        "· 准：实测数据驱动——次数/阶段/角度全部来自传感器级计算，不是模型猜\n"
        "· 安全：毫秒级受伤拦截——腰部过度弯曲即时警告，把损伤扼杀在发生前\n"
        "· 懂你：3 秒战报 + 语音问答「我哪里做得不好」，基于你的真实数据作答\n"
        "对用户的价值公式：随时 × 私密 × 免费起步 × 无网可用",
    ],
    # slide6: [序号05, 章名, 正文]
    6: [
        "05",
        "商业化与后续计划",
        "三级增长飞轮：\n"
        "① 免费获客：计数/实时纠正永久免费——零门槛冷启动\n"
        "② 年费 99 元：Pro AI 私教——深度战报/个性化计划/模型升级持续推送\n"
        "③ 硬件形态：健身房「移动健身教练」硬件——端侧方案天然适配，\n"
        "一台设备=一个教练，场地无需机房与带宽\n"
        "毛利优势：端侧推理零服务器成本，软件边际成本趋近于零。\n"
        "技术路线：Qwen3-VL LoRA 微调（标注系统已就绪）→ 更多运动项目 → 硬件预研",
    ],
    # slide7/8 为模板示例页：置为处理说明（用户可直接删除这两页）
    7: [
        "用户价值在哪？",
        "【模板示例页：正式版请删除本页，或改造为 App 截图墙】",
        "01、多模态交互",
        "【建议放：语音问答 + 3秒战报截图】",
        "02、痛点小工具",
        "【建议放：实时计数 + 腰部安全拦截截图】",
    ],
    8: [
        "在手机上开发一款创意 AI 应用，至少选用一款 Qwen 系列模型（云端 API 可协同）。",
        "01、模型推荐",
        "【模板示例页：正式版请删除本页】",
        "02、推荐工具",
        "【模板示例页：正式版请删除本页】",
    ],
}


def fill_shape_text(shape, text, max_pt=18):
    """替换文本框内容，保留首个 run 的字体样式。"""
    tf = shape.text_frame
    # 记录模板首段样式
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
    # 正文过长时整体缩小字号防溢出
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
    for idx, slide in enumerate(prs.slides, start=1):
        fields = PAGES.get(idx)
        if not fields:
            continue
        text_shapes = [s for s in iter_shapes(slide.shapes)
                       if getattr(s, "has_text_frame", False)
                       and s.text_frame.text.strip()]
        # 按模板文本框顺序依次替换（序号→章名→正文）
        for shape, new_text in zip(text_shapes, fields):
            fill_shape_text(shape, new_text)
        print(f"slide{idx}: 替换 {min(len(text_shapes), len(fields))}"
              f"/{len(text_shapes)} 个文本框")
    prs.save(OUTPUT)
    print(f"已生成: {OUTPUT}")


if __name__ == "__main__":
    main()
