#!/usr/bin/env python3
"""v10.27: Stop Llzf.c() from replacing menu rows with the permanently disabled
'Loading downloads state…' placeholder (0x7f14071f, Lavjj.i = true).

Usage: v1027_offline_placeholder.py <classes4 smali root>

Llzf.a() continues to run asynchronously so real download state resolves when available;
only the sticky disabled placeholder in Llzf.c() is turned into an empty Lamzp (no-op).
"""
import re
import sys
from pathlib import Path


def patch_lzf(p: Path) -> bool:
    s = p.read_text(encoding="utf-8")
    m = re.search(
        r"(\.method public final c\(Lavje;\)Lamzp;\n\s*\.registers \d+\n)(.*?)(\n\.end method)",
        s,
        re.DOTALL,
    )
    if not m:
        raise SystemExit(f"Llzf.c(Lavje;)Lamzp; not found in {p}")
    body = m.group(2)
    if "0x7f14071f" not in body:
        return False  # already patched
    replacement = (
        "\n    sget p1, Lamzp;->d:I\n\n"
        "    sget-object p1, Landy;->a:Lamzp;\n\n"
        "    return-object p1"
    )
    s = s[: m.start(2)] + replacement + s[m.end(2) :]
    p.write_text(s, encoding="utf-8")
    return True


def main() -> None:
    if len(sys.argv) != 2:
        raise SystemExit("usage: v1027_offline_placeholder.py <classes4 smali root>")
    lzf = Path(sys.argv[1]) / "lzf.smali"
    if not lzf.is_file():
        raise SystemExit(f"missing {lzf}")
    changed = patch_lzf(lzf)
    print("patched Llzf.c()" if changed else "Llzf.c() already patched")


if __name__ == "__main__":
    main()
