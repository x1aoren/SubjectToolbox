#!/usr/bin/env python3
"""生成 assets/content/manifest.json（内容清单 v2）。

手工维护清单已经被证明会失真：1.1.0 的清单里 7 个数据集有 4 个 bytes 是 0，
剩下 3 个和实际文件差了 3～7 倍。这个脚本改成从磁盘实测：

    bytes   = 文件真实大小
    sha256  = 文件真实哈希（客户端拿它判断「哪些文件变了」）
    kind    = json / html / sqlite，决定客户端要不要走自动更新通道

用法：
    python tools/content/gen_manifest.py            # 只刷新 bytes/sha256，版本号不变
    python tools/content/gen_manifest.py --bump     # 顺带把 contentVersion +1
    python tools/content/gen_manifest.py --version 12

约定：contentVersion 是单调递增的整数，只能变大；日期放在 versionName 里仅作展示。
"""

from __future__ import annotations

import argparse
import hashlib
import json
import sys
from datetime import datetime, timedelta, timezone
from pathlib import Path

# 仓库根目录：tools/content/gen_manifest.py → 上两级
ROOT = Path(__file__).resolve().parents[2]
ASSETS = ROOT / "app" / "src" / "main" / "assets"
CONTENT = ASSETS / "content"
MANIFEST = CONTENT / "manifest.json"

CST = timezone(timedelta(hours=8))

# (id, 相对 content/ 的路径, kind, 是否随清单生成)
# 顺序即「关于页」与后台内容页的展示顺序；新增内容在这里补一行。
DATASETS: list[tuple[str, str, str]] = [
    ("chinese.poetry", "chinese/poems.json", "json"),
    ("chinese.dict", "chinese/zhdict.db", "sqlite"),
    ("chinese.classical-dict", "chinese/gudict.db", "sqlite"),
    ("english.dict", "english/dict.db", "sqlite"),
    ("english.grammar", "english/grammar.json", "json"),
    ("english.vocab", "english/vocab.json", "json"),
    ("chemistry.equation", "chemistry/equations.json", "json"),
    ("chemistry.elements", "chemistry/elements.json", "json"),
    ("formula.standard", "formula/formulas.json", "json"),
    ("biology.diagram.cell-division", "biology/cell-division.html", "html"),
]

# 公式页、地球运动页、WeduLab 交互页都是整目录：入口 HTML 用相对路径引脚本、样式与纹理，
# 少一个文件就白屏，所以整目录逐文件登记，客户端按文件增量更新。
HTML_DIRS: list[tuple[str, str]] = [
    ("formula.page", "formula"),
    ("geography.page", "geography/earth-motion"),
    # WeduLab 交互图共用一套运行时，入口页留在各自学科目录下
    ("wedulab.page", "wedulab"),
    ("biology.page", "biology/cell"),
    ("biology.page", "biology/atp"),
    ("biology.page", "biology/dna"),
    ("biology.page", "biology/stem"),
    ("biology.page", "biology/stomach"),
    ("geography.page", "geography/atmos"),
    ("geography.page", "geography/contour"),
    ("geography.page", "geography/river"),
    ("geography.page", "geography/drift"),
    ("geography.page", "geography/ocean"),
]


def sha256_of(path: Path) -> str:
    digest = hashlib.sha256()
    with path.open("rb") as handle:
        for chunk in iter(lambda: handle.read(1024 * 1024), b""):
            digest.update(chunk)
    return digest.hexdigest()


def kind_of_path(relative: str) -> str:
    """按扩展名定 kind，与后台 `server/content-domain.ts` 的 guessKind 保持一致。

    1.2.0 之前这里一律写 `"html"`，于是 woff2 / webp / bin 也被登记成 html：
    后台的「内容类型」列全错，按类型筛选与发布都不可靠。现在四类对齐三端：
    json / html / sqlite 之外一律 `asset`（客户端只对 sqlite 走「不进自动通道」，
    其余 kind 都能下载，所以改成 asset 不改变更新行为）。
    """
    lowered = relative.lower()
    if lowered.endswith(".json"):
        return "json"
    if lowered.endswith(".db"):
        return "sqlite"
    if lowered.endswith(".html") or lowered.endswith(".htm"):
        return "html"
    return "asset"


def collect() -> list[dict]:
    entries: list[dict] = []
    claimed: set[str] = set()
    for dataset_id, relative, kind in DATASETS:
        path = CONTENT / relative
        if not path.is_file():
            print(f"  ! 跳过缺失文件：{relative}", file=sys.stderr)
            continue
        claimed.add(relative)
        entries.append(
            {
                "id": dataset_id,
                "path": f"content/{relative}",
                "bytes": path.stat().st_size,
                "sha256": sha256_of(path),
                "kind": kind,
            }
        )

    for prefix, directory in HTML_DIRS:
        base = CONTENT / directory
        if not base.is_dir():
            continue
        for path in sorted(p for p in base.rglob("*") if p.is_file()):
            relative = path.relative_to(CONTENT).as_posix()
            # 已在 DATASETS 里登记过的（formulas.json）和许可文件不重复收录
            if relative in claimed or path.name.upper().startswith("LICENSE"):
                continue
            entries.append(
                {
                    "id": f"{prefix}.{relative.replace('/', '.')}",
                    "path": f"content/{relative}",
                    "bytes": path.stat().st_size,
                    "sha256": sha256_of(path),
                    "kind": kind_of_path(relative),
                }
            )
    return entries


def main() -> int:
    parser = argparse.ArgumentParser(description="生成内容清单")
    parser.add_argument("--bump", action="store_true", help="contentVersion +1")
    parser.add_argument("--version", type=int, default=None, help="直接指定 contentVersion")
    parser.add_argument("--min-app-version-code", type=int, default=None)
    args = parser.parse_args()

    previous = {}
    if MANIFEST.is_file():
        previous = json.loads(MANIFEST.read_text(encoding="utf-8"))

    version = int(previous.get("contentVersion", 1))
    if args.version is not None:
        version = args.version
    elif args.bump:
        version += 1

    min_code = args.min_app_version_code
    if min_code is None:
        min_code = int(previous.get("minAppVersionCode", 3))

    entries = collect()
    # 版本号沿用上次清单里同名数据集的编号，只有内容真变了才 +1
    previous_versions = {item["id"]: int(item.get("version", 1)) for item in previous.get("datasets", [])}
    for entry in entries:
        entry["version"] = previous_versions.get(entry["id"], 1)

    manifest = {
        "schema": 2,
        "contentVersion": version,
        "versionName": datetime.now(CST).strftime("%Y.%m.%d"),
        "minAppVersionCode": min_code,
        "builtAt": datetime.now(CST).replace(microsecond=0).isoformat(),
        "notes": previous.get("notes", "内置内容基线，云端发布新版本后会被覆盖层替换"),
        "datasets": sorted(entries, key=lambda item: item["path"]),
    }
    MANIFEST.write_text(
        json.dumps(manifest, ensure_ascii=False, indent=2) + "\n", encoding="utf-8"
    )

    total = sum(item["bytes"] for item in entries)
    print(f"manifest 已生成：contentVersion={version} · {len(entries)} 个文件 · {total / 1024 / 1024:.2f} MB")
    for item in manifest["datasets"]:
        print(f"  {item['kind']:<6} {item['bytes']:>10,}  {item['path']}")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
