# -*- coding: utf-8 -*-
"""
把表情库打包成手机 App（表情联想）用的数据包。
用法：先运行过 生成索引.bat，然后运行本脚本（或双击 生成手机数据包.bat）。
结果：OUT_DIR\\emote_pack.zip（见 config.py），拷到手机上，在 App 里点「导入数据包」选它。
需要：pip install pypinyin
"""
import csv
import io
import os
import re
import sys
import subprocess
import tempfile
import zipfile

from PIL import Image, ImageSequence
from pypinyin import lazy_pinyin
from pypinyin.pinyin_dict import pinyin_dict

from config import EMOTE_DIR, OUT_DIR
HERE = os.path.dirname(os.path.abspath(__file__))
INDEX_CSV = os.path.join(EMOTE_DIR, "表情索引.csv")
SYN_FILE = os.path.join(HERE, "同义词.txt")
OUT_ZIP = os.path.join(OUT_DIR, "emote_pack.zip")

# 含这些关键词的表情不放进手机（不想被推荐的可以加在这里）
BLOCK_TAGS = set()   # 不屏蔽任何表情；想屏蔽可以写成 {"歧视用语", "色色"}

# 角色的常用叫法（App 里打这些词，会优先推荐这个角色）。下面是 hololive 的示例，换成你自己的。
NICKNAMES = {
    "一伊那尔栖 Ina": ["伊那", "一伊那", "章鱼"],
    "噶呜古拉 Gura": ["古拉", "鲨鲨", "鲨鱼"],
    "华生艾米莉亚 Amelia": ["阿梅", "艾米莉亚", "华生"],
    "森美声 Calliope": ["森", "卡莉", "死神"],
    "小鸟游琪亚拉 Kiara": ["琪亚拉", "店长"],
    "兔田佩克拉 Pekora": ["佩克拉", "pekora", "兔田"],
    "樱巫女 Miko": ["巫女", "35"],
    "宝钟玛琳 Marine": ["船长", "玛琳"],
    "白上吹雪 Fubuki": ["吹雪", "fbk", "狐狸"],
    "星街彗星 Suisei": ["彗星", "星街"],
    "七诗无铭 Mumei": ["无铭"],
    "法娜 Fauna": ["法娜"],
    "克洛尼 Kronii": ["克洛尼"],
    "贝尔丝 Baelz": ["贝尔丝", "老鼠"],
    "IRyS": ["irys"],
    "FUWAMOCO": ["软软", "毛毛", "狗狗"],
    "古石碧珠 Bijou": ["碧珠"],
    "琪琪 Gigi": ["琪琪"],
    "塞西莉亚 Cecilia": ["塞西莉亚", "cc"],
    "拉奥拉 Raora": ["拉奥拉"],
    "安亚 Anya": ["安亚"],
}

IMG_EXT = {".png", ".gif", ".jpg", ".jpeg", ".webp", ".avif", ".img"}
THUMB = 160   # 缩略图边长（像素）

# 数据包瘦身：太大的图缩小、重新压缩（只在变小时才替换原图）
SLIM = True
SLIM_MIN_BYTES = 300 * 1024   # 小于这个大小的图不动
STATIC_MAX = 512              # 静态图最长边
ANIM_MAX = 320                # 动图最长边
ANIM_MAX_FRAMES = 300         # 帧数太多的动图不处理（太慢）


