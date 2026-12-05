#!/usr/bin/env python3
"""从《古代汉语词典》第 2 版的 mdx 生成应用内置的 gudict.db。

数据源是 mdx 二进制包，得先用 mdict-utils 解包：

    pip install mdict-utils
    mdict -x "古代汉语词典2 (2014).mdx" -d ./gudict
    python tools/dictionary/build_gu_dict_db.py --source "./gudict/古代汉语词典2 (2014).mdx.txt"

解包出来的文本按「词头 / 正文 / </>」分段，一条记录里可能有多个 <top>，
每个 <top> 是一个读音。这里把一个读音拆成一条词条（万 mò / 万 wàn 各自成条），
检索键跟现汉词库保持一致：word_key + \u0001 + pinyin_key。

正文是自制的 HTML：<p n="❶"> 是义项，<p t="又"> 是又一项或引申，<span num="1">
是义项下的细分，<z> 是书证，<ci> 是词头/相关词表。入库时全部摊平成纯文本，
义项序号、【又】【引】这类标记直接写进正文——界面只按字符形态上色，不再解析 HTML。

繁体、异体写法（<yt>）和 @@@LINK= 重定向都写进 alias，查「萬」能落到「万」。

schema 与 build_zh_dict_db.py 完全一致：entry / alias / wordbook / def_gram。
def_gram 是释义反查倒排表（汉字二元组 → 词条 id），释义主干不含书证和词头表，
避免搜一个词时冒出一堆「书证里提过它」的词条。
"""
import argparse
import html
import os
import re
import sqlite3
import sys
import time
import unicodedata

ROOT = os.path.abspath(os.path.join(os.path.dirname(__file__), "..", ".."))
DEFAULT_OUT = os.path.join(
    ROOT, "app", "src", "main", "assets", "content", "chinese", "gudict.db"
)
DB_VERSION = 1
BATCH = 2000

CJK_RE = re.compile(r"[\u3400-\u4dbf\u4e00-\u9fff\uf900-\ufaff]")
SUPERS = "⁰¹²³⁴⁵⁶⁷⁸⁹"
SUPER_MAP = str.maketrans("0123456789", SUPERS)
TAG_RE = re.compile(r"<[^>]*>")
SPACE_RE = re.compile(r"[ \t\u00a0\u2009]+")


def strip_tags(fragment):
    return html.unescape(TAG_RE.sub("", fragment)).strip()


def pinyin_key(pinyin):
    """shuǐ、kuāng ráng → shui、kuangrang，供拼音前缀检索。"""
    text = pinyin.replace("ɡ", "g").replace("ü", "v").replace("Ü", "V")
    text = unicodedata.normalize("NFD", text)
    text = "".join(ch for ch in text if unicodedata.category(ch) != "Mn")
    return re.sub(r"[^a-zA-Z]", "", text).lower()


def title_key(word):
    """检索键：去掉用于区分同形词的角标与引号、空白。"""
    return "".join(
        ch
        for ch in word
        if ch not in SUPERS and not ch.isspace() and ch not in "“”‘’\"'"
    )


def cjk_bigrams(text):
    return sorted({
        text[i:i + 2]
        for i in range(len(text) - 1)
        if CJK_RE.match(text[i]) and CJK_RE.match(text[i + 1])
    })


def encode_ids(ids):
    """升序 id 列表 → delta-varint BLOB。"""
    out = bytearray()
    previous = 0
    for value in sorted(ids):
        delta = value - previous
        previous = value
        while True:
            chunk = delta & 0x7F
            delta >>= 7
            if delta:
                out.append(chunk | 0x80)
            else:
                out.append(chunk)
                break
    return bytes(out)


def attr_value(attrs, name):
    match = re.search(rf'\b{name}="([^"]*)"', attrs) or re.search(
        rf"\b{name}='([^']*)'", attrs
    )
    return match.group(1) if match else ""


def p_open(match):
    attrs = match.group(1)
    number = attr_value(attrs, "n")
    marker = attr_value(attrs, "t")
    if number:
        return "\n" + number + " "
    if marker:
        return "\n【" + marker + "】"
    return "\n"


def span_open(match):
    attrs = match.group(1)
    number = attr_value(attrs, "num")
    circled = attr_value(attrs, "n")
    marker = attr_value(attrs, "t")
    if number:
        return "\n" + number + ". "
    if circled:
        return "\n" + circled + " "
    if marker:
        return "\n【" + marker + "】"
    return "\n"


