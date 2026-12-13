#!/usr/bin/env python3
"""把人教版 7 册单词表的纯文本解析成结构化词书。

输入是 Word 导出的纯文本（tools/vocab/build/raw_doc.txt，由 tencent-docx 从
《高中英语人教版新教材单词表汇总(共7册).doc》导出），输出：

    build/parsed.json   词书（册 → 单元 → 词条）
    build/parsed.csv    便于人工校对的扁平表
    build/report.txt    解析质量报告（异常行、合并行、无释义词条）

文档是从 PDF 整理来的，格式有几处坑，解析器按下面的规则兜住：

1. 册标题写法不统一（必修第一册 / 选必修第一册），单元标题大小写也不统一（Unit 1 / unit 1）。
2. 续行有两种：带缩进的（`        vt.交换…`）和缩进丢失的（`vt. 打折`、`研究院;学会`）。
3. 选必修第二册 Unit 5 有两行把几十个词条挤在一行里（`technique n.技能leaflet n.散页印刷品…`），
   要按「英文段 / 中文段」交替切分。
4. 释义里的英文注释（`( BrE CV)`、`（美国）`、`( pl. geniuses)`）不能当成新词条。
5. 词性可能不在段尾（`quit vi.&vt. (quit,quit)`、`slap vt. n.`），要先找最左边的词性。
6. 少量 OCR 错字与跨行词条用 FIXUPS / MERGES 定点修正（原文精确匹配，与行号无关）。

用法：
    python tools/vocab/build_vocab.py --raw tools/vocab/build/raw_doc.txt --out tools/vocab/build
"""

from __future__ import annotations

import argparse
import csv
import json
import re
from pathlib import Path

BOOK_RE = re.compile(r"^(必修|选必修|选择性必修)(第[一二三四五六七八九十]+)册$")
UNIT_RE = re.compile(r"^(welcome\s+unit|unit\s*\d+|starter\s+unit)$", re.I)

# 词性缩写。长写法排在前面，否则 `vt` 会被 `v` 抢先匹配。允许组合写法：vt.&vi. / vi./vt. / adj. & n.
POS_TOKEN = r"(?:vt|vi|adj|adv|prep|conj|pron|num|art|interj|aux|modal|link-v|phr|abbr|n|v)"
# 带点的写法一律认可；不带点的只认不会和普通单词混淆的那几个
#（`art`、`phr`、`link-v` 无点时可能是短语里的普通词，如 fine art美术），且只认段尾位置
POS_SAFE = r"(?:vt|vi|adj|adv|prep|conj|pron|num|interj|aux|modal|abbr|n|v)"
POS_SEQ = rf"{POS_TOKEN}\.?(?:\s*[&/]+\s*{POS_TOKEN}\.?)*"
POS_DOTTED = rf"{POS_TOKEN}\.(?:\s*[&/]+\s*{POS_SEQ})?"
POS_LOOSE = rf"{POS_SAFE}\.?(?:\s*[&/]+\s*{POS_SAFE}\.?)*"
POS_GROUP = rf"(?:{POS_DOTTED}|{POS_LOOSE})"
POS_ONLY_RE = re.compile(rf"^{POS_GROUP}$", re.I)
# 词性不在段尾时只认带点的写法，并且后面必须是空白、括号、标点或等号
POS_ANYWHERE_RE = re.compile(
    rf"^(?P<word>.*?)\s+(?P<pos>{POS_DOTTED})(?=[\s（(\[；;，,、=]|$)(?P<rest>.*)$", re.I
)
POS_TAIL_RE = re.compile(rf"^(?P<word>.+?)\s+(?P<pos>{POS_GROUP})$", re.I)
# 段首就是词性、后面跟括号注释：n. (pl. Swiss) / vi.&vt. （formal）
POS_HEAD_RE = re.compile(rf"^(?P<pos>{POS_GROUP})\s*(?P<rest>[\(\[（].*)$", re.I)

