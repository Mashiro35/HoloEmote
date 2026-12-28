# -*- coding: utf-8 -*-
"""
梗词库构建（阶段二）
  1. 下载公开的梗数据（只下载到你自己电脑上，不上传、不再分发）
  2. 整理成统一格式，加上你自己补充的「自己的梗.csv」
  3. 用本地模型（Ollama）把每条梗归到《用法分类表》里，顺便给出英文对应
  4. 导出「人工检查.csv」给你抽查；你改过的放进「人工修正.csv」，下次运行会以它为准
  5. 生成「同义词_自动.txt」，打包手机数据包时会和「同义词.txt」合并

用法：
  先试：  python build_meme_lexicon.py --test 30      （只归类 30 条，看效果）
  不用模型：python build_meme_lexicon.py --no-llm     （只用 梗词库_归类.csv + V圈黑话对照.csv，几秒钟）
  正式：  python build_meme_lexicon.py                （可以随时关掉，下次接着跑）
  只重新生成（改完人工修正后）：python build_meme_lexicon.py --no-llm
  清空旧结果重新归类：         python build_meme_lexicon.py --redo --test 30
需要：Ollama 已打开，模型已下载（和看图用的是同一个）
"""
import csv
import io
import json
import os
import re
import sys
import time
import urllib.request
import zipfile

sys.stdout.reconfigure(line_buffering=True)

MODEL = "qwen3-vl:4b-instruct"     # 和看图脚本用同一个模型；显存大的电脑可以用 --model qwen3-vl:32b-instruct
if "--model" in sys.argv and sys.argv.index("--model") + 1 < len(sys.argv):
    MODEL = sys.argv[sys.argv.index("--model") + 1]
OLLAMA = "http://localhost:11434/api/chat"

HERE = os.path.dirname(os.path.abspath(__file__))
WORK = os.path.join(HERE, "梗词库")
RAW = os.path.join(WORK, "raw")
INTENTS_FILE = os.path.join(HERE, "用法分类表.json")
OWN_FILE = os.path.join(HERE, "自己的梗.csv")
# 已经定好用法的对照表，不用模型再归类（后面的覆盖前面的）
CURATED_FILES = [os.path.join(HERE, "梗词库_归类.csv"), os.path.join(HERE, "V圈黑话对照.csv"),
                 os.path.join(HERE, "我的常用语.csv")]
ENTRIES = os.path.join(WORK, "条目.jsonl")
LLM_OUT = os.path.join(WORK, "归类结果.jsonl")
FINAL = os.path.join(WORK, "梗词库.jsonl")
REVIEW = os.path.join(WORK, "人工检查.csv")
FIXES = os.path.join(WORK, "人工修正.csv")
SYN_OUT = os.path.join(HERE, "同义词_自动.txt")

SOURCES = {
    "buzzword": ("https://raw.githubusercontent.com/NooBlock/astrbot-rag-kb/main/corpora/01_cheer_terms/chunks.jsonl", "buzzword.jsonl"),
    "vbar": ("https://raw.githubusercontent.com/NooBlock/astrbot-rag-kb/main/corpora/04_vbar/chunks.jsonl", "vbar.jsonl"),
    "meme_archive": ("https://raw.githubusercontent.com/EzraX21/meme-archive/main/memearchive/data/memes.json", "meme_archive.json"),
    "cn_mcp": ("https://raw.githubusercontent.com/zhufuhai666-hub/cn-mcp/main/data/slang-extras.json", "cn_mcp.json"),
    "nmsl": ("https://raw.githubusercontent.com/gaowanliang/NMSL/master/src/data/emoji.json", "nmsl.json"),
    "lol_wiki": ("https://codeload.github.com/debugtheworldbot/lol-meme-wiki/zip/refs/heads/main", "lol_wiki.zip"),
}
ARCHIVE_CIRCLE = {"A": "通用", "B": "通用", "C": "影视综艺", "D": "通用", "E": "游戏",
                  "F": "二次元/B站", "G": "方言", "H": "英文梗", "I": "通用", "J": "通用"}


