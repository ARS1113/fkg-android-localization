"""Add the plugin DEX and align uncompressed APK entries before signing."""

import argparse
from copy import copy
from pathlib import Path
import struct
from zipfile import ZipFile, ZipInfo, ZIP_DEFLATED, ZIP_STORED


def alignment(entry):
    if entry.compress_type != ZIP_STORED or entry.is_dir():
        return 1
    return 16384 if entry.filename.startswith("lib/") and entry.filename.endswith(".so") else 4


def write_entry(output, entry, data):
    entry = copy(entry)
    entry.extra = b""
    boundary = alignment(entry)
    if boundary > 1:
        name_length = len(entry.filename.encode("utf-8"))
        offset = output.fp.tell() + 30 + name_length
        if offset % boundary:
            padding = -(offset + 6) % boundary
            entry.extra = struct.pack("<HHH", 0xD935, padding + 2, boundary) + bytes(padding)
    output.writestr(entry, data)


def package(rebuilt, plugin_dex, result):
    with ZipFile(rebuilt) as source, ZipFile(result, "w") as output:
        if "classes3.dex" in source.namelist():
            raise ValueError("The base APK already contains classes3.dex")
        for entry in source.infolist():
            if entry.filename in {"META-INF/MANIFEST.MF", "META-INF/CERT.SF", "META-INF/CERT.RSA"}:
                continue
            write_entry(output, entry, source.read(entry))
        plugin = ZipInfo("classes3.dex")
        plugin.compress_type = ZIP_DEFLATED
        write_entry(output, plugin, plugin_dex.read_bytes())


def verify_alignment(path):
    with ZipFile(path) as apk, path.open("rb") as data:
        for entry in apk.infolist():
            boundary = alignment(entry)
            if boundary <= 1:
                continue
            data.seek(entry.header_offset + 26)
            name_length, extra_length = struct.unpack("<HH", data.read(4))
            offset = entry.header_offset + 30 + name_length + extra_length
            if offset % boundary:
                raise ValueError(f"{entry.filename} requires {boundary}-byte alignment")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("rebuilt", type=Path)
    parser.add_argument("plugin_dex", type=Path)
    parser.add_argument("result", type=Path)
    args = parser.parse_args()
    package(args.rebuilt, args.plugin_dex, args.result)
    verify_alignment(args.result)