def slim(path, frames, durations):
    """返回 (新数据, 新扩展名)；不需要或者没变小就返回 None"""
    if not SLIM or not frames:
        return None
    size = os.path.getsize(path)
    w, h = frames[0].size
    animated = len(frames) > 1
    limit = ANIM_MAX if animated else STATIC_MAX
    if size < SLIM_MIN_BYTES and max(w, h) <= limit:
        return None
    if animated and len(frames) > ANIM_MAX_FRAMES:
        return None
    scale = min(1.0, limit / max(w, h))
    nw, nh = max(1, int(w * scale)), max(1, int(h * scale))
    buf = io.BytesIO()
    try:
        if animated:
            small = [f.resize((nw, nh), Image.LANCZOS) for f in frames]
            small[0].save(buf, "GIF", save_all=True, append_images=small[1:],
                          duration=durations[: len(small)], loop=0, disposal=2, optimize=True)
            ext = ".gif"
        else:
            im = frames[0].resize((nw, nh), Image.LANCZOS)
            if im.getchannel("A").getextrema()[0] < 255:   # 有透明部分，用 PNG
                im.save(buf, "PNG", optimize=True)
                ext = ".png"
            else:
                im.convert("RGB").save(buf, "JPEG", quality=88, optimize=True)
                ext = ".jpg"
    except Exception:
        return None
    data = buf.getvalue()
    return (data, ext) if len(data) < size * 0.9 else None


