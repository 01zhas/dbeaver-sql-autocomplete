#!/usr/bin/env python3
"""Regenerate the curated StarRocks 3.5.8 function signatures."""
import argparse
import ast
import hashlib
from pathlib import Path
from urllib.request import urlopen

COMMIT = "88ffb18f41ea9069bf3ca7a5895bbaa6f49dedc1"
SOURCE = f"https://raw.githubusercontent.com/StarRocks/starrocks/{COMMIT}/gensrc/script/functions.py"
SHA256 = "c8f7084712f0682364ea930d32623264ce2dffb162a6d81c85f82374f6d00bb2"
SELECTED = {
    "abs", "ceil", "cosine_similarity", "get_json_bool", "get_json_double", "get_json_int",
    "get_json_object", "get_json_string", "json_array", "json_length", "json_object", "json_query",
    "md5", "parse_json", "pi", "round", "sha2",
}
OUT = Path(__file__).resolve().parents[1] / "resources/dev/sqlghost/knowledge/starrocks-3.5.8.tsv"


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--source", type=Path, help="Use a local copy of the pinned upstream file")
    args = parser.parse_args()
    if args.source:
        source = args.source.read_bytes()
    else:
        with urlopen(SOURCE, timeout=20) as response:
            source = response.read()
    if hashlib.sha256(source).hexdigest() != SHA256:
        raise ValueError("StarRocks upstream functions.py checksum changed")
    tree = ast.parse(source)
    functions = next(node.value for node in tree.body if isinstance(node, ast.Assign)
                     and any(isinstance(target, ast.Name) and target.id == "vectorized_functions"
                             for target in node.targets))
    rows = set()
    for node in functions.elts:
        if not isinstance(node, ast.List) or len(node.elts) < 6:
            continue
        identifier, name, _, _, return_type, arguments = map(ast.literal_eval, node.elts[:6])
        if name in SELECTED:
            rows.add((name, str(identifier), ",".join(arguments), return_type))
    if {row[0] for row in rows} != SELECTED:
        raise ValueError("Missing selected functions in the pinned StarRocks catalog")
    header = [
        "# databaseProduct=StarRocks", "# sourceVersion=3.5.8", f"# sourceCommit={COMMIT}",
        f"# sourceUrl={SOURCE}", "# license=Apache-2.0", f"# checksum=sha256:{SHA256}",
        "# generatedAt=2026-11-28", "# Copyright 2021-present StarRocks, Inc. All rights reserved.",
        "# Extracted signature facts. The Apache-2.0 license is bundled in licenses/.",
    ]
    OUT.parent.mkdir(exist_ok=True, parents=True)
    OUT.write_text("\n".join(header + ["\t".join(row) for row in sorted(rows)]) + "\n", encoding="utf-8")


if __name__ == "__main__":
    main()
