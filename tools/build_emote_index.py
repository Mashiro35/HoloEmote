# -*- coding: utf-8 -*-
r"""
表情库 中文/角色索引生成器
用法：把表情图片放进 config.py 里的 EMOTE_DIR，双击「2_生成索引.bat」或运行 python build_emote_index.py
结果：
  表情文件夹\按角色\<角色名>\  —— 每个角色一个文件夹，文件名带中文关键词
  表情文件夹\表情索引.csv      —— 全部表情的对照表（可用 Excel 打开）
想修正某个表情的分类：编辑 表情文件夹\手动修正.csv（首次运行会自动生成模板），然后重新运行。
只用 Python 标准库。
"""
import csv
import os
import re
import shutil
import sys

from config import EMOTE_DIR
OUT_DIR = os.path.join(EMOTE_DIR, "按角色")
INDEX_CSV = os.path.join(EMOTE_DIR, "表情索引.csv")
FIX_CSV = os.path.join(EMOTE_DIR, "手动修正.csv")
VISION_CSV = os.path.join(EMOTE_DIR, "看图释义.csv")
CUSTOM_DIR = os.path.join(EMOTE_DIR, "自定义")   # 自己加的图：自定义\角色名\图片，文件名写关键词
PHONE_FIX_CSV = os.path.join(EMOTE_DIR, "手动修正_手机.csv")   # 手机 App 里导出的修改   # describe_emotes.py 生成
NAME_TAG_LIMIT = 6   # 文件名里最多放几个中文词，完整关键词在 表情索引.csv 里
MEANING_CSV = os.path.join(os.path.dirname(os.path.abspath(__file__)), "中文释义.csv")
SUFFIX_CSV = os.path.join(os.path.dirname(os.path.abspath(__file__)), "动作词表.csv")
IMG_EXT = {".png", ".gif", ".jpg", ".jpeg", ".webp", ".avif", ".img"}
UNSORTED = "未分类"
AUTO = "--auto" in sys.argv