def open_frames(path):
    """读出图片的所有帧（静态图就一帧）。Pillow 读不了时试试 ffmpeg。"""
    try:
        im = Image.open(path)
        frames = [f.convert("RGBA") for f in ImageSequence.Iterator(im)]
        durations = []
        for f in ImageSequence.Iterator(Image.open(path)):
            durations.append(f.info.get("duration", 80) or 80)
        return frames, durations
    except Exception:
        pass
    try:  # ffmpeg 兜底：转成 gif 再读
        tmp = os.path.join(tempfile.gettempdir(), "emote_conv.gif")
        subprocess.run(["ffmpeg", "-y", "-loglevel", "quiet", "-i", path, tmp], check=True, timeout=60,
                       stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
        im = Image.open(tmp)
        return [f.convert("RGBA") for f in ImageSequence.Iterator(im)], [80] * getattr(im, "n_frames", 1)
    except Exception:
        return None, None


def best_frame(frames):
    """动图的第一帧常常是空白的：挑不透明像素最多的一帧（前一半里优先）。"""
    if len(frames) == 1:
        return frames[0]
    cands = frames[: max(1, len(frames) // 2 + 1)]
    def filled(f):
        hist = f.getchannel("A").resize((32, 32)).histogram()
        return sum(hist[33:])
    return max(cands, key=filled)


def make_thumb(frames):
    f = best_frame(frames).copy()
    f.thumbnail((THUMB, THUMB))
    buf = io.BytesIO()
    f.save(buf, "PNG", optimize=True)
    return buf.getvalue()


def convert_for_chat(frames, durations):
    """AVIF 等聊天软件不一定支持的格式：动图转 GIF，静态图转 PNG。"""
    buf = io.BytesIO()
    if len(frames) > 1:
        frames[0].save(buf, "GIF", save_all=True, append_images=frames[1:],
                       duration=durations[: len(frames)], loop=0, disposal=2)
        return buf.getvalue(), ".gif"
    frames[0].save(buf, "PNG", optimize=True)
    return buf.getvalue(), ".png"


def folder_aliases(folder):
    out = set()
    for tok in re.split(r"[\s（）()]+", folder):
        tok = tok.strip()
        if len(tok) >= 2 and tok not in ("待确认", "其他", "hololive", "VTuber"):
            out.add(tok.lower())
            if re.fullmatch(r"[\u4e00-\u9fff]{4,}", tok):  # 白上吹雪 -> 吹雪
                out.add(tok[-2:])
    for n in NICKNAMES.get(folder, []):
        out.add(n.lower())
    return out


def main():
    if not os.path.exists(INDEX_CSV):
        print("找不到 {}，请先运行 生成索引.bat".format(INDEX_CSV))
        return
    os.makedirs(OUT_DIR, exist_ok=True)
    with open(INDEX_CSV, encoding="utf-8-sig", newline="") as f:
        rows = list(csv.reader(f))[1:]

    emotes, files, folders = [], [], set()
    skipped = 0
    for name, folder, tags, rel in rows:
        tag_list = tags.split()
        if BLOCK_TAGS & set(tag_list):
            skipped += 1
            continue
        path = os.path.join(EMOTE_DIR, rel)
        ext = os.path.splitext(path)[1].lower()
        if ext not in IMG_EXT or not os.path.exists(path):
            continue
        i = len(emotes)
        inner = "img/{}{}".format(i, ext)
        emotes.append("\t".join([str(i), name, folder, " ".join(tag_list), inner]))
        files.append((path, inner))
        folders.add(folder)

    alias_lines = []
    for folder in sorted(folders):
        if folder == "未分类":
            continue
        a = folder_aliases(folder)
        if a:
            alias_lines.append(folder + "\t" + " ".join(sorted(a)))

    py_lines = []
    for cp in pinyin_dict:
        ch = chr(cp)
        p = lazy_pinyin(ch)[0]
        if p and p != ch:
            py_lines.append(ch + "\t" + p)

    syn = open(SYN_FILE, encoding="utf-8").read() if os.path.exists(SYN_FILE) else ""
    auto = os.path.join(HERE, "同义词_自动.txt")   # build_meme_lexicon.py 生成的梗词库同义词
    if os.path.exists(auto):
        syn += "\n" + open(auto, encoding="utf-8").read()

    tmp = OUT_ZIP + ".tmp"
    with zipfile.ZipFile(tmp, "w") as z:
        def text(name, s):
            z.writestr(name, s.encode("utf-8"), compress_type=zipfile.ZIP_DEFLATED)
        renamed = {}
        text("aliases.tsv", "\n".join(alias_lines) + "\n")
        text("pinyin.txt", "\n".join(py_lines) + "\n")
        text("synonyms.txt", syn)
        bad = 0
        saved = 0
        for k, (src, inner) in enumerate(files, 1):
            i = inner.split("/")[1].split(".")[0]
            frames, durations = open_frames(src)
            if frames:
                z.writestr("thumbs/{}.png".format(i), make_thumb(frames), compress_type=zipfile.ZIP_STORED)
            else:
                bad += 1
            ext = os.path.splitext(inner)[1]
            slimmed = slim(src, frames, durations)
            if slimmed:
                data, new_ext = slimmed
            elif ext in (".avif", ".img") and frames:
                data, new_ext = convert_for_chat(frames, durations)
            else:
                data, new_ext = None, ext
            if data is not None:
                new_inner = "img/{}{}".format(i, new_ext)
                z.writestr(new_inner, data, compress_type=zipfile.ZIP_STORED)
                if new_inner != inner:
                    renamed[inner] = new_inner
                saved += os.path.getsize(src) - len(data)
            else:
                z.write(src, inner, compress_type=zipfile.ZIP_STORED)  # 图片本身已压缩，直接存
            if k % 500 == 0:
                print("  已打包 {}/{} 张".format(k, len(files)))
        # 格式转换过的，emotes.tsv 里的文件名也要跟着改
        for n, line in enumerate(emotes):
            cols = line.split("\t")
            if cols[4] in renamed:
                cols[4] = renamed[cols[4]]
                emotes[n] = "\t".join(cols)
        text("emotes.tsv", "id\tname\tfolder\ttags\tfile\n" + "\n".join(emotes) + "\n")
        if bad:
            print("  有 {} 张图读不出来，没做缩略图（App 里会显示名字）".format(bad))
        if saved > 0:
            print("  瘦身省下了 {:.0f} MB".format(saved / 1024 / 1024))
    os.replace(tmp, OUT_ZIP)
    mb = os.path.getsize(OUT_ZIP) / 1024 / 1024
    print("完成：{} 张表情（按屏蔽词跳过 {} 张），{:.0f} MB".format(len(emotes), skipped, mb))
    print("数据包：{}".format(OUT_ZIP))
    print("把它拷到手机，在「表情联想」App 里点「选择表情数据包（.zip）导入」选择这个文件。")
    if "--auto" not in sys.argv:
        input("按 Enter 退出...")


if __name__ == "__main__":
    main()
