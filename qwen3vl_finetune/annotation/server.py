# -*- coding: utf-8 -*-
"""
annotation/server.py — Qwen3-VL 多图标注系统后端（零依赖，Python 标准库）。

启动:  python server.py            # 默认端口 8765
       python server.py --port 9000

功能:
  GET  /                        标注页面
  GET  /img/<相对路径>          图片文件服务（根目录 = qwen3vl_finetune/）
  GET  /api/images              递归扫描 raw/ 下所有图片
  GET  /api/templates           返回与 App 逐字一致的 prompt 模板
  GET  /api/drafts              读取草稿（首次启动自动从 seed_samples.json 初始化）
  POST /api/drafts              全量保存草稿数组
  POST /api/export              导出 jsonl（拷贝图片到 data/images/，路径重写，补 <image> 占位符）
"""
import argparse
import json
import os
import re
import shutil
import uuid
from http.server import HTTPServer, BaseHTTPRequestHandler
from urllib.parse import urlparse, unquote

HERE = os.path.dirname(os.path.abspath(__file__))
ROOT = os.path.dirname(HERE)                 # qwen3vl_finetune/
WEB_DIR = os.path.join(HERE, "web")
DRAFTS_PATH = os.path.join(HERE, "drafts.json")
SEED_PATH = os.path.join(HERE, "seed_samples.json")
DATA_DIR = os.path.join(ROOT, "data")
IMAGE_EXTS = {".jpg", ".jpeg", ".png", ".webp"}

# ============ 与 App SportAnalyzer.kt / build_samples.py 逐字一致的模板 ============
SYSTEM_TEXT = ("You are a professional on-device AI sports coach for AI Sport. "
               "Answer grounded only in the image and measured context.")

SPORT_PROMPT = """You are an AI sports coach.
Analyze the movement in the image together with the measured context below. Return JSON only:
{"sport_type":"squat|jumping_jack|push_up|lunge|plank|running|yoga|unknown","pose_quality":"excellent|good|fair|needs_attention|unknown","highlight":"one short Chinese sentence","risk_tip":"one short Chinese sentence","confidence":0.0}
Rules: return JSON only; ground every claim in visible evidence or measured context; never invent medical diagnosis; keep Chinese text short."""


def load_drafts():
    if not os.path.exists(DRAFTS_PATH):
        if os.path.exists(SEED_PATH):
            shutil.copyfile(SEED_PATH, DRAFTS_PATH)
        else:
            return []
    with open(DRAFTS_PATH, encoding="utf-8") as f:
        return json.load(f)


def scan_images():
    out = []
    raw_root = os.path.join(ROOT, "raw")
    for base, _dirs, files in os.walk(raw_root):
        for name in sorted(files):
            if os.path.splitext(name)[1].lower() in IMAGE_EXTS:
                full = os.path.join(base, name)
                out.append(os.path.relpath(full, ROOT).replace("\\", "/"))
    return sorted(out)


def ensure_image_tags(user_text, n_images):
    """user 文本中 <image> 占位符数量不足时，前置补齐（与 Qwen3-VL 多图格式对齐）。"""
    have = user_text.count("<image>")
    if have < n_images:
        user_text = "<image>" * (n_images - have) + user_text
    return user_text