# 角色表：文件夹名 -> 识别用的英文代号（下面是 hololive 等 VTuber 的示例，换成你自己表情库里的角色）
# 代号在表情名开头时一定识别；5 个字母以上的代号出现在名字中间也会识别。
# 中文名是常见的中文圈叫法，不准的话直接改这里。
CHARACTERS = {
    # hololive EN
    "森美声 Calliope":        ["mori", "calli", "calliope", "deadbeat"],
    "小鸟游琪亚拉 Kiara":     ["kiara", "kia", "tenchou", "kfp"],
    "一伊那尔栖 Ina":         ["ina", "inanis", "tako"],
    "噶呜古拉 Gura":          ["gura", "gawr", "chum"],
    "华生艾米莉亚 Amelia":    ["ame", "amelia", "watson", "bubba"],
    "IRyS":                   ["irys", "guyrys"],
    "九十九佐命 Sana":        ["sana"],
    "法娜 Fauna":             ["fauna", "faun", "fau", "sapling"],
    "克洛尼 Kronii":          ["kronii", "kroni"],
    "七诗无铭 Mumei":         ["mumei", "moom", "friend"],
    "贝尔丝 Baelz":           ["bae", "baelz", "mistersqueak"],
    "希奥莉 Shiori":          ["shiori", "shio"],
    "古石碧珠 Bijou":         ["bijou", "biboo", "pebble"],
    "涅丽莎 Nerissa":         ["nerissa", "neri", "rissa", "jailbird"],
    "FUWAMOCO":               ["fuwamoco", "fuwawa", "mococo", "fuwa", "moco", "fwmc", "baubau"],
    "伊丽莎白 Elizabeth":     ["elizabeth", "liz"],
    "琪琪 Gigi":              ["gigi", "grem"],
    "塞西莉亚 Cecilia":       ["cecilia", "ceci", "otomo", "immer"],
    "拉奥拉 Raora":           ["raora", "rao"],
    # hololive ID
    "莉苏 Risu":              ["risu"],
    "穆娜 Moona":             ["moona"],
    "伊欧菲 Iofi":            ["iofi"],
    "奥莉 Ollie":             ["ollie"],
    "安亚 Anya":              ["anya"],
    "蕾内 Reine":             ["reine"],
    "泽塔 Zeta":              ["zeta"],
    "卡埃拉 Kaela":           ["kaela"],
    "可波 Kobo":              ["kobo"],
    # hololive JP
    "时乃空 Sora":            ["sora"],
    "萝卜子 Roboco":          ["roboco", "robo"],
    "樱巫女 Miko":            ["miko", "35p"],
    "星街彗星 Suisei":        ["suisei", "sui"],
    "AZKi":                   ["azki"],
    "夜空梅露 Mel":           ["mel"],
    "白上吹雪 Fubuki":        ["fubuki", "fbk", "fubu"],
    "夏色祭 Matsuri":         ["matsuri"],
    "亚绮 Aki":               ["aki", "akirose"],
    "赤井心 Haato":           ["haato", "haachama", "haacham", "chama"],
    "凑阿库娅 Aqua":          ["aqua", "akua"],
    "紫咲诗音 Shion":         ["shion"],
    "百鬼绫目 Ayame":         ["ayame"],
    "癒月巧可 Choco":         ["choco"],
    "大空昴 Subaru":          ["subaru", "suba", "shuba"],
    "大神澪 Mio":             ["mio"],
    "猫又小粥 Okayu":         ["okayu"],
    "戌神沁音 Korone":        ["korone", "koro"],
    "兔田佩克拉 Pekora":      ["pekora", "peko", "nousagi"],
    "润羽露西娅 Rushia":      ["rushia"],
    "不知火芙蕾雅 Flare":     ["flare"],
    "白银诺艾尔 Noel":        ["noel"],
    "宝钟玛琳 Marine":        ["marine"],
    "天音彼方 Kanata":        ["kanata", "kana"],
    "桐生可可 Coco":          ["coco"],
    "角卷绵芽 Watame":        ["watame", "wata"],
    "常暗永远 Towa":          ["towa", "bibi"],
    "姬森璐娜 Luna":          ["luna", "nanora"],
    "雪花菈米 Lamy":          ["lamy"],
    "桃铃音音 Nene":          ["nene"],
    "狮白牡丹 Botan":         ["botan", "ssrb"],
    "尾丸波尔卡 Polka":       ["polka", "pol"],
    "拉普拉斯 Laplus":        ["laplus", "lap"],
    "鹰岭琉依 Lui":           ["lui"],
    "博衣小夜璃 Koyori":      ["koyori", "koyo"],
    "沙花叉克萝耶 Chloe":     ["chloe"],
    "风真伊吕波 Iroha":       ["iroha", "iroh"],
    "火威青 Ao":              ["ao"],
    "音乃濑奏 Kanade":        ["kanade"],
    "一条莉莉华 Ririka":      ["ririka", "riri"],
    "儒烏风亭螺钿 Raden":     ["raden"],
    "轰一 Hajime":            ["hajime"],
    "响咲莉奥娜 Riona":       ["riona"],
    "虎金妃笑 Niko":          ["niko"],
    "水宫枢 Su":              [],
    "轮堂千速 Chihaya":       ["chihaya", "chiha"],
    "绮绮罗罗薇薇 Vivi":      ["vivi", "rirara"],
    "YAGOO":                  ["yagoo"],
    "友人A A-chan":           ["achan"],
    "春先和 Nodoka":          ["nodoka"],
    # ASOBI★MAWARI-TAI!（2026年9月出道，中文译名还不统一）
    "百灯 Kyoko":             ["kyoko"],
    "热千 Mela":              ["mela"],
    "铃鸣 Tsuzuri":           ["tsuzuri", "tsuzu"],
    "宙科索菲娅 Sopia":       ["sopia"],
    # 非 hololive（只放比较确定的，文件夹用英文名）
    "holostars Magni":        ["magni"],
    "holostars Altare":       ["altare"],
    "holostars Vesper":       ["vesper"],
    "holostars Bettel":       ["bettel"],
    "holostars Axel":         ["axel"],
    "彩虹社 Pomu":            ["pomu"],
    "彩虹社 Selen":           ["selen"],
    "彩虹社 Rosemi":          ["rosemi"],
    "彩虹社 Elira":           ["elira"],
    "Dokibird":               ["doki", "dokibird"],
    "Nimi Nightmare":         ["nimi"],
    "Neuro-sama":             ["neuro"],
    "Henya":                  ["henya"],
    "Phase Pippa":            ["pippa"],
    "Phase Tenma":            ["tenma"],
    "Phase Lumi":             ["lumi"],
    "Phase Eimi":             ["eimi"],
    "Phase Jelly":            ["jelly"],
    "Phase Shiina":           ["shiina"],
    "Phase Mari Mari":        ["marimari"],
    "Mint Fantome":           ["mint", "minto"],
    "KSON":                   ["kson"],
    "其他 VTuber":            ["ironmouse"],
    "hololive 团体":          ["holox", "flowglow", "regloss", "nepolabo", "asobitai"],
    "Ryan Gosling（梗）":     ["gosling", "gos"],
    "ogey rrat（佩克拉梗）":   ["ogey", "rrat"],
    "Speaki（Trickcal梗）":   ["speaki"],
    "om3tcw（网站自己的表情）": ["om3tcw"],
    "hololive 吉祥物":        ["udin"],
    "Doro（NIKKE梗）":        ["doro"],
    "Padoru（圣诞梗）":       ["padoru"],
}