def ci_open(match):
    attrs = match.group(1)
    if attr_value(attrs, "X"):
        return "\n相关词："
    if attr_value(attrs, "Y"):
        return "\n关联词："
    return "\n词头："


def definition_text(fragment, main_only=False):
    """正文 HTML → 纯文本。[main_only] 去掉书证和词头表，只留释义主干。"""
    text = re.sub(r"<link[^>]*>", "", fragment)
    text = re.sub(r"<inf\b[^>]*>.*?</inf>", "", text, flags=re.S)
    if main_only:
        text = re.sub(r"<z\b[^>]*>.*?</z>", "", text, flags=re.S)
        text = re.sub(r"<ci\b[^>]*>.*?</ci>", "", text, flags=re.S)
    else:
        text = re.sub(r"<z\b[^>]*>(.*?)</z>", lambda m: "\n" + m.group(1) + "\n", text, flags=re.S)
        text = re.sub(r"<ci\b([^>]*)>(.*?)</ci>", ci_body, text, flags=re.S)
    text = re.sub(r"<p\b([^>]*)>", p_open, text)
    text = re.sub(r"</p>", "\n", text)
    text = re.sub(r"<span\b([^>]*)>", span_open, text)
    text = re.sub(r"</span>", "\n", text)
    text = re.sub(r"<br\s*/?>", "\n", text, flags=re.I)
    text = TAG_RE.sub("", text)
    text = html.unescape(text)

    lines = []
    for line in text.split("\n"):
        line = SPACE_RE.sub(" ", line).strip()
        if line:
            lines.append(line)
    return "\n".join(lines)


def ci_body(match):
    """<ci> 里的词条链接排成一行，用顿号隔开。"""
    inner = re.sub(r"</a>", "、", match.group(2))
    inner = strip_tags(inner).replace("､", "、")
    inner = re.sub(r"[、\s\u3000]+$", "", inner)
    return ci_open(match) + inner + "\n"


def headword_of(hw_html):
    """<hw> 里既有字头也有 <yt> 异体、<sup> 角标，字头只取前者。"""
    hw_html = re.sub(r"<yt\b[^>]*>.*?</yt>", "", hw_html, flags=re.S)
    hw_html = re.sub(
        r"<sup\b[^>]*>(.*?)</sup>",
        lambda m: m.group(1).translate(SUPER_MAP),
        hw_html,
        flags=re.S,
    )
    return SPACE_RE.sub("", strip_tags(hw_html))


def forms_of(hw_html):
    """<yt F> 是繁体，其余 <yt> 是异体；一个标签里可能用 ､ 隔开多个写法。"""
    traditional, variants = [], []
    for match in re.finditer(r"<yt\b([^>]*)>(.*?)</yt>", hw_html, flags=re.S):
        attrs, inner = match.group(1), match.group(2)
        value = strip_tags(inner).replace("､", "、")
        parts = [part.strip() for part in re.split(r"[、,，]", value) if part.strip()]
        if "F" in attrs.split():
            traditional.extend(parts)
        else:
            variants.extend(parts)
    return traditional, variants


def parse_pinyin(py_html):
    """主读音 + <oy> 里的又读/旧读。"""
    oy = re.search(r"<oy\b[^>]*>(.*?)</oy>", py_html, flags=re.S)
    alt = SPACE_RE.sub(" ", strip_tags(oy.group(1))).strip() if oy else ""
    main = re.sub(r"<oy\b[^>]*>.*?</oy>", "", py_html, flags=re.S)
    main = SPACE_RE.sub(" ", strip_tags(main)).strip()
    return main, alt


TOP_RE = re.compile(r"<top\b[^>]*>")


def stub_entries(headword, body):
    """正文只有「相关词」列表的条目（如「挣」→ 见「勒挣」），按一句话释义收进去，保住可检索性。"""
    word = strip_tags(headword)
    if not word:
        return []
    links = [
        strip_tags(match.group(1)).replace("～", word)
        for match in re.finditer(r"<a\b[^>]*>(.*?)</a>", body, flags=re.S)
    ]
    links = [link for link in dict.fromkeys(links) if link]
    if not links:
        return []
    definition = "见“" + "”“".join(links) + "”。"
    return [
        {
            "word": word,
            "word_key": title_key(word),
            "pinyin": "",
            "pinyin_key": "",
            "traditional": "",
            "variants": "",
            "definition": definition,
            "definition_main": definition,
            "source_headword": headword,
        }
    ]


