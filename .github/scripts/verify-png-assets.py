#!/usr/bin/env python3
"""Validate every shipped/generated PNG chunk CRC and square icon geometry."""
from pathlib import Path
import struct
import sys
import zlib

ROOT = Path(__file__).resolve().parents[2]
ICON_DIR = ROOT / "gemacast-mobile" / "src-tauri" / "icons"
PNG_FILES = [
    ICON_DIR / "32x32.png",
    ICON_DIR / "128x128.png",
    ICON_DIR / "128x128@2x.png",
    ICON_DIR / "icon.png",
]
ANDROID_RES = ROOT / "gemacast-mobile" / "src-tauri" / "gen" / "android" / "app" / "src" / "main" / "res"
ANDROID_PNG_FILES = sorted(ANDROID_RES.glob("mipmap-*/*.png"))
if len(ANDROID_PNG_FILES) != 15:
    raise SystemExit(
        f"Expected 15 Android launcher PNGs across five densities; found {len(ANDROID_PNG_FILES)}"
    )
PNG_FILES.extend(ANDROID_PNG_FILES)

failed = []
for path in PNG_FILES:
    if not path.is_file():
        failed.append(f"{path.relative_to(ROOT)}: missing")
        continue
    data = path.read_bytes()
    if data[:8] != b"\x89PNG\r\n\x1a\n":
        failed.append(f"{path.relative_to(ROOT)}: invalid PNG signature")
        continue
    offset = 8
    width = height = None
    saw_iend = False
    while offset + 12 <= len(data):
        length = struct.unpack(">I", data[offset:offset + 4])[0]
        chunk_type = data[offset + 4:offset + 8]
        end = offset + 12 + length
        if end > len(data):
            failed.append(f"{path.relative_to(ROOT)}: truncated {chunk_type!r} chunk")
            break
        chunk_data = data[offset + 8:offset + 8 + length]
        expected = struct.unpack(">I", data[offset + 8 + length:end])[0]
        actual = zlib.crc32(chunk_type + chunk_data) & 0xffffffff
        if expected != actual:
            failed.append(
                f"{path.relative_to(ROOT)}: {chunk_type.decode('ascii', 'replace')} CRC "
                f"expected {expected:08x}, calculated {actual:08x}"
            )
        if chunk_type == b"IHDR":
            width, height = struct.unpack(">II", chunk_data[:8])
        if chunk_type == b"IEND":
            saw_iend = True
            if end != len(data):
                failed.append(f"{path.relative_to(ROOT)}: trailing bytes after IEND")
            break
        offset = end
    if not saw_iend:
        failed.append(f"{path.relative_to(ROOT)}: missing IEND")
    if width is not None and height is not None and width != height:
        failed.append(f"{path.relative_to(ROOT)}: launcher icon is not square ({width}x{height})")
    if not failed or not any(str(path.relative_to(ROOT)) in item for item in failed):
        print(f"PASS {path.relative_to(ROOT)}: {width}x{height}, PNG CRCs valid")

if failed:
    print("\n".join(f"FAIL {item}" for item in failed), file=sys.stderr)
    sys.exit(1)
print("All generated launcher PNGs are square and CRC-valid.")