# 动作/情绪词 -> 中文关键词（只在去掉角色代号后的部分里找）
ACTIONS = {
    "sad": "难过", "cry": "哭", "sob": "哭", "tear": "流泪",
    "smug": "得意", "laugh": "笑", "lol": "笑", "lmao": "笑", "kek": "笑", "smile": "微笑",
    "happy": "开心", "joy": "开心", "love": "爱心", "heart": "爱心", "kiss": "亲亲",
    "shock": "震惊", "wow": "惊讶", "surprise": "惊讶", "huh": "疑惑", "what": "疑惑",
    "confused": "疑惑", "think": "思考", "hmm": "思考",
    "cool": "酷", "sleep": "睡觉", "eepy": "困", "sleepy": "困", "tired": "累",
    "dance": "跳舞", "vibe": "摇摆", "wave": "挥手", "hi": "打招呼", "hello": "打招呼",
    "bye": "再见", "pat": "摸头", "hug": "抱抱", "angry": "生气", "mad": "生气",
    "rage": "暴怒", "scared": "害怕", "scary": "吓人", "fear": "害怕", "pray": "祈祷",
    "clap": "鼓掌", "gun": "枪", "eat": "吃", "nom": "吃", "yum": "好吃", "sip": "喝",
    "drink": "喝", "drunk": "喝醉", "salute": "敬礼", "wink": "眨眼", "blush": "脸红",
    "lewd": "色", "stare": "盯", "sideeye": "斜眼", "peek": "偷看", "lurk": "潜水",
    "hype": "激动", "pog": "激动", "cheer": "欢呼", "party": "派对", "cope": "嘴硬",
    "ok": "OK", "yes": "是", "no": "不", "nod": "点头", "spin": "转圈", "run": "跑",
    "sweat": "流汗", "panic": "慌", "dead": "死了", "rip": "寄", "sus": "可疑",
    "comfy": "舒服", "cozy": "舒服", "cute": "可爱", "flex": "秀", "pout": "嘟嘴",
    "cringe": "尴尬", "facepalm": "捂脸", "point": "指", "thumbsup": "点赞",
    "fire": "火", "xmas": "圣诞", "bonk": "敲头", "whack": "敲", "slap": "扇",
    "smash": "砸", "shake": "发抖", "nervous": "紧张", "plush": "玩偶",
    "sing": "唱歌", "scream": "尖叫", "yell": "大喊", "uwu": "uwu", "rat": "老鼠",
    "sneeze": "喷嚏", "hang": "挂着", "glare": "瞪",
    "evil": "坏笑", "derp": "呆", "dumb": "呆", "stupid": "笨", "sorry": "抱歉",
    "thanks": "谢谢", "ty": "谢谢", "gm": "早安", "gn": "晚安", "hands": "手",
    "eyes": "眼睛", "look": "看", "shy": "害羞", "chill": "放松", "bless": "保佑",
    "hehe": "嘿嘿", "pain": "痛苦", "hurt": "痛", "lost": "迷路", "orb": "球",
    "head": "头", "fat": "胖", "dog": "狗", "cat": "猫", "shrimp": "虾",
    "eyeroll": "翻白眼", "beam": "光束", "wiggle": "扭", "jam": "摇摆", "pet": "摸摸",
    "groove": "摇摆", "peace": "比耶", "zoom": "放大", "melt": "融化", "kneel": "跪",
    "scheme": "阴谋", "judge": "评判", "mogu": "吃", "flip": "翻", "jump": "跳",
    "walk": "走", "nap": "睡觉", "yawn": "打哈欠", "brain": "大脑", "baby": "宝宝",
    "bonk": "敲头", "chef": "厨师", "drum": "打鼓", "guitar": "吉他", "mic": "麦克风",
}