# 释义里的缩写：不是词性，也不是新词条（pl. 复数、etc. 等等、sb/sth 某人某物）
PSEUDO_POS = {
    "pl", "pl.", "etc", "etc.", "sb", "sth", "sb.", "sth.", "sbs", "sths",
    "us", "uk", "bre", "esp", "esp.", "vs", "vs.",
}
LATIN = r"A-Za-z\u00c0-\u024f"
WORD_CHARS = rf"{LATIN}0-9'’‘\-\./&…()（）\[\]"
CLEAN_WORD_RE = re.compile(rf"^[{LATIN}(（\[][{WORD_CHARS}]*(?:\s+[{WORD_CHARS}]+)*$")
BRACKET_HEADS = "([（【"

# 英文段：单词 / 短语，允许连字符、撇号、点、&、/、= 与内部空格；括号块用占位符顶上。
# 续接的词允许以 & / = 开头，否则 `vt. & vi.` 会被 & 断开
EN_RE = re.compile(
    rf"[{LATIN}\x00][{LATIN}0-9'’‘\-\.&/=…\x00]*"
    rf"(?:[ ]+[{LATIN}&/=\x00][{LATIN}0-9'’‘\-\.&/=…\x00]*)*"
)
PHONETIC_RE = re.compile(r"\s*/([^/]{1,30})/")
NOTE_RE = re.compile(r"\[[^\]]*\]")
BRACKET_BLOCK_RE = re.compile(r"\([^)]*\)|（[^）]*）|\[[^\]]*\]")

OPEN_BRACKETS = {"(": (")", "]"), "[": ("]", ")"), "（": ("）",), "【": ("】",)}
ZH_RE = re.compile(r"[\u4e00-\u9fff]")

# 定点修正：文档里的 OCR 错字。键是原文片段，值是修正后的片段。
FIXUPS: list[tuple[str, str]] = [
    ("at work有某种影响:在T作", "at work 有某种影响；在工作"),
    ("Chiang Mai 清迈l泰国城市)", "Chiang Mai 清迈（泰国城市）"),
    ("vi. & vr.参加运动;领导运动", "vi. & vt. 参加运动；领导运动"),
    ("pray vi. & vr.企盼;祈祷", "pray vi. & vt. 企盼；祈祷"),
    ("vt. & vi.l broadcast, broadcast/broadcasted )", "vt. & vi. ( broadcast, broadcast/broadcasted )"),
    ("dinner n.就餐者", "diner n.就餐者"),
    ("submit  L&vi.", "submit vt. & vi."),
    ("astronaut n..", "astronaut n."),
]

# 跨行词条：Word 里被拆成两三行，合并成一行再解析。
MERGES: list[tuple[tuple[str, ...], str]] = [
    (
        ("moustache", "[especially US mustache]", " n. 上唇的胡子;髭"),
        "moustache [especially US mustache] n. 上唇的胡子；髭",
    ),
    (
        ("aquarium", "n.( pl. aquariums or aquaria /-ria/ )", "水族馆;水族玻璃槽;养鱼缸"),
        "aquarium n. ( pl. aquariums or aquaria /-ria/ ) 水族馆；水族玻璃槽；养鱼缸",
    ),
    (
        ("overcome   vt", "( overcame, overcome)克服;解决;战胜"),
        "overcome vt. ( overcame, overcome ) 克服；解决；战胜",
    ),
    (
        ("Tadpoles  Searching for", "Mother《小蝌蚪找妈妈》"),
        "Tadpoles Searching for Mother《小蝌蚪找妈妈》",
    ),
]


def apply_fixups(lines: list[str]) -> tuple[list[str], int, int]:
    """先合并跨行词条，再做片段替换。返回（新行列表，合并数，替换数）。"""
    merged: list[str] = []
    index = 0
    merge_hits = 0
    while index < len(lines):
        hit = False
        for pattern, replacement in MERGES:
            if tuple(lines[index : index + len(pattern)]) == pattern:
                merged.append(replacement)
                index += len(pattern)
                merge_hits += 1
                hit = True
                break
        if not hit:
            merged.append(lines[index])
            index += 1

    replaced = 0
    result = []
    for line in merged:
        new_line = line
        for old, new in FIXUPS:
            if old in new_line:
                new_line = new_line.replace(old, new)
                replaced += 1
        result.append(new_line)
    return result, merge_hits, replaced


