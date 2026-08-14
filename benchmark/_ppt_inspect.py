# -*- coding: utf-8 -*-
"""临时脚本：提取模板主题色、幻灯片尺寸、关键 slide 的配色，用于新增页视觉设计。"""
import sys
import zipfile
import re

sys.stdout.reconfigure(encoding="utf-8")

z = zipfile.ZipFile("HappyQwensday-ppt模版.pptx")

t = z.read("ppt/theme/theme1.xml").decode("utf-8")
m = re.findall(r"<a:(dk1|lt1|dk2|lt2|accent\d)>.*?val=\"([0-9A-Fa-f]{6})\"", t)
print("theme colors:", m)

prs_xml = z.read("ppt/presentation.xml").decode("utf-8")
sz = re.search(r"sldSz cx=\"(\d+)\" cy=\"(\d+)\"", prs_xml)
print("slide size EMU:", sz.groups(), "ratio:", int(sz.group(1)) / int(sz.group(2)))

for name in ["ppt/slides/slide1.xml", "ppt/slides/slide2.xml"]:
    s = z.read(name).decode("utf-8")
    cols = re.findall(r"srgbClr val=\"([0-9A-Fa-f]{6})\"", s)
    from collections import Counter
    print(name, "top colors:", Counter(cols).most_common(8))

# slide2 版式背景
s2 = z.read("ppt/slides/slide2.xml").decode("utf-8")
print("slide2 has bg fill:", "<p:bg>" in s2)
print("slide2 group shapes:", s2.count("<p:grpSp>"))