# 名字前缀反复出现、但我确认不了是谁的，单独成组，文件夹名「待确认 前缀」
UNKNOWN_GROUPS = ["garg", "koragi", "cheeb", "filly", "saba",
                  "juna", "unity", "lexi", "yogi", "coni", "roca", "mambo", "nitty",
                  "poko", "pika", "chatting", "bloop", "cube", "ebi", "pochi", "chattini"]


def read_fix_csv(path, fixes):
    with open(path, encoding="utf-8-sig", newline="") as f:
        rows = list(csv.reader(f))
    for row in rows[1:]:
        if row and row[0].strip():
            row += ["", ""]
            fixes[row[0].strip().lower()] = (row[1].strip(), row[2].strip())


def load_fixes():
    """先读随脚本附带的 中文释义.csv，再读 手动修正.csv（后者优先）。
    格式都是：原名,角色,中文关键词。角色留空就用自动识别。"""
    fixes = {}
    if os.path.exists(MEANING_CSV):
        read_fix_csv(MEANING_CSV, fixes)
    if not os.path.exists(FIX_CSV):
        with open(FIX_CSV, "w", encoding="utf-8-sig", newline="") as f:
            w = csv.writer(f)
            w.writerow(["原名", "角色（填 按角色 里的文件夹名）", "中文关键词（空格分隔）"])
            w.writerow(["inapero", "一伊那尔栖 Ina", "舔"])
        return fixes
    read_fix_csv(FIX_CSV, fixes)
    if os.path.exists(PHONE_FIX_CSV):   # 手机上改的最优先
        read_fix_csv(PHONE_FIX_CSV, fixes)
    return fixes


def phone_fixed_names():
    names = set()
    if os.path.exists(PHONE_FIX_CSV):
        with open(PHONE_FIX_CSV, encoding="utf-8-sig", newline="") as f:
            for row in list(csv.reader(f))[1:]:
                if row and row[0].strip():
                    names.add(row[0].strip().lower())
    return names


def build_alias_list():
    pairs = []
    for folder, aliases in CHARACTERS.items():
        for a in aliases:
            pairs.append((a.lower(), folder))
    pairs.sort(key=lambda p: -len(p[0]))  # 长代号优先，避免 ina 抢了 inanis
    return pairs


def find_character(name, aliases):
    for a, folder in aliases:
        if name.startswith(a):
            return folder, name[len(a):]
    for a, folder in aliases:
        if len(a) >= 5 and a in name:
            return folder, name.replace(a, " ", 1)
    for a, folder in aliases:  # 角色代号在结尾，如 winkchama
        if len(a) >= 4 and name.endswith(a):
            return folder, name[: -len(a)]
    for g in UNKNOWN_GROUPS:
        if name.startswith(g):
            return "待确认 " + g, name[len(g):]
    return UNSORTED, name