class Segmenter:
    """把一行切成 (kind, text) 序列，kind 为 EN / ZH。

    括号块先换成占位符（括号里的英文注释不算词条的一部分），行内 `/音标/` 也先摘出来，
    否则 `bend /bend/ vt.` 会被斜杠切成好几段。
    """

    def __init__(self, line: str):
        self.placeholders: list[str] = []
        self.phonetic = ""
        text = self._mask_brackets(line)
        match = PHONETIC_RE.search(text)
        if match:
            self.phonetic = match.group(1).strip()
            text = text[: match.start()] + text[match.end() :]
        self.text = text

    def _mask_brackets(self, line: str) -> str:
        out: list[str] = []
        i, n = 0, len(line)
        while i < n:
            ch = line[i]
            if ch in OPEN_BRACKETS:
                closes = OPEN_BRACKETS[ch]
                j = -1
                for close in closes:
                    k = line.find(close, i + 1)
                    if k != -1 and (j == -1 or k < j):
                        j = k
                block = line[i:] if j == -1 else line[i : j + 1]
                i = n if j == -1 else j + 1
                # 含中文的括号块算释义（\x01），纯英文注释算词条的一部分（\x00）
                marker = "\x01" if ZH_RE.search(block) else "\x00"
                out.append(f"{marker}{len(self.placeholders)}{marker}")
                self.placeholders.append(block)
                continue
            out.append(ch)
            i += 1
        return "".join(out)

    def segments(self) -> list[tuple[str, str]]:
        text = self.text
        result: list[tuple[str, str]] = []
        pos = 0
        for match in EN_RE.finditer(text):
            if match.start() > pos:
                chunk = text[pos : match.start()]
                if chunk.strip():
                    result.append(("ZH", self._restore(chunk)))
            result.append(("EN", self._restore(match.group())))
            pos = match.end()
        if pos < len(text):
            chunk = text[pos:]
            if chunk.strip():
                result.append(("ZH", self._restore(chunk)))
        return result

    def _restore(self, chunk: str) -> str:
        def repl(m: re.Match[str]) -> str:
            return self.placeholders[int(m.group(1))]

        chunk = re.sub(r"[\x00\x01](\d+)[\x00\x01]", repl, chunk)
        return chunk.strip()


class Entry:
    __slots__ = ("word", "phonetic", "senses", "books", "units", "proper", "line")

    def __init__(self, word: str, line: int):
        self.word = word
        self.phonetic = ""
        self.senses: list[dict[str, str]] = []
        self.books: list[str] = []
        self.units: list[str] = []
        self.proper = False
        self.line = line

    def add_sense(self, pos: str, meaning: str) -> None:
        meaning = meaning.strip()
        if not meaning:
            return
        for sense in self.senses:
            if sense["pos"] == pos and sense["meaning"] == meaning:
                return
        self.senses.append({"pos": pos, "meaning": meaning})

    def plain(self) -> str:
        """给词卡与选择题用的单行释义。"""
        parts = []
        for sense in self.senses:
            pos = sense["pos"].strip()
            parts.append(f"{pos} {sense['meaning']}".strip())
        return " / ".join(parts)


def clean_meaning(text: str) -> str:
    """统一标点：半角冒号/逗号转全角分号；括号里的英文注释保持原样。"""
    parts = BRACKET_BLOCK_RE.split(text)
    blocks = BRACKET_BLOCK_RE.findall(text)
    out = []
    for index, part in enumerate(parts):
        part = part.replace("：", "；").replace(":", "；").replace(",", "；").replace("，", "；")
        out.append(part)
        if index < len(blocks):
            out.append(blocks[index])
    return re.sub(r"\s+", " ", "".join(out)).strip(" ；;、")


def join_word(word: str, extra: str) -> str:
    """把并入单词的片段拼回去：`no matter where` + `,` + `who`。"""
    if not extra:
        return word
    if extra[0].isalnum():
        return f"{word} {extra}".strip()
    return f"{word}{extra}"