def parse_record(headword, body):
    """一条 mdx 记录 → 若干词条 + 重定向。"""
    if body.lstrip().startswith("@@@LINK="):
        target = body.strip()[len("@@@LINK="):].strip()
        return [], (headword, target)

    entries = []
    tops = list(TOP_RE.finditer(body))
    if not tops:
        return stub_entries(headword, body), None

    for index, top in enumerate(tops):
        stop = tops[index + 1].start() if index + 1 < len(tops) else len(body)
        block = body[top.start():stop]
        close = block.find("</top>")
        if close < 0:
            continue
        header = block[:close]
        definition_html = block[close + len("</top>"):]

        hw = re.search(r"<hw\b[^>]*>(.*?)</hw>", header, flags=re.S)
        if not hw:
            continue
        word = headword_of(hw.group(1))
        if not word:
            continue

        py = re.search(r"<py\b[^>]*>(.*?)</py>", header, flags=re.S)
        pinyin, alternate = parse_pinyin(py.group(1) if py else "")
        display_pinyin = f"{pinyin}（{alternate}）" if alternate else pinyin

        definition = definition_text(definition_html)
        if not definition:
            continue
        main_text = definition_text(definition_html, main_only=True)

        traditional, variants = forms_of(hw.group(1))
        entries.append(
            {
                "word": word,
                "word_key": title_key(word),
                "pinyin": display_pinyin,
                "pinyin_key": pinyin_key(pinyin),
                "traditional": "、".join(dict.fromkeys(traditional)),
                "variants": "、".join(dict.fromkeys(variants)),
                "definition": definition,
                "definition_main": main_text,
                "source_headword": headword,
            }
        )
    return entries, None


def read_records(source):
    with open(source, encoding="utf-8") as handle:
        lines = handle.read().split("\n")

    index = 0
    while index < len(lines):
        headword = lines[index].strip()
        index += 1
        body_lines = []
        while index < len(lines) and lines[index].strip() != "</>":
            body_lines.append(lines[index].rstrip("\r"))
            index += 1
        index += 1
        if headword:
            yield headword, "\n".join(body_lines)