# ---------------------------------------------------------------- 下载
def download():
    os.makedirs(RAW, exist_ok=True)
    for name, (url, fn) in SOURCES.items():
        path = os.path.join(RAW, fn)
        if os.path.exists(path) and os.path.getsize(path) > 0:
            continue
        try:
            req = urllib.request.Request(url, headers={"User-Agent": "Mozilla/5.0"})
            with urllib.request.urlopen(req, timeout=120) as r:
                data = r.read()
            open(path, "wb").write(data)
            print("  下载 {}：{} KB".format(name, len(data) // 1024))
        except Exception as e:
            print("  下载 {} 失败：{}（跳过这个来源）".format(name, e))


# ---------------------------------------------------------------- 整理成统一格式
def _field(text, key):
    m = re.search(r"【" + key + r"】(.*?)(?:\n【|$)", text, re.S)
    return m.group(1).strip() if m else ""


def parse_all():
    out = []

    def add(term, meaning, circle, source, aliases=(), extra=None):
        term = (term or "").strip()
        if not term or len(term) > 30:
            return
        e = {"梗": term, "别名": [a.strip() for a in aliases if a and a.strip() and a.strip() != term],
             "释义": re.sub(r"\s+", " ", meaning or "").strip()[:300], "圈子": circle, "来源": source}
        if extra:
            e.update(extra)
        out.append(e)

    p = os.path.join(RAW, "buzzword.jsonl")
    if os.path.exists(p):
        for line in open(p, encoding="utf-8"):
            t = json.loads(line)["text"]
            add(_field(t, "词条"), _field(t, "释义") or _field(t, "详解"), "通用", "Buzzword")

    p = os.path.join(RAW, "vbar.jsonl")
    if os.path.exists(p):
        for line in open(p, encoding="utf-8"):
            t = json.loads(line)["text"]
            add(_field(t, "词条"), _field(t, "释义"), "VTuber", "V吧黑话")

    p = os.path.join(RAW, "meme_archive.json")
    if os.path.exists(p):
        for it in json.load(open(p, encoding="utf-8")).get("items", []):
            add(it.get("term"), (it.get("meaning") or "") + " 例：" + (it.get("example") or ""),
                ARCHIVE_CIRCLE.get(it.get("cat"), "通用"), "meme-archive")

    p = os.path.join(RAW, "cn_mcp.json")
    if os.path.exists(p):
        for it in json.load(open(p, encoding="utf-8")):
            add(it.get("t"), (it.get("d") or "") + " 情感：" + (it.get("emotion") or ""), "通用", "cn-mcp",
                extra={"参考英译": it.get("en", "")})

    p = os.path.join(RAW, "lol_wiki.zip")
    if os.path.exists(p):
        with zipfile.ZipFile(p) as z:
            for n in z.namelist():
                if "/content/memes/" in n and n.endswith(".mdx"):
                    head = z.read(n).decode("utf-8", "replace").split("---")
                    if len(head) < 3:
                        continue
                    fm = head[1]
                    title = re.search(r'^title:\s*"?(.*?)"?\s*$', fm, re.M)
                    summ = re.search(r'^summary:\s*"?(.*?)"?\s*$', fm, re.M)
                    al = re.search(r"^aliases:\s*\[(.*?)\]", fm, re.M)
                    aliases = re.findall(r'"(.*?)"', al.group(1)) if al else []
                    add(title.group(1) if title else "", summ.group(1) if summ else "", "英雄联盟", "lol-meme-wiki", aliases)

    if os.path.exists(OWN_FILE):
        with open(OWN_FILE, encoding="utf-8-sig", newline="") as f:
            for row in list(csv.reader(f))[1:]:
                if row and row[0].strip():
                    row += [""] * 4
                    add(row[0], row[2], row[3] or "自己", "自己", re.split(r"[\s,，、]+", row[1]))

    # 同名去重：先出现的为准，别名合并
    seen = {}
    for e in out:
        k = e["梗"]
        if k in seen:
            seen[k]["别名"] = sorted(set(seen[k]["别名"] + e["别名"]))
            if e["来源"] == "自己":   # 自己补充的优先
                seen[k].update({x: e[x] for x in ("释义", "圈子", "来源")})
        else:
            seen[k] = e
    return list(seen.values())


# ---------------------------------------------------------------- 本地模型归类
def intent_prompt(intents):
    lines = ["{}：{}（{}）".format(i["id"], i["名称"], i["什么时候发"]) for i in intents]
    return "\n".join(lines)


PROMPT = """你是熟悉中文网络梗、表情包和聊天习惯的专家。任务：判断一个梗能不能在聊天里**单独发出来回应别人或表达情绪**，能的话属于哪个用法。

《用法分类表》（id：名称（什么时候发））：
{intents}

判断规则：
1. 默认「不能当回应用」。只有大家确实会把它当成一句话单独发出来表达情绪、态度、回应别人时，才算能用。
2. 只是指代某个人、物、食物、事件、现象、概念、群体、作品、比赛的梗（名词性的），一律不能用。
3. 用法最多 2 个；第二个只有在非常明确时才填。宁可少填，不要乱猜。
4. 按聊天时的实际用法判断，不按字面意思。
5. 拿不准就把「把握」填 1。

例子：
- 白人饭（一种冷餐） → {{"能当回应用": false, "用法": [], "把握": 3}}
- 电子榨菜（下饭看的视频） → {{"能当回应用": false, "用法": [], "把握": 3}}
- 破防（被戳中心里难受） → {{"能当回应用": true, "用法": ["sad"], "把握": 3}}
- 你急了（嘲讽对方情绪失控） → {{"能当回应用": true, "用法": ["mock_tilt"], "把握": 3}}
- 绝绝子（夸东西很好，有时反讽） → {{"能当回应用": true, "用法": ["praise", "sarcasm"], "把握": 2}}
- 哒咩（不行、不要） → {{"能当回应用": true, "用法": ["refuse"], "把握": 3}}

现在判断这个梗：
梗：{term}
别名：{aliases}
圈子：{circle}
释义：{meaning}
{extra}
只输出 JSON：
{{"能当回应用": true 或 false, "用法": [0 到 2 个用法 id], "把握": 1 到 3, "英文对应": [0 到 3 个用法相同的英文梗或口语], "语气强度": 1 到 3, "冒犯程度": 0 到 2, "一句话释义": "不超过 30 字"}}"""


def ask(prompt):
    body = json.dumps({
        "model": MODEL,
        "messages": [{"role": "user", "content": prompt}],
        "format": "json", "stream": False, "think": False,
        "options": {"temperature": 0.1, "num_ctx": 4096, "num_predict": 300, "repeat_penalty": 1.1},
    }).encode()
    req = urllib.request.Request(OLLAMA, data=body, headers={"Content-Type": "application/json"})
    with urllib.request.urlopen(req, timeout=300) as r:
        text = json.load(r)["message"]["content"]
    text = re.sub(r"<think>.*?</think>", "", text, flags=re.S)
    m = re.search(r"\{.*\}", text, flags=re.S)
    if not m:
        raise ValueError("模型没有返回 JSON")
    return json.loads(m.group(0))


def clean_result(d, valid):
    def ints(v, lo, hi, default):
        try:
            return max(lo, min(hi, int(v)))
        except Exception:
            return default
    uses = [u for u in (d.get("用法") or []) if u in valid][:2]
    sure = ints(d.get("把握"), 1, 3, 1)
    able = bool(d.get("能当回应用")) and bool(uses) and sure >= 2   # 把握低的不要
    en = [str(x).strip() for x in (d.get("英文对应") or []) if str(x).strip()][:3]
    return {"能当回应用": able, "用法": uses if able else [], "英文对应": en, "把握": sure,
            "语气强度": ints(d.get("语气强度"), 1, 3, 2), "冒犯程度": ints(d.get("冒犯程度"), 0, 2, 0),
            "一句话释义": str(d.get("一句话释义") or "")[:40]}


def classify(entries, intents, test_n=None):
    valid = {i["id"] for i in intents}
    done = {}
    if os.path.exists(LLM_OUT):
        for line in open(LLM_OUT, encoding="utf-8"):
            try:
                d = json.loads(line)
                done[d["梗"]] = d
            except Exception:
                pass
    todo = [e for e in entries if e["梗"] not in done]
    if test_n:
        todo = todo[:test_n]
    if not todo:
        return done
    try:
        urllib.request.urlopen("http://localhost:11434/api/tags", timeout=5)
    except Exception:
        print("连不上 Ollama，跳过归类。请先打开 Ollama 再运行。")
        return done
    print("需要归类 {} 条（已完成 {} 条），模型：{}".format(len(todo), len(done), MODEL))
    ip = intent_prompt(intents)
    t0, fails = time.time(), 0
    with open(LLM_OUT, "a", encoding="utf-8") as out:
        for k, e in enumerate(todo, 1):
            extra = "参考英译：" + e["参考英译"] if e.get("参考英译") else ""
            prompt = PROMPT.format(intents=ip, term=e["梗"], aliases="、".join(e["别名"]) or "无",
                                   circle=e["圈子"], meaning=e["释义"] or "无", extra=extra)
            r = None
            for attempt in range(3):
                try:
                    r = clean_result(ask(prompt), valid)
                    break
                except Exception:
                    time.sleep(3 * (attempt + 1))
            if r is None:
                fails += 1
                if fails >= 15:
                    print("连续失败太多次，先停下。重启 Ollama 后再运行会接着跑。")
                    break
                continue
            fails = 0
            r["梗"] = e["梗"]
            out.write(json.dumps(r, ensure_ascii=False) + "\n")
            out.flush()
            done[e["梗"]] = r
            if test_n or k % 50 == 0 or k == len(todo):
                sp = (time.time() - t0) / k
                print("[{}/{}] {} → {} {}  （约 {:.1f} 秒/条，剩余约 {:.0f} 分钟）".format(
                    k, len(todo), e["梗"], ",".join(r["用法"]) or "-", "/".join(r["英文对应"]),
                    sp, (len(todo) - k) * sp / 60))
    return done


# ---------------------------------------------------------------- 合并、导出、生成同义词
COLS = ["梗", "别名", "圈子", "来源", "能当回应用", "用法", "用法名称", "英文对应", "语气强度", "冒犯程度", "一句话释义", "原释义"]


def merge(entries, results, intents):
    name = {i["id"]: i["名称"] for i in intents}
    final = []
    for e in entries:
        r = results.get(e["梗"])
        if not r:
            continue
        row = dict(e)
        row.update({k: r[k] for k in ("能当回应用", "用法", "英文对应", "语气强度", "冒犯程度", "一句话释义")})
        row["用法名称"] = [name[u] for u in row["用法"]]
        final.append(row)
    valid = set(name)
    # 人工整理好的对照表（V圈黑话等）：直接采用，不看模型结果
    by_term = {r["梗"]: r for r in final}
    for cf in CURATED_FILES:
        if not os.path.exists(cf):
            continue
        with open(cf, encoding="utf-8-sig", newline="") as f:
            rows = list(csv.reader(f))[1:]
        for c in rows:
            if not c or not c[0].strip():
                continue
            c += [""] * 9
            fx = {"别名": c[1], "一句话释义": c[2][:40], "圈子": c[3], "用法": c[4], "能当回应用": "是",
                  "英文对应": c[5].replace("/", ","), "语气强度": c[6], "冒犯程度": c[7]}
            row = by_term.get(c[0].strip())
            if row is None:
                row = {"梗": c[0].strip(), "圈子": c[3] or "VTuber", "来源": "对照表", "释义": c[2]}
                final.append(row)
                by_term[row["梗"]] = row
            _apply_fix(row, fx, valid, name)
            row["来源"] = row.get("来源") if row.get("来源") not in (None, "") else "对照表"
    # 人工修正优先
    if os.path.exists(FIXES):
        fixed = {}
        with open(FIXES, encoding="utf-8-sig", newline="") as f:
            for row in csv.DictReader(f):
                if row.get("梗"):
                    fixed[row["梗"].strip()] = row
        for row in final:
            fx = fixed.pop(row["梗"], None)
            if fx:
                _apply_fix(row, fx, valid, name)
        for term, fx in fixed.items():   # 人工修正里新加的梗
            row = {"梗": term, "别名": [], "圈子": "自己", "来源": "自己", "释义": ""}
            _apply_fix(row, fx, valid, name)
            final.append(row)
    return final


def _apply_fix(row, fx, valid, name):
    split = lambda s: [x for x in re.split(r"[\s,，、/]+", s or "") if x]
    if fx.get("别名") is not None:
        row["别名"] = split(fx["别名"])
    row["用法"] = [u for u in split(fx.get("用法")) if u in valid][:3]
    row["用法名称"] = [name[u] for u in row["用法"]]
    row["能当回应用"] = str(fx.get("能当回应用", "")).strip().lower() in ("true", "1", "是", "y", "yes") and bool(row["用法"])
    row["英文对应"] = [x.strip() for x in re.split(r"[,，/]", fx.get("英文对应") or "") if x.strip()]
    for k, lo, hi in (("语气强度", 1, 3), ("冒犯程度", 0, 2)):
        try:
            row[k] = max(lo, min(hi, int(fx.get(k))))
        except Exception:
            row.setdefault(k, 1 if k == "语气强度" else 0)
    row["一句话释义"] = fx.get("一句话释义") or row.get("一句话释义", "")
    if fx.get("圈子"):
        row["圈子"] = fx["圈子"]


def export(final):
    with open(FINAL, "w", encoding="utf-8") as f:
        for r in final:
            f.write(json.dumps(r, ensure_ascii=False) + "\n")
    with open(REVIEW, "w", encoding="utf-8-sig", newline="") as f:
        w = csv.writer(f)
        w.writerow(COLS)
        # 能当回应用的排前面，方便先看
        for r in sorted(final, key=lambda x: (not x.get("能当回应用"), x.get("来源") != "自己")):
            w.writerow([r["梗"], " ".join(r.get("别名", [])), r.get("圈子", ""), r.get("来源", ""),
                        r.get("能当回应用"), " ".join(r.get("用法", [])), " ".join(r.get("用法名称", [])),
                        ", ".join(r.get("英文对应", [])), r.get("语气强度", ""), r.get("冒犯程度", ""),
                        r.get("一句话释义", ""), (r.get("释义") or "")[:120]])


EN_STOP = {"a", "an", "the", "of", "to", "in", "on", "at", "for", "and", "or", "it", "its", "is", "are", "be",
           "been", "have", "has", "should", "me", "my", "you", "i", "we", "so", "up", "go", "lets", "this", "that",
           "there", "real", "true", "w", "l", "gg", "jan", "sure", "okay", "buddy", "give", "were", "back", "over"}


def norm_word(w):
    w = re.sub(r"[\s\"'“”‘’「」《》（）()【】。，,！!？?~…·]", "", str(w)).lower()
    return w if 1 <= len(w) <= 12 else ""


def build_synonyms(final, intents):
    groups = {i["id"]: [] for i in intents}
    for i in intents:
        groups[i["id"]] += i["中文梗例"] + i["英文梗例"]
    for r in final:
        if not r.get("能当回应用") or not r.get("用法"):
            continue
        g = groups[r["用法"][0]]          # 只放进最主要的用法，避免一个词把好几组搅在一起
        g += [r["梗"]] + r.get("别名", [])
        for en in r.get("英文对应", []):
            if re.fullmatch(r"[A-Za-z0-9']+", en.strip()):
                g.append(en)
    # NMSL：单个 emoji 对应到组里已有的词
    p = os.path.join(RAW, "nmsl.json")
    if os.path.exists(p):
        nm = json.load(open(p, encoding="utf-8"))
        word2group = {}
        for gid, words in groups.items():
            for w in words:
                word2group.setdefault(norm_word(w), gid)
        for word, emo in nm.items():
            emo = emo.replace("\ufe0f", "")
            if len(emo) <= 2 and norm_word(word) in word2group:
                groups[word2group[norm_word(word)]].append(emo)
    name = {i["id"]: i["名称"] for i in intents}
    lines = ["# 自动生成，请不要手动修改（每次运行 build_meme_lexicon.py 都会覆盖）。",
             "# 想改：改 梗词库/人工修正.csv，或者改 用法分类表.json，然后重新运行。"]
    for gid, words in groups.items():
        seen, uniq = set(), []
        for w in words:
            w = norm_word(w)
            if w in EN_STOP:
                continue
            if w and w not in seen:
                seen.add(w)
                uniq.append(w)
        lines.append("# {} {}".format(gid, name[gid]))
        lines.append(" ".join(uniq))
    open(SYN_OUT, "w", encoding="utf-8").write("\n".join(lines) + "\n")
    return sum(len(set(v)) for v in groups.values())


def main():
    test_n = None
    if "--test" in sys.argv:
        i = sys.argv.index("--test")
        test_n = int(sys.argv[i + 1]) if i + 1 < len(sys.argv) else 30
    if not os.path.exists(INTENTS_FILE):
        print("找不到 用法分类表.json，请把它和本脚本放在同一个文件夹。")
        return
    intents = json.load(open(INTENTS_FILE, encoding="utf-8"))["用法"]
    os.makedirs(WORK, exist_ok=True)

    if "--skip-download" not in sys.argv:
        print("[1/4] 下载梗数据……")
        download()
    print("[2/4] 整理……")
    entries = parse_all()
    with open(ENTRIES, "w", encoding="utf-8") as f:
        for e in entries:
            f.write(json.dumps(e, ensure_ascii=False) + "\n")
    print("  共 {} 条（按来源：{}）".format(len(entries), ", ".join(
        "{} {}".format(s, sum(1 for e in entries if e["来源"] == s)) for s in sorted({e["来源"] for e in entries}))))

    if "--redo" in sys.argv and os.path.exists(LLM_OUT):
        os.remove(LLM_OUT)
        print("  已清空旧的归类结果，重新归类")
    results = {}
    if "--no-llm" in sys.argv:
        if os.path.exists(LLM_OUT):
            for line in open(LLM_OUT, encoding="utf-8"):
                try:
                    d = json.loads(line)
                    results[d["梗"]] = d
                except Exception:
                    pass
    else:
        print("[3/4] 本地模型归类……")
        results = classify(entries, intents, test_n)

    print("[4/4] 导出……")
    final = merge(entries, results, intents)
    export(final)
    n = build_synonyms(final, intents)
    usable = sum(1 for r in final if r.get("能当回应用"))
    print("\n完成：已归类 {} 条，其中能当回应用的 {} 条；同义词表共 {} 个词。".format(len(final), usable, n))
    print("抽查：用 Excel 打开 {}".format(REVIEW))
    print("改过的行另存为 {}（只留改过的行也行），再运行：python build_meme_lexicon.py --no-llm".format(FIXES))
    if "--auto" not in sys.argv:
        input("按 Enter 退出...")


if __name__ == "__main__":
    main()