def split_word_pos(text: str) -> tuple[str, str, str]:
    """从一个英文段里拆出 单词 / 词性 / 词性之后的注释。

    先找最左边的带点词性（`slap vt. n.` 的词性是 vt.，不是 n.），再退到段尾的词性
    （`choke vi&vt` 这种无点写法只在段尾认），都要求单词本身干净；找不到就整段当单词。
    """
    anywhere = POS_ANYWHERE_RE.match(text)
    if anywhere:
        word = anywhere.group("word").strip()
        if word and CLEAN_WORD_RE.match(word):
            return word, anywhere.group("pos").strip(), anywhere.group("rest").strip()
    tail = POS_TAIL_RE.match(text)
    if tail:
        word = tail.group("word").strip()
        if word and CLEAN_WORD_RE.match(word):
            return word, tail.group("pos").strip(), ""
    return text.strip(), "", ""


def extract_notes(word: str) -> tuple[str, str]:
    """方括号注释（`[especially US mustache]`）不是单词的一部分。"""
    notes = NOTE_RE.findall(word)
    if not notes:
        return word, ""
    cleaned = NOTE_RE.sub(" ", word)
    return re.sub(r"\s+", " ", cleaned).strip(), " ".join(notes)


def extract_phonetic(word: str) -> tuple[str, str]:
    """文档里极个别词条带 `/音标/`（如 bend /bend/）。"""
    phonetic = ""
    while True:
        match = PHONETIC_RE.search(word)
        if not match:
            break
        if not phonetic:
            phonetic = match.group(1).strip()
        word = (word[: match.start()] + word[match.end() :]).strip()
    return word, phonetic


def is_new_entry(text: str, prev_kind: str | None, prev_text: str) -> bool:
    """非行首的英文段是否开启新词条。

    合并行里「中文释义后面紧跟下一个单词」才算新词条；像 `[pl.]目录`、`=Internet`、
    `where,who, what, etc.` 这种是上一个词条的一部分。
    """
    if prev_kind != "ZH" or not ZH_RE.search(prev_text):
        return False  # 前面只有标点，单词或释义还没结束
    if text[0] in BRACKET_HEADS:
        return False  # 括号开头的英文段是注释
    if text.lower() in PSEUDO_POS:
        return False
    word, _, _ = split_word_pos(text)
    return bool(CLEAN_WORD_RE.match(extract_notes(word)[0]))


def looks_proper(word: str, meaning: str) -> bool:
    """人名、地名、书名等专有名词：单词首字母大写且释义是中文名。"""
    if not word or not word[0].isupper():
        return False
    if re.search(r"(国家名|城市|人名|地名|音乐剧|宣言|剧|舞)", meaning):
        return True
    return " " in word and not re.search(r"[a-z]{3,}\s+[a-z]", word)