def build(source, out):
    started = time.time()
    records = list(read_records(source))
    if not records:
        print("没有解析到词条，检查 --source 是否指向解包后的 mdx 文本")
        return 1

    parsed = []
    redirects = []
    for headword, body in records:
        entries, redirect = parse_record(headword, body)
        parsed.extend(entries)
        if redirect:
            redirects.append(redirect)
    if not parsed:
        print("正文格式不认识，没有生成任何词条")
        return 1

    os.makedirs(os.path.dirname(os.path.abspath(out)), exist_ok=True)
    if os.path.exists(out):
        os.remove(out)

    conn = sqlite3.connect(out)
    cur = conn.cursor()
    cur.execute("PRAGMA journal_mode=OFF")
    cur.execute("PRAGMA synchronous=OFF")
    cur.execute("PRAGMA temp_store=MEMORY")
    cur.execute("""
        CREATE TABLE entry(
          id INTEGER PRIMARY KEY,
          key TEXT NOT NULL UNIQUE,
          word TEXT NOT NULL,
          word_key TEXT NOT NULL COLLATE NOCASE,
          pinyin TEXT NOT NULL DEFAULT '',
          pinyin_search TEXT NOT NULL DEFAULT '',
          traditional TEXT NOT NULL DEFAULT '',
          variants TEXT NOT NULL DEFAULT '',
          definition TEXT NOT NULL DEFAULT '',
          definition_main TEXT NOT NULL DEFAULT ''
        )
    """)
    cur.execute("""
        CREATE TABLE alias(
          name TEXT NOT NULL COLLATE NOCASE PRIMARY KEY,
          entry_id INTEGER NOT NULL
        )
    """)
    cur.execute("CREATE TABLE wordbook(key TEXT PRIMARY KEY, added_at INTEGER NOT NULL)")
    cur.execute("CREATE TABLE def_gram(gram TEXT PRIMARY KEY, ids BLOB NOT NULL) WITHOUT ROWID")

    used_keys = {}
    key_ids = {}
    gram_map = {}
    batch = []
    entry_id = 0
    for entry in parsed:
        base = entry["word_key"] + "\u0001" + entry["pinyin_key"]
        repeat = used_keys.get(base, 0) + 1
        used_keys[base] = repeat
        entry["key"] = base if repeat == 1 else f"{base}\u0001#{repeat}"
        entry_id += 1
        entry["id"] = entry_id
        key_ids.setdefault(entry["word_key"], []).append(entry_id)
        for gram in cjk_bigrams(entry["definition_main"]):
            gram_map.setdefault(gram, []).append(entry_id)
        batch.append((
            entry["key"],
            entry["word"],
            entry["word_key"],
            entry["pinyin"],
            entry["pinyin_key"],
            entry["traditional"],
            entry["variants"],
            entry["definition"],
            entry["definition_main"],
        ))
        if len(batch) >= BATCH:
            cur.executemany(
                "INSERT INTO entry(key,word,word_key,pinyin,pinyin_search,"
                "traditional,variants,definition,definition_main) VALUES(?,?,?,?,?,?,?,?,?)",
                batch,
            )
            batch.clear()
    if batch:
        cur.executemany(
            "INSERT INTO entry(key,word,word_key,pinyin,pinyin_search,"
            "traditional,variants,definition,definition_main) VALUES(?,?,?,?,?,?,?,?,?)",
            batch,
        )

    cur.executemany(
        "INSERT INTO def_gram(gram,ids) VALUES(?,?)",
        [(gram, encode_ids(ids)) for gram, ids in gram_map.items()],
    )

    aliases = {}

    # 重定向落到同形的哪一条：取释义最长的那条，多音字里通常就是主读音
    best_ids = {}
    best_length = {}
    for entry in parsed:
        length = len(entry["definition"])
        if length > best_length.get(entry["word_key"], -1):
            best_length[entry["word_key"]] = length
            best_ids[entry["word_key"]] = entry["id"]

    def add_alias(name, target_id):
        name = strip_tags(name).strip()
        if not name or name in aliases:
            return False
        aliases[name] = target_id
        return True

    for entry in parsed:
        for form in entry["traditional"].split("、") + entry["variants"].split("、"):
            if form and title_key(form) != entry["word_key"]:
                add_alias(title_key(form), entry["id"])
        headword = entry["source_headword"]
        if headword and title_key(headword) != entry["word_key"]:
            add_alias(title_key(headword), entry["id"])

    # @@@LINK= 可能指向另一条重定向，顺着跳几次再找不到就放弃
    redirect_map = {}
    for source_word, target in redirects:
        redirect_map.setdefault(title_key(source_word), title_key(target))
    resolved = 0
    for source_word, target in redirect_map.items():
        probe = target
        for _ in range(4):
            if probe in key_ids:
                if add_alias(source_word, best_ids[probe]):
                    resolved += 1
                break
            probe = redirect_map.get(probe, "")
            if not probe:
                break

    cur.executemany(
        "INSERT OR IGNORE INTO alias(name,entry_id) VALUES(?,?)",
        list(aliases.items()),
    )
    cur.execute("CREATE INDEX idx_entry_word_key ON entry(word_key)")
    cur.execute("CREATE INDEX idx_entry_pinyin ON entry(pinyin_search)")
    cur.execute(f"PRAGMA user_version = {DB_VERSION}")
    conn.commit()
    cur.execute("VACUUM")
    conn.commit()
    conn.close()

    size = os.path.getsize(out) / 1024 / 1024
    with_pinyin = sum(1 for e in parsed if e["pinyin"])
    with_forms = sum(1 for e in parsed if e["traditional"] or e["variants"])
    print(f"输出 {out}")
    print(f"收录 {len(parsed)} 条（来自 {len(records)} 条记录 / 繁体异体 {with_forms} 条 / 有拼音 {with_pinyin} 条）")
    print(f"别名 {len(aliases)} 条（重定向 {len(redirects)} 条，落地 {resolved} 条）")
    print(f"释义反查：{len(gram_map)} 个二元组 / {sum(len(ids) for ids in gram_map.values())} 条倒排记录")
    print(f"体积 {size:.1f} MB，用时 {time.time() - started:.1f}s")
    return 0


def main():
    parser = argparse.ArgumentParser(description="生成 SubjectToolbox 预置古汉语词库")
    parser.add_argument("--source", required=True, help="解包后的 mdx 文本路径")
    parser.add_argument("--output", default=DEFAULT_OUT, help="输出 gudict.db 路径")
    args = parser.parse_args()
    if not os.path.isfile(args.source):
        print(f"找不到数据文件: {args.source}")
        print("先用 `mdict -x 古代汉语词典2 (2014).mdx -d ./gudict` 解包，")
        print("再把 --source 指向解包出来的 .mdx.txt。")
        return 1
    return build(args.source, args.output)


if __name__ == "__main__":
    sys.exit(main())
