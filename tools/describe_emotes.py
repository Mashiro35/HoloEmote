# -*- coding: utf-8 -*-
"""
用本地看图模型（Ollama + Qwen3-VL）给每张表情生成中文描述和联想关键词。
完全在本机运行，不联网上传图片。

用法：
  先测试：  python describe_emotes.py --test 20     （只跑 20 张，看效果）
  正式跑：  python describe_emotes.py               （可以随时关掉，下次接着跑）
结果：
  EMOTE_DIR\\图片描述.jsonl   每张图一行的完整描述（断点续跑靠它）
  EMOTE_DIR\\看图释义.csv     给 生成索引 用的关键词表（每次运行结束自动更新）
需要：pip install pillow
"""
import base64
import csv
import io
import json
import os
import re
import sys
import time
import urllib.request

sys.stdout.reconfigure(line_buffering=True)

from PIL import Image, ImageSequence

from config import EMOTE_DIR, VISION_MODEL
MODEL = VISION_MODEL
OLLAMA = "http://localhost:11434/api/chat"
OUT_JSONL = os.path.join(EMOTE_DIR, "图片描述.jsonl")
OUT_CSV = os.path.join(EMOTE_DIR, "看图释义.csv")
INDEX_CSV = os.path.join(EMOTE_DIR, "表情索引.csv")
SKIP_DIRS = {"按角色"}
IMG_EXT = {".png", ".gif", ".jpg", ".jpeg", ".webp", ".avif", ".img"}
MAX_SIDE = 384          # 图缩小一点，跑得更快、更省显存

PROMPT = """这是一张聊天用的表情图（emote / 表情包）。
文件名：{name}
{hint}
请仔细看图（如果是多格拼图，就是一个动图按时间顺序抽出的几帧），用中文回答，只输出 JSON：
{{
  "角色": "画面里是谁；如果上面给了角色提示且画面相符就用它；认不出就写 未知",
  "画面": "一句话描述画面内容和动作",
  "情绪": "主要情绪，例如 开心/得意/哭/生气/困惑/害怕/无语/色色",
  "画面文字": "图里写的字，没有就留空",
  "场合": "适合在聊天中什么时候发，一句话",
  "关键词": ["8到12个词，包括动作、情绪、近义词、贴切的中文网络梗（比如 破防 绷不住 赢麻了 急了 典 蚌埠住了 摆烂 吃瓜）、常见英文说法"]
}}
回答要简短，不要重复，不要解释。"""


def load_hints():
    """从 表情索引.csv 读角色和已有关键词，作为提示给模型。"""
    hints = {}
    if os.path.exists(INDEX_CSV):
        with open(INDEX_CSV, encoding="utf-8-sig", newline="") as f:
            for row in list(csv.reader(f))[1:]:
                if len(row) >= 3:
                    hints[row[0].lower()] = (row[1], row[2])
    return hints


def load_image(path):
    """静态图直接用；动图均匀抽 3 帧，横向拼成一张。"""
    im = Image.open(path)
    frames = []
    n = getattr(im, "n_frames", 1)
    if n > 1:
        picks = sorted(set(int(i * (n - 1) / 2) for i in range(3)))
        for i, fr in enumerate(ImageSequence.Iterator(im)):
            if i in picks:
                frames.append(fr.convert("RGBA"))
    else:
        frames = [im.convert("RGBA")]
    w = sum(f.width for f in frames)
    h = max(f.height for f in frames)
    sheet = Image.new("RGBA", (w + 10 * (len(frames) - 1), h), (255, 255, 255, 255))
    x = 0
    for f in frames:
        sheet.paste(f, (x, 0), f)
        x += f.width + 10
    bg = Image.new("RGB", sheet.size, (255, 255, 255))
    bg.paste(sheet, mask=sheet.split()[3])
    bg.thumbnail((MAX_SIDE * len(frames), MAX_SIDE))
    buf = io.BytesIO()
    bg.save(buf, "PNG")
    return base64.b64encode(buf.getvalue()).decode(), len(frames)


def ask(image_b64, prompt):
    body = json.dumps({
        "model": MODEL,
        "messages": [{"role": "user", "content": prompt, "images": [image_b64]}],
        "format": "json",
        "stream": False,
        "think": False,
        "options": {"temperature": 0.2, "num_ctx": 4096, "num_predict": 400, "repeat_penalty": 1.1},
    }).encode()
    req = urllib.request.Request(OLLAMA, data=body, headers={"Content-Type": "application/json"})
    with urllib.request.urlopen(req, timeout=300) as r:
        text = json.load(r)["message"]["content"]
    text = re.sub(r"<think>.*?</think>", "", text, flags=re.S)  # 去掉思考过程
    m = re.search(r"\{.*\}", text, flags=re.S)
    if not m:
        raise ValueError("模型没有返回 JSON：" + text[:80])
    return json.loads(m.group(0))


