#!/usr/bin/env python3
"""用 ECDICT 词库给解析好的词书补音标、词频与缺失释义，产出客户端要读的 vocab.json。

输入：
    build/parsed.json                       build_vocab.py 的产物
    app/src/main/assets/content/english/dict.db   预置英汉词库（只读）

输出：
    app/src/main/assets/content/english/vocab.json   词书（走内容热更新通道）
    build/enrich_report.txt                          未命中、释义差异、专有名词清单

释义以教材文档为准（贴合学生手里的课本），ECDICT 只负责三件事：
补音标、补文档里缺失的释义、给词频用于排序。两者释义差别大的词条单独列出来供人工校对，
脚本不擅自替换教材释义。

用法：
    python tools/vocab/enrich_vocab.py
"""

from __future__ import annotations

import argparse
import json
import re
import sqlite3
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
DEFAULT_PARSED = ROOT / "tools" / "vocab" / "build" / "parsed.json"
DEFAULT_DB = ROOT / "app" / "src" / "main" / "assets" / "content" / "english" / "dict.db"
DEFAULT_OUT = ROOT / "app" / "src" / "main" / "assets" / "content" / "english" / "vocab.json"
DEFAULT_REPORT = ROOT / "tools" / "vocab" / "build" / "enrich_report.txt"

BOOK_IDS = {
    "必修第一册": "b1",
    "必修第二册": "b2",
    "必修第三册": "b3",
    "选必修第一册": "s1",
    "选必修第二册": "s2",
    "选必修第三册": "s3",
    "选必修第四册": "s4",
}


def normalize(text: str) -> str:
    """比较释义时用的粗归一：去词性、去标点空白，只留中英文字符。"""
    text = re.sub(r"\b(n|v|vt|vi|adj|adv|prep|conj|pron|num|art|interj|aux|modal|abbr)\.", "", text, flags=re.I)
    return re.sub(r"[^\u4e00-\u9fffa-zA-Z]", "", text).lower()


def similarity(a: str, b: str) -> float:
    """字符级 Jaccard，够用来挑出「教材释义和词典释义差很多」的词。"""
    sa, sb = set(normalize(a)), set(normalize(b))
    if not sa or not sb:
        return 0.0
    return len(sa & sb) / len(sa | sb)


def load_dict(db_path: Path, words: list[str]) -> dict[str, dict]:
    conn = sqlite3.connect(f"file:{db_path.as_posix()}?mode=ro", uri=True)
    conn.row_factory = sqlite3.Row
    cur = conn.cursor()
    result: dict[str, dict] = {}
    for word in words:
        row = cur.execute(
            "SELECT word, phonetic, translation, tag, frq, bnc FROM entry WHERE word = ? COLLATE NOCASE",
            (word,),
        ).fetchone()
        if row:
            result[word.lower()] = dict(row)
    conn.close()
    return result


def main() -> int:
    parser = argparse.ArgumentParser(description="补全词书并生成 vocab.json")
    parser.add_argument("--parsed", default=str(DEFAULT_PARSED))
    parser.add_argument("--db", default=str(DEFAULT_DB))
    parser.add_argument("--out", default=str(DEFAULT_OUT))
    parser.add_argument("--report", default=str(DEFAULT_REPORT))
    args = parser.parse_args()

    parsed = json.loads(Path(args.parsed).read_text(encoding="utf-8"))
    entries = parsed["entries"]
    books = parsed["books"]

    lookup = load_dict(Path(args.db), [e["word"] for e in entries])

    # 词条索引：按首次出现的册 / 单元排序，学生从必修一 Welcome Unit 开始背
    order: dict[str, int] = {}
    unit_of: dict[str, str] = {}
    book_units: list[dict] = []
    for book in books:
        book_id = BOOK_IDS.get(book["name"], book["name"])
        units = []
        for index, unit in enumerate(book["units"], start=1):
            unit_id = f"{book_id}u{index}"
            words = []
            for word in unit["words"]:
                key = word.lower()
                if key not in order:
                    order[key] = len(order)
                    unit_of[key] = unit_id
                words.append(order[key])
            units.append({"id": unit_id, "name": unit["name"], "words": words})
        book_units.append({"id": book_id, "name": book["name"], "units": units})

    words_payload = []
    missing_phonetic = []
    missing_entry = []
    filled = []
    divergent = []
    for entry in entries:
        key = entry["word"].lower()
        if key not in order:
            continue  # 解析出来但没挂到任何单元上的词（理论上没有）
        dict_row = lookup.get(key)
        senses = [{"pos": s["pos"], "m": s["meaning"]} for s in entry["senses"]]

        if dict_row is None:
            missing_entry.append(entry["word"])
        else:
            if not senses and dict_row["translation"]:
                # 文档里没写释义的词（consist / subscribe / water pump）用词典补
                translation = dict_row["translation"].replace("\\n", "；").strip()
                senses = [{"pos": "", "m": translation}]
                filled.append(entry["word"])

        phonetic = (dict_row or {}).get("phonetic", "") or ""
        if not phonetic:
            missing_phonetic.append(entry["word"])

        primary = senses[0]["m"] if senses else ""
        if dict_row and dict_row["translation"] and primary:
            score = similarity(primary, dict_row["translation"])
            if score < 0.25:
                divergent.append((entry["word"], primary, dict_row["translation"].replace("\\n", "；"), score))

        words_payload.append(
            {
                "w": entry["word"],
                "p": phonetic,
                "s": senses,
                "m": primary,
                "f": (dict_row or {}).get("frq", 0) or 0,
                "u": unit_of[key],
                "x": 1 if entry["proper"] else 0,
            }
        )

    words_payload.sort(key=lambda item: order[item["w"].lower()])
    payload = {
        "schema": 1,
        "title": "人教版高中英语（2019 年版）必修 + 选择性必修 共 7 册",
        "source": "教材单词表（用户提供）+ ECDICT 音标与词频",
        "books": book_units,
        "words": words_payload,
    }
    out_path = Path(args.out)
    out_path.parent.mkdir(parents=True, exist_ok=True)
    out_path.write_text(json.dumps(payload, ensure_ascii=False, separators=(",", ":")), encoding="utf-8")

    proper = [w["w"] for w in words_payload if w["x"]]
    lines = [
        f"词条：{len(words_payload)}",
        f"体积：{out_path.stat().st_size / 1024:.0f} KB",
        f"词典未命中：{len(missing_entry)}",
        f"缺音标：{len(missing_phonetic)}",
        f"用词典补释义：{len(filled)} → {', '.join(filled)}",
        f"专有名词（默认不进背诵队列）：{len(proper)}",
        f"教材释义与词典差异大（需人工确认）：{len(divergent)}",
        "",
        "--- 词典未命中 ---",
        *[f"  {w}" for w in missing_entry],
        "",
        "--- 缺音标 ---",
        *[f"  {w}" for w in missing_phonetic[:120]],
        "",
        "--- 释义差异大 ---",
        *[f"  {w}｜教材：{a[:40]}｜词典：{b[:40]}｜{s:.2f}" for w, a, b, s in divergent[:200]],
        "",
        "--- 专有名词 ---",
        *[f"  {w}" for w in proper],
    ]
    Path(args.report).write_text("\n".join(lines) + "\n", encoding="utf-8")
    print("\n".join(lines[:8]))
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
