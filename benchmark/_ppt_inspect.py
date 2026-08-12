# -*- coding: utf-8 -*-
"""解析 pptx 模板每页文本框结构与内容"""
import zipfile, re, sys

io_encoding = None
sys.stdout.reconfigure(encoding="utf-8")

z = zipfile.ZipFile(r"d:\open-project\ali_ai_match\ai_sport\HappyQwensday-ppt模版.pptx")
names = [n for n in z.namelist() if re.match(r"ppt/slides/slide\d+\.xml$", n)]
names.sort(key=lambda n: int(re.search(r"slide(\d+)", n).group(1)))

NS = {"a": "http://schemas.openxmlformats.org/drawingml/2006/main",
      "p": "http://schemas.openxmlformats.org/presentationml/2006/main"}
import xml.etree.ElementTree as ET

for name in names:
    print("=" * 70)
    print(name)
    root = ET.fromstring(z.read(name))
    for sp in root.iter("{%s}sp" % NS["p"]):
        txBody = sp.find("p:txBody", NS)
        if txBody is None:
            continue
        paras = []
        for p in txBody.findall("a:p", NS):
            txt = "".join(t.text or "" for t in p.iter("{%s}t" % NS["a"]))
            if txt.strip():
                paras.append(txt)
        if paras:
            # 文本框类型：占位符 or 普通
            ph = sp.find(".//p:ph", NS)
            kind = ph.get("type", "body") if ph is not None else "textbox"
            print(f"  [{kind}] " + " | ".join(paras))
    # 图片数量
    pics = list(root.iter("{%s}pic" % NS["p"]))
    if pics:
        print(f"  (含 {len(pics)} 张图片)")