def parse(raw_lines: list[str]) -> tuple[list[dict], dict[str, Entry], dict]:
    books: list[dict] = []
    entries: dict[str, Entry] = {}
    report = {
        "unknown_lines": [],
        "merged_lines": [],
        "no_meaning": [],
        "folded_into_meaning": [],
        "fixups": 0,
        "merges": 0,
    }

    lines, merge_hits, fixup_hits = apply_fixups(raw_lines)
    report["merges"] = merge_hits
    report["fixups"] = fixup_hits

    book = None
    unit = None
    current: Entry | None = None
    pending_positions: list[str] = []
    pending_note = ""

    def new_book(name: str) -> None:
        nonlocal book, unit
        book = {"name": name, "units": []}
        books.append(book)
        unit = None

    def new_unit(name: str) -> None:
        nonlocal unit
        if book is None:
            new_book("未标注册次")
        unit = {"name": name, "words": []}
        book["units"].append(unit)

    def attach(entry: Entry) -> None:
        if book and book["name"] not in entry.books:
            entry.books.append(book["name"])
        unit_name = f"{book['name']} {unit['name']}" if book and unit else ""
        if unit_name and unit_name not in entry.units:
            entry.units.append(unit_name)

    def take_note(text: str) -> str:
        nonlocal pending_note
        if pending_note:
            # `n.=Internet` 这种等号开头的注释直接当释义前缀
            note = pending_note.lstrip("= ").strip()
            text = f"{note} {text}".strip()
            pending_note = ""
        return text

    for index, raw in enumerate(lines):
        stripped = raw.strip()
        if not stripped:
            continue
        if BOOK_RE.match(stripped):
            new_book(stripped)
            current = None
            pending_positions = []
            pending_note = ""
            continue
        if UNIT_RE.match(stripped):
            new_unit(stripped)
            current = None
            pending_positions = []
            pending_note = ""
            continue

        segmenter = Segmenter(stripped)
        segments = segmenter.segments()
        if not segments:
            continue

        created_here = 0
        prev_kind: str | None = None
        prev_text = ""
        for position, (kind, text) in enumerate(segments):
            if kind == "EN":
                if POS_ONLY_RE.match(text):
                    # 纯词性段：vt. / adj. 之类，归属上一词条
                    pending_positions.append(text)
                    prev_kind, prev_text = kind, text
                    continue
                head = POS_HEAD_RE.match(text)
                if head:
                    # 词性段后面带括号注释：n. (pl. Swiss)
                    pending_positions.append(head.group("pos").strip())
                    pending_note = head.group("rest").strip() or pending_note
                    prev_kind, prev_text = kind, text
                    continue

                word, pos, rest = split_word_pos(text)
                if not word or POS_ONLY_RE.match(word):
                    pending_positions.append(pos or word)
                    pending_note = rest or pending_note
                    prev_kind, prev_text = kind, text
                    continue

                if position == 0 or is_new_entry(text, prev_kind, prev_text):
                    word, note = extract_notes(word)
                    word, phonetic = extract_phonetic(word)
                    pending_note = " ".join(x for x in (note, rest) if x)
                    pending_positions = [pos] if pos else []
                    if rest and POS_ONLY_RE.match(rest):
                        # slap vt. n.：第二个词性排队等下一段释义
                        pending_positions.append(rest)
                        pending_note = note
                    extra_meaning = ""
                    if "=" in word:
                        # 「bean curd=tofu 豆腐」：等号后面的同义写法算释义
                        head, _, tail_text = word.partition("=")
                        word = head.strip()
                        extra_meaning = tail_text.strip()
                    key = word.lower()
                    entry = entries.get(key)
                    if entry is None:
                        entry = Entry(word, index)
                        entries[key] = entry
                    if phonetic and not entry.phonetic:
                        entry.phonetic = phonetic
                    if segmenter.phonetic and not entry.phonetic:
                        entry.phonetic = segmenter.phonetic
                    current = entry
                    attach(entry)
                    if unit is not None and word not in unit["words"]:
                        unit["words"].append(word)
                    if extra_meaning:
                        entry.add_sense("", clean_meaning(extra_meaning))
                    created_here += 1
                elif current is None:
                    report["unknown_lines"].append((index, stripped))
                elif pending_positions or current.senses:
                    text = take_note(text)
                    if pending_positions:
                        current.add_sense(pending_positions.pop(0), clean_meaning(text))
                    else:
                        last = current.senses[-1]
                        last["meaning"] = clean_meaning(last["meaning"] + text)
                    report["folded_into_meaning"].append((index, text))
                else:
                    current.word = join_word(current.word, text)
            else:
                if current is None:
                    report["unknown_lines"].append((index, stripped))
                    prev_kind, prev_text = kind, text
                    continue
                if not ZH_RE.search(text) and not pending_positions and not current.senses:
                    # 只有标点：单词还没结束（no matter where,who, what, etc.）
                    current.word = join_word(current.word, text)
                else:
                    text = take_note(text)
                    if pending_positions:
                        pos = pending_positions.pop(0)
                        if pending_positions:
                            # attack n. vi.&vt. 打算…：一段释义对应多个词性，合并显示
                            pos = " & ".join([pos, *pending_positions])
                            pending_positions = []
                        current.add_sense(pos, clean_meaning(text))
                    elif current.senses:
                        # 同一词条被拆到下一行的释义，续在最后一个义项后面
                        last = current.senses[-1]
                        last["meaning"] = clean_meaning(last["meaning"] + "；" + text)
                    else:
                        current.add_sense("", clean_meaning(text))
            prev_kind, prev_text = kind, text

        if created_here > 1:
            report["merged_lines"].append((index, stripped, created_here))

    for entry in entries.values():
        if not entry.senses:
            report["no_meaning"].append((entry.line, entry.word))
        else:
            entry.proper = looks_proper(entry.word, entry.senses[0]["meaning"])

    # 单元清单里记的是创建时的单词，后面被 join_word 续写过（range from… to…），
    # 这里统一换成最终写法
    for b in books:
        for u in b["units"]:
            u["words"] = [entries[w.lower()].word for w in u["words"] if w.lower() in entries]

    return books, entries, report