def write_csv(done):
    with open(OUT_CSV, "w", encoding="utf-8-sig", newline="") as f:
        w = csv.writer(f)
        w.writerow(["原名", "角色（留空=自动识别）", "中文关键词（空格分隔）"])
        for name, d in done.items():
            words = d.get("关键词") or []
            if isinstance(words, str):
                words = words.split()
            mood = d.get("情绪", "")
            words = ([mood] if mood else []) + [str(x) for x in words]
            seen, out = set(), []
            for x in words:
                x = x.strip().replace(" ", "")
                if x and x not in seen:
                    seen.add(x)
                    out.append(x)
            w.writerow([name, "", " ".join(out)])


def main():
    test_n = None
    if "--test" in sys.argv:
        i = sys.argv.index("--test")
        test_n = int(sys.argv[i + 1]) if i + 1 < len(sys.argv) else 20

    try:
        urllib.request.urlopen("http://localhost:11434/api/tags", timeout=5)
    except Exception:
        print("连不上 Ollama。请先安装并打开 Ollama，再运行本脚本。")
        return

    done = {}
    if os.path.exists(OUT_JSONL):
        with open(OUT_JSONL, encoding="utf-8") as f:
            for line in f:
                try:
                    d = json.loads(line)
                    done[d["原名"]] = d
                except Exception:
                    pass

    files = []
    for root, dirs, names in os.walk(EMOTE_DIR):
        dirs[:] = [d for d in dirs if d not in SKIP_DIRS]
        for n in names:
            if os.path.splitext(n)[1].lower() in IMG_EXT:
                files.append(os.path.join(root, n))
    files.sort()
    todo = [p for p in files if os.path.splitext(os.path.basename(p))[0] not in done]
    if test_n:
        todo = todo[:test_n]
    print("共 {} 张，已完成 {}，这次要跑 {} 张。模型：{}".format(len(files), len(done), len(todo), MODEL))

    hints = load_hints()
    t0 = time.time()
    fails = 0
    with open(OUT_JSONL, "a", encoding="utf-8") as out:
        for k, path in enumerate(todo, 1):
            stem = os.path.splitext(os.path.basename(path))[0]
            char, tags = hints.get(stem.lower(), ("", ""))
            hint = ""
            if char and char != "未分类" and not char.startswith("待确认"):
                hint += "角色提示：{}（根据文件名判断，仅供参考）\n".format(char)
            if tags:
                hint += "根据文件名猜的关键词：{}（可能不准，以画面为准）\n".format(tags)
            try:
                b64, nframes = load_image(path)
            except Exception as e:
                print("  跳过 {}（图片读不了）：{}".format(stem, e))
                continue
            prompt = PROMPT.format(name=stem, hint=hint)
            d, err = None, None
            for attempt in range(3):  # 出错就等一会儿重试
                try:
                    d = ask(b64, prompt)
                    break
                except Exception as e:
                    err = e
                    time.sleep(5 * (attempt + 1))
            if d is None:
                fails += 1
                print("  跳过 {}：{}".format(stem, err))
                if fails >= 15:
                    print("\n连续 {} 张失败，Ollama 可能出问题了，先停下。".format(fails))
                    print("请重启 Ollama 后再双击运行，会从这里接着跑，失败的这些也会重新尝试。")
                    break
                continue
            fails = 0
            d["原名"] = stem
            out.write(json.dumps(d, ensure_ascii=False) + "\n")
            out.flush()
            done[stem] = d
            if test_n or k % 20 == 0 or k == len(todo):
                speed = (time.time() - t0) / k
                left = (len(todo) - k) * speed / 3600
                print("[{}/{}] {} → {}  （约 {:.1f} 秒/张，剩余约 {:.1f} 小时）".format(
                    k, len(todo), stem, d.get("画面", ""), speed, left))
    write_csv(done)
    print("完成。关键词表已写入：{}".format(OUT_CSV))
    print("接下来双击 生成索引.bat，看图得到的关键词会自动并入。")


if __name__ == "__main__":
    main()
