# -*- coding: utf-8 -*-
"""验证生成结果：逐页列出标题。"""
import sys
sys.stdout.reconfigure(encoding="utf-8")
from pptx import Presentation

p = Presentation(r"d:\open-project\ali_ai_match\ai_sport\AI_Sport_决赛答辩.pptx")
print("total:", len(p.slides))
for i, s in enumerate(p.slides, 1):
    texts = []
    for sh in s.shapes:
        if getattr(sh, "has_text_frame", False) and sh.text_frame.text.strip():
            texts.append(sh.text_frame.text.strip().replace("\n", " ")[:34])
            break
    print(f"{i:2d}. {texts[0] if texts else '(模板封面/背景页)'}")