SUFFIX_ZH = {}


def load_suffixes():
    """动作词表.csv：去掉角色名后剩下的整段英文 -> 中文。可以自己往里加。"""
    if os.path.exists(SUFFIX_CSV):
        with open(SUFFIX_CSV, encoding="utf-8-sig", newline="") as f:
            for row in list(csv.reader(f))[1:]:
                if len(row) >= 2 and row[0].strip():
                    SUFFIX_ZH[row[0].strip().lower()] = row[1].split()


# 补充的部分匹配词（2026-12 复查时加入）
ACTIONS.update({
    "dab": "嘚瑟", "death": "死了", "snapped": "消失", "suspicious": "可疑", "bocchi": "孤独",
    "booty": "屁股", "ass": "屁股", "ogey": "好的", "rrat": "老鼠 造谣", "empty": "放空", "vibrate": "发抖",
    "piano": "钢琴", "pretty": "漂亮", "nonono": "不要", "colonthree": "猫嘴", "creatura": "怪物",
    "creature": "怪物", "cryptid": "怪物", "dino": "恐龙", "eats": "吃", "cook": "做饭", "shook": "震惊",
    "sipped": "喝", "rap": "说唱", "snap": "响指 消失",
})
# 三个字母的词出现在结尾时，这些整词不算（carpet 不是 pet）
FALSE_END = ("carpet", "trumpet", "puppet", "limpet", "grass", "glass", "class", "brass", "bass", "mass", "pass",
             "trap", "wrap", "scrap", "strap", "nomad", "beat", "beats", "great", "treat", "trip", "strip",
             "jesus", "corndog", "hotdog", "butterdog")
# 某些词出现在这些更长的词里时不算（erratic 里的 rrat、heartbeats 里的 eats、death note、rape 里的 rap）
NOT_INSIDE = {"rrat": ("errat", "narrat"), "eats": ("beats",), "death": ("deathnote",), "rap": ("rape",),
              "eat": ("beat", "great"), "dog": ("corndog", "hotdog"), "nap": ("snap",), "pain": ("paint",),
              "cry": ("cryle",)}


# ---------------- 看图关键词清洗（读取 看图释义.csv 时自动做，重新看图也不会丢） ----------------
VISION_META = set("""VTuber 表情包 聊天用 互动 动漫 网络梗 网络用语 粉丝互动 聊天表情 粉丝 小表情 少女 动图 hololive Hololive
动漫角色 直播 VTuber表情包 聊天梗 动态 聊天 动态表情 角色 粉丝梗 动漫少女 角色扮演 卡通 VTuber粉丝 粉丝文化 动图表情 玩梗
虚拟偶像 二次元 动漫风 表情 梗图 聊天用语 VTuber表情 网络表情包 动漫头像 动态图 VTuber日常 虚拟主播 聊天用图 动漫风格 网络表情
动漫表情 互动表情 动画表情 VTuber梗 游戏梗 表情变化 动作表情 聊天表情包 角色头像 卡通角色 萌系角色 VTuber粉丝梗 动画角色
搞笑表情包 粉丝社区 日常互动 可爱角色 粉丝图 网络梗图 表情管理 表情图 动作表情包 直播互动 角色动作 VTuber粉丝圈 虚拟角色 默认表情
动态效果 粉丝创作 角色表情 动图帧 虚拟现实 搞笑动图 角色动图 动态姿势 网络热词 聊天用表情 动漫女孩 卡通形象 日常表情 中性表情
VTuber文化 卡通人物 虚拟 动漫梗 网络延迟 动漫少年 卡通风格 自杀梗 日常 萌系 萌 AI 少女心 小动作 手势 动感 Q版 表情动作
VTuber相关 頭像 头像 動漫 動畫 动画 可爱VTuber 萌系动作 萌系表情""".split())
VISION_RENAME = {"粉丝应援": "应援", "死亡梗": "死了"}
EMO_GROUPS = {
    "pos": {"开心", "得意", "快乐", "欢乐", "兴奋", "大笑", "庆祝", "胜利", "欢呼", "好耶", "耶", "满足"},
    "sad": {"哭", "难过", "委屈", "哭泣", "崩溃", "流泪", "伤心", "泪目", "痛苦", "大哭"},
    "angry": {"生气", "不爽", "愤怒", "暴怒", "气死", "发火"},
    "scared": {"害怕", "惊恐", "吓到", "发抖"},
    "tired": {"困", "累", "睡觉", "困了", "疲惫"},
}