def main() -> int:
    parser = argparse.ArgumentParser(description="解析人教版单词表")
    parser.add_argument("--raw", default="tools/vocab/build/raw_doc.txt")
    parser.add_argument("--out", default="tools/vocab/build")
    args = parser.parse_args()

    raw_path = Path(args.raw)
    out_dir = Path(args.out)
    out_dir.mkdir(parents=True, exist_ok=True)

    raw_lines = raw_path.read_text(encoding="utf-8").split("\n")
    books, entries, report = parse(raw_lines)

    payload = {
        "books": books,
        "entries": [
            {
                "word": e.word,
                "phonetic": e.phonetic,
                "senses": e.senses,
                "plain": e.plain(),
                "books": e.books,
                "units": e.units,
                "proper": e.proper,
            }
            for e in sorted(entries.values(), key=lambda x: x.word.lower())
        ],
    }
    (out_dir / "parsed.json").write_text(
        json.dumps(payload, ensure_ascii=False, indent=1), encoding="utf-8"
    )

    with (out_dir / "parsed.csv").open("w", encoding="utf-8-sig", newline="") as handle:
        writer = csv.writer(handle)
        writer.writerow(["word", "phonetic", "plain", "books", "units", "proper", "senses"])
        for e in sorted(entries.values(), key=lambda x: x.word.lower()):
            writer.writerow(
                [
                    e.word,
                    e.phonetic,
                    e.plain(),
                    " | ".join(e.books),
                    " | ".join(e.units),
                    "1" if e.proper else "",
                    " || ".join(f"{s['pos']} {s['meaning']}".strip() for s in e.senses),
                ]
            )

    lines = [
        f"词条总数：{len(entries)}",
        f"册数：{len(books)}",
        f"定点修正：合并 {report['merges']} 处 / 替换 {report['fixups']} 处",
        "",
        "各册词数：",
    ]
    for b in books:
        count = sum(len(u["words"]) for u in b["units"])
        lines.append(f"  {b['name']}：{len(b['units'])} 单元 / {count} 词")
    lines += [
        "",
        f"合并行（拆出多个词条）：{len(report['merged_lines'])}",
        f"并入释义的英文片段：{len(report['folded_into_meaning'])}",
        f"无法归属的行：{len(report['unknown_lines'])}",
        f"无释义词条：{len(report['no_meaning'])}",
        f"专有名词：{sum(1 for e in entries.values() if e.proper)}",
        "",
        "--- 合并行 ---",
    ]
    for index, text, count in report["merged_lines"]:
        lines.append(f"  {index:5d} → {count} 词：{text[:90]}")
    lines.append("")
    lines.append("--- 无法归属 ---")
    for index, text in report["unknown_lines"][:80]:
        lines.append(f"  {index:5d} {text[:90]}")
    lines.append("")
    lines.append("--- 并入释义的英文片段 ---")
    for index, text in report["folded_into_meaning"][:80]:
        lines.append(f"  {index:5d} {text[:60]}")
    lines.append("")
    lines.append("--- 无释义词条 ---")
    for index, word in report["no_meaning"][:80]:
        lines.append(f"  {index:5d} {word}")

    (out_dir / "report.txt").write_text("\n".join(lines) + "\n", encoding="utf-8")
    print("\n".join(lines[:22]))
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
