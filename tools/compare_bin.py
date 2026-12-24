#!/usr/bin/env python3
"""So sanh hai file .bin mat dong ho byte-by-byte.

Dung de doi chieu file Gen2WatchfaceStudio (Kotlin) sinh ra voi file
Compiler.exe sinh ra cho cung mot anh nen. Muc tieu: giong 100%.

Cach dung:
    python tools/compare_bin.py file_kotlin.bin file_compiler.bin
    python tools/compare_bin.py a.bin b.bin --context 16 --max-groups 50

Thoat voi ma 0 neu hai file giong het, 1 neu khac, 2 neu loi tham so/doc file.
"""

import argparse
import sys


def group_diffs(a: bytes, b: bytes, max_groups: int):
    """Gom cac vi tri byte khac nhau thanh tung cum lien tiep."""
    groups = []
    n = max(len(a), len(b))
    start = None
    for i in range(n):
        ba = a[i] if i < len(a) else None
        bb = b[i] if i < len(b) else None
        if ba != bb:
            if start is None:
                start = i
        elif start is not None:
            groups.append((start, i - 1))
            start = None
            if len(groups) >= max_groups:
                return groups, True
    if start is not None:
        groups.append((start, n - 1))
    return groups, False


def hexdump(data: bytes, start: int, end: int, context: int) -> str:
    lo = max(0, start - context)
    hi = min(len(data), end + 1 + context)
    if lo >= hi:
        return "    (ngoai pham vi file)"
    lines = []
    for off in range(lo, hi, 16):
        chunk = data[off:off + 16]
        hexs = " ".join(f"{c:02x}" for c in chunk)
        text = "".join(chr(c) if 32 <= c < 127 else "." for c in chunk)
        lines.append(f"    {off:08x}  {hexs:<47}  {text}")
    return "\n".join(lines)


def main() -> int:
    ap = argparse.ArgumentParser(description="So sanh hai file .bin byte-by-byte")
    ap.add_argument("file_a", help="file thu nhat (vd: Kotlin sinh ra)")
    ap.add_argument("file_b", help="file thu hai (vd: Compiler.exe sinh ra)")
    ap.add_argument("--context", type=int, default=16,
                    help="so byte ngu canh quanh moi cum khac nhau (mac dinh 16)")
    ap.add_argument("--max-groups", type=int, default=50,
                    help="so cum khac nhau toi da in ra (mac dinh 50)")
    args = ap.parse_args()

    try:
        with open(args.file_a, "rb") as f:
            a = f.read()
        with open(args.file_b, "rb") as f:
            b = f.read()
    except OSError as e:
        print(f"Loi doc file: {e}", file=sys.stderr)
        return 2

    print(f"A: {args.file_a} ({len(a)} byte)")
    print(f"B: {args.file_b} ({len(b)} byte)")
    if len(a) != len(b):
        print(f"Kich thuoc khac nhau: A - B = {len(a) - len(b)} byte")

    if a == b:
        print("KET QUA: hai file GIONG HET nhau.")
        return 0

    groups, truncated = group_diffs(a, b, args.max_groups)
    diff_bytes = sum(1 for i in range(max(len(a), len(b)))
                     if (a[i] if i < len(a) else None) != (b[i] if i < len(b) else None))
    print(f"KET QUA: KHAC nhau o {diff_bytes} byte, "
          f"{len(groups)}{'+' if truncated else ''} cum"
          f"{' (da cat bot)' if truncated else ''}.")

    for idx, (start, end) in enumerate(groups, 1):
        print(f"\nCum {idx}: offset 0x{start:x}..0x{end:x} ({end - start + 1} byte)")
        print("  A:")
        print(hexdump(a, start, end, args.context))
        print("  B:")
        print(hexdump(b, start, end, args.context))

    return 1


if __name__ == "__main__":
    sys.exit(main())