def _emo(word):
    return {g for g, ws in EMO_GROUPS.items() if word in ws}


def clean_vision(words, name_tags, stem):
    """小模型的看图关键词：删掉「VTuber/表情包」这类没区分度的词，拆开「无语/困惑」，
    「可爱」「开心」只在排得靠前时保留，和文件名情绪矛盾时以文件名为准。"""
    toks = []
    for t in words:
        for p in t.split("/"):
            p = VISION_RENAME.get(p.strip(), p.strip())
            if not p or p in VISION_META:
                continue
            for pat in (r"(.{2,})(表情包|表情)", r"(.{2,})少女", r"(.{2,})梗"):
                m = re.fullmatch(pat, p)
                if m:
                    p = "" if m.group(1) in VISION_META else m.group(1)
                    break
            if p and p not in VISION_META and p not in ("无", "面无") and p not in toks:
                toks.append(p)
    if "可爱" in toks and toks.index("可爱") >= 3:
        toks.remove("可爱")
    if "开心" in toks and toks.index("开心") >= 2:
        toks.remove("开心")
    name_emo = set().union(*[_emo(t) for t in name_tags]) if name_tags else set()
    if name_emo and toks:
        v = _emo(toks[0])
        if v and name_emo.isdisjoint(v) and not ("pos" in v and stem.lower().endswith("smile")):
            bad = set().union(*[EMO_GROUPS[g] for g in v])
            toks = [t for t in toks if t not in bad]
    return toks[:10]


def find_actions(rest):
    found = []
    rest = rest.strip()
    exact = SUFFIX_ZH.get(re.sub(r"[\d_]+$", "", rest))
    if exact:  # 整段在词表里，直接用
        return list(exact)
    for word in sorted(ACTIONS, key=len, reverse=True):
        zh = ACTIONS[word]
        if len(word) >= 4:
            hit = word in rest
        elif len(word) == 3:  # 三个字母的词容易误伤（strip 里有 rip），只在开头或结尾、且剩下部分很短时算
            hit = rest == word or (len(rest) <= 6 and (rest.startswith(word) or rest.endswith(word)))
            # 结尾的三字母词：前面是不认识的名字也算（africatpet → pet），排除 carpet 这类整词
            if not hit and len(rest) <= 16 and rest.endswith(word) and not rest.endswith(FALSE_END):
                hit = True
        else:  # 两个字母的词必须整段相同
            hit = rest == word
        if hit and any(x in rest for x in NOT_INSIDE.get(word, ())):
            hit = False
        if hit and zh not in found:
            found.append(zh)
            rest = rest.replace(word, " ")
    return found


def clean_for_filename(s):
    return re.sub(r'[<>:"/\\|?*]', "_", s).strip()


def link_or_copy(src, dst):
    try:
        os.link(src, dst)  # 硬链接，不占额外空间
        return "link"
    except OSError:
        shutil.copy2(src, dst)
        return "copy"


