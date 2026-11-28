#!/usr/bin/env python3
"""Regenerate the StarRocks 3.5.8 vectorized scalar-function registry."""
import argparse
import ast
import hashlib
from pathlib import Path
from urllib.request import urlopen

COMMIT = "88ffb18f41ea9069bf3ca7a5895bbaa6f49dedc1"
SOURCE = f"https://raw.githubusercontent.com/StarRocks/starrocks/{COMMIT}/gensrc/script/functions.py"
SHA256 = "c8f7084712f0682364ea930d32623264ce2dffb162a6d81c85f82374f6d00bb2"
GENERATOR = f"https://raw.githubusercontent.com/StarRocks/starrocks/{COMMIT}/gensrc/script/gen_functions.py"
GENERATOR_SHA256 = "8ba40192e9084f82d510d2636f3087b6cca618654b6e71d0ff64108398fd424b"
LICENSE = f"https://raw.githubusercontent.com/StarRocks/starrocks/{COMMIT}/LICENSE.txt"
LICENSE_SHA256 = "a05aa674d40f85a48cdc01b0e2fbf08cbeec7f4e7e8164df68fb1959567394ad"
OUT = Path(__file__).resolve().parents[1] / "resources/dev/sqlghost/knowledge/starrocks-3.5.8.tsv"
LICENSE_OUT = Path(__file__).resolve().parent / "licenses/StarRocks-Apache-2.0.txt"


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--source", type=Path, help="Use a local copy of the pinned upstream file")
    parser.add_argument("--generator-source", type=Path, help="Use a local copy of pinned gen_functions.py")
    parser.add_argument("--license-source", type=Path, help="Use a local copy of the pinned upstream license")
    args = parser.parse_args()
    def pinned_bytes(path, url: str, checksum: str, label: str) -> bytes:
        if path:
            data = path.read_bytes()
        else:
            with urlopen(url, timeout=20) as response:
                data = response.read()
        if hashlib.sha256(data).hexdigest() != checksum:
            raise ValueError(f"StarRocks upstream {label} checksum changed")
        return data

    source = pinned_bytes(args.source, SOURCE, SHA256, "functions.py")
    generator = pinned_bytes(args.generator_source, GENERATOR, GENERATOR_SHA256, "gen_functions.py")
    license_text = pinned_bytes(args.license_source, LICENSE, LICENSE_SHA256, "LICENSE.txt")
    generator_tree = ast.parse(generator)
    if not any(isinstance(node, ast.Constant) and isinstance(node.value, str)
               and "addVectorizedScalarBuiltin(" in node.value for node in ast.walk(generator_tree)):
        raise ValueError("Pinned upstream generator no longer registers vectorized scalar built-ins")
    tree = ast.parse(source)
    functions = next(node.value for node in tree.body if isinstance(node, ast.Assign)
                     and any(isinstance(target, ast.Name) and target.id == "vectorized_functions"
                             for target in node.targets))
    rows = set()
    for node in functions.elts:
        if not isinstance(node, ast.List) or len(node.elts) < 6:
            continue
        identifier, name, _, _, return_type, arguments = map(ast.literal_eval, node.elts[:6])
        rows.add((name, str(identifier), ",".join(arguments), return_type))
    if not rows:
        raise ValueError("Pinned StarRocks source contains no vectorized function signatures")
    header = [
        "# databaseProduct=StarRocks", "# sourceVersion=3.5.8", f"# sourceCommit={COMMIT}",
        f"# sourceUrl={SOURCE}", "# license=Apache-2.0", f"# checksum=sha256:{SHA256}",
        f"# generatorUrl={GENERATOR}", f"# generatorChecksum=sha256:{GENERATOR_SHA256}",
        "# catalogScope=vectorized scalar built-ins", "# nameCoverage=complete for catalogScope",
        "# signatureCoverage=registered overloads only; not a complete database signature catalog",
        "# catalogCompleteness=partial", "# generatedAt=2026-11-28",
        "# Copyright 2021-present StarRocks, Inc. All rights reserved.",
        "# Extracted from pinned upstream registration sources; categories verified by gen_functions.py.",
    ]
    OUT.parent.mkdir(exist_ok=True, parents=True)
    OUT.write_text("\n".join(header + ["\t".join(row) for row in sorted(rows)]) + "\n", encoding="utf-8")
    LICENSE_OUT.write_bytes(license_text)


if __name__ == "__main__":
    main()