def do_export(target):
    drafts = load_drafts()
    if not drafts:
        return {"ok": False, "error": "草稿为空，无内容可导出"}
    if target not in ("train", "val", "eval"):
        return {"ok": False, "error": f"非法 target: {target}"}
    images_dir = os.path.join(DATA_DIR, "images")
    os.makedirs(images_dir, exist_ok=True)
    lines, missing = [], 0
    used_names = set()
    for s in drafts:
        rels = []
        for p in s.get("images", []):
            src = os.path.join(ROOT, p.replace("/", os.sep))
            base = os.path.basename(p)
            name, ext = os.path.splitext(base)
            dst_name = base
            k = 1
            while dst_name in used_names:
                dst_name = f"{name}_{k}{ext}"
                k += 1
            used_names.add(dst_name)
            if os.path.exists(src):
                shutil.copy2(src, os.path.join(images_dir, dst_name))
            else:
                missing += 1  # 样例占位图允许缺失，仅告警
            rels.append("images/" + dst_name)
        user_text = ensure_image_tags(s.get("user", ""), len(rels))
        lines.append({
            "messages": [
                {"role": "system", "content": SYSTEM_TEXT},
                {"role": "user", "content": user_text},
                {"role": "assistant", "content": s.get("assistant", "")},
            ],
            "images": rels,
            "task": s.get("task", ""),
            "reviewed": bool(s.get("reviewed", False)),
        })
    out_path = os.path.join(DATA_DIR, f"{target}.jsonl")
    with open(out_path, "w", encoding="utf-8") as f:
        for item in lines:
            f.write(json.dumps(item, ensure_ascii=False) + "\n")
    return {"ok": True, "count": len(lines), "missing_images": missing,
            "path": os.path.relpath(out_path, ROOT).replace("\\", "/")}


class Handler(BaseHTTPRequestHandler):
    def log_message(self, fmt, *args):  # 静默默认日志
        pass

    def _json(self, obj, code=200):
        body = json.dumps(obj, ensure_ascii=False).encode("utf-8")
        self.send_response(code)
        self.send_header("Content-Type", "application/json; charset=utf-8")
        self.send_header("Content-Length", str(len(body)))
        self.end_headers()
        self.wfile.write(body)

    def _file(self, path, ctype):
        with open(path, "rb") as f:
            body = f.read()
        self.send_response(200)
        self.send_header("Content-Type", ctype)
        self.send_header("Content-Length", str(len(body)))
        self.end_headers()
        self.wfile.write(body)

    def do_GET(self):
        parsed = urlparse(self.path)
        path = unquote(parsed.path)
        if path in ("/", "/index.html"):
            self._file(os.path.join(WEB_DIR, "index.html"), "text/html; charset=utf-8")
        elif path.startswith("/img/"):
            rel = path[len("/img/"):]
            full = os.path.normpath(os.path.join(ROOT, rel))
            if full.startswith(ROOT) and os.path.isfile(full):
                ext = os.path.splitext(full)[1].lower()
                ctype = {"jpg": "image/jpeg", "jpeg": "image/jpeg", "png": "image/png",
                         "webp": "image/webp"}.get(ext.lstrip("."), "application/octet-stream")
                self._file(full, ctype)
            else:
                self.send_error(404)
        elif path == "/api/images":
            self._json({"images": scan_images()})
        elif path == "/api/templates":
            self._json({"system": SYSTEM_TEXT, "sport_prompt": SPORT_PROMPT})
        elif path == "/api/drafts":
            self._json({"drafts": load_drafts()})
        else:
            self.send_error(404)

    def do_POST(self):
        parsed = urlparse(self.path)
        length = int(self.headers.get("Content-Length", 0))
        raw = self.rfile.read(length) if length else b"{}"
        try:
            payload = json.loads(raw.decode("utf-8"))
        except Exception as e:
            return self._json({"ok": False, "error": f"JSON 解析失败: {e}"}, 400)

        if parsed.path == "/api/drafts":
            drafts = payload.get("drafts")
            if not isinstance(drafts, list):
                return self._json({"ok": False, "error": "drafts 必须是数组"}, 400)
            for s in drafts:
                s.setdefault("id", uuid.uuid4().hex[:12])
            with open(DRAFTS_PATH, "w", encoding="utf-8") as f:
                json.dump(drafts, f, ensure_ascii=False, indent=1)
            self._json({"ok": True, "count": len(drafts)})
        elif parsed.path == "/api/export":
            self._json(do_export(payload.get("target", "train")))
        else:
            self.send_error(404)


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--port", type=int, default=8765)
    args = ap.parse_args()
    server = HTTPServer(("127.0.0.1", args.port), Handler)
    print(f"标注系统已启动: http://127.0.0.1:{args.port}")
    print(f"数据根目录: {ROOT}")
    try:
        server.serve_forever()
    except KeyboardInterrupt:
        print("\n已停止")


if __name__ == "__main__":
    main()