def main():
    if not os.path.isdir(EMOTE_DIR):
        print("找不到 {}，请先运行下载脚本。".format(EMOTE_DIR))
        None if AUTO else input("按 Enter 退出...")
        return

    files = []
    for root, dirs, names in os.walk(EMOTE_DIR):
        if os.path.abspath(root).startswith(os.path.abspath(OUT_DIR)):
            continue
        for n in names:
            if os.path.splitext(n)[1].lower() in IMG_EXT:
                files.append(os.path.join(root, n))
    if not files:
        print("{} 里没有找到图片。".format(EMOTE_DIR))
        None if AUTO else input("按 Enter 退出...")
        return

    if os.path.isdir(OUT_DIR):
        shutil.rmtree(OUT_DIR)  # 只删除本脚本生成的「按角色」文件夹，原图不动
    os.makedirs(OUT_DIR)

    load_suffixes()
    fixes = load_fixes()
    phone_fixed = phone_fixed_names()
    vision = {}
    if os.path.exists(VISION_CSV):
        with open(VISION_CSV, encoding="utf-8-sig", newline="") as f:
            for row in list(csv.reader(f))[1:]:
                if len(row) >= 3 and row[0].strip():
                    vision[row[0].strip().lower()] = row[2].split()
    aliases = build_alias_list()
    rows, used, modes = [], set(), {"link": 0, "copy": 0}

    for path in sorted(files):
        stem, ext = os.path.splitext(os.path.basename(path))
        key = re.sub(r"_\d+$", "", stem).lower()  # 去掉重名时加的 _2
        folder, rest = find_character(key, aliases)
        tags = find_actions(rest)
        rel_parts = os.path.relpath(path, EMOTE_DIR).split(os.sep)
        if rel_parts[0] == "自定义":
            # 自定义\角色名\关键词1 关键词2.gif：文件夹就是角色，文件名里的词就是关键词
            if len(rel_parts) >= 3:
                folder = clean_for_filename(rel_parts[1])
            tags = [w for w in re.split(r"[\s_，,]+", re.sub(r"_\d+$", "", stem)) if w]
        if stem.lower() in fixes or key in fixes:
            fix_char, fix_tags = fixes.get(stem.lower()) or fixes[key]
            if fix_char:
                folder = clean_for_filename(fix_char)
            if fix_tags:
                tags = fix_tags.split()

        # 原名里的英文动作词也存一份（inacry -> cry），英文打字也能直接命中
        en = re.sub(r"[\d_]+$", "", rest.strip())
        if folder != UNSORTED and re.fullmatch(r"[a-z]{3,16}", en or "") and en not in tags:
            tags.append(en)
        vis_words = [] if stem.lower() in phone_fixed else clean_vision(vision.get(stem.lower(), []), list(tags), stem)
        for w in vis_words:  # 看图得到的关键词（已清洗），接在后面（手机上改过的就以手机为准）
            if w not in tags:
                tags.append(w)
        zh_name = folder.split()[0] if folder != UNSORTED and not folder.startswith("待确认") else ""
        label = " ".join([zh_name] + tags[:NAME_TAG_LIMIT]).strip()
        new_name = clean_for_filename("{} {}".format(label, stem).strip()) + ext
        target_dir = os.path.join(OUT_DIR, folder)
        os.makedirs(target_dir, exist_ok=True)
        target = os.path.join(target_dir, new_name)
        n = 2
        while target.lower() in used:
            target = os.path.join(target_dir, "{} ({}){}".format(os.path.splitext(new_name)[0], n, ext))
            n += 1
        used.add(target.lower())
        modes[link_or_copy(path, target)] += 1
        rows.append([stem, folder, " ".join(tags), os.path.relpath(target, EMOTE_DIR)])

    with open(INDEX_CSV, "w", encoding="utf-8-sig", newline="") as f:
        w = csv.writer(f)
        w.writerow(["原名", "角色", "中文关键词", "文件位置"])
        w.writerows(rows)

    unsorted = sum(1 for r in rows if r[1] == UNSORTED)
    print("完成！共 {} 张，已分到角色 {} 张，未分类 {} 张。".format(len(rows), len(rows) - unsorted, unsorted))
    if modes["copy"]:
        print("注意：这个硬盘不支持硬链接，已改为复制，会多占一份空间。")
    print("角色文件夹：{}".format(OUT_DIR))
    print("对照表：{}".format(INDEX_CSV))
    None if AUTO else input("按 Enter 退出...")


if __name__ == "__main__":
    main()
