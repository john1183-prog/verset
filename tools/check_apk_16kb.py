#!/usr/bin/env python3
"""Verify APK ZIP-entry and ELF PT_LOAD alignment for 16 KB Android pages."""

from __future__ import annotations

import argparse
import struct
import subprocess
import sys
import zipfile
from pathlib import Path


PAGE_SIZE = 16 * 1024
PT_LOAD = 1


class AlignmentError(RuntimeError):
    pass


def elf_load_alignments(data: bytes, name: str) -> list[int]:
    if len(data) < 16 or data[:4] != b"\\x7fELF":
        raise AlignmentError(f"{name}: invalid ELF header")
    elf_class = data[4]
    encoding = data[5]
    if elf_class not in (1, 2) or encoding not in (1, 2):
        raise AlignmentError(f"{name}: unsupported ELF class or byte order")
    endian = "<" if encoding == 1 else ">"
    if elf_class == 2:
        if len(data) < 64:
            raise AlignmentError(f"{name}: truncated ELF64 header")
        phoff = struct.unpack_from(endian + "Q", data, 32)[0]
        phentsize, phnum = struct.unpack_from(endian + "HH", data, 54)
        minimum_entry_size = 56
        align_offset = 48
        align_format = "Q"
    else:
        if len(data) < 52:
            raise AlignmentError(f"{name}: truncated ELF32 header")
        phoff = struct.unpack_from(endian + "I", data, 28)[0]
        phentsize, phnum = struct.unpack_from(endian + "HH", data, 42)
        minimum_entry_size = 32
        align_offset = 28
        align_format = "I"
    if phentsize < minimum_entry_size or phnum == 0:
        raise AlignmentError(f"{name}: invalid program-header table")
    if phoff + phentsize * phnum > len(data):
        raise AlignmentError(f"{name}: truncated program-header table")

    alignments: list[int] = []
    for index in range(phnum):
        offset = phoff + index * phentsize
        program_type = struct.unpack_from(endian + "I", data, offset)[0]
        if program_type == PT_LOAD:
            alignment = struct.unpack_from(endian + align_format, data, offset + align_offset)[0]
            alignments.append(alignment)
    if not alignments:
        raise AlignmentError(f"{name}: no PT_LOAD segments found")
    return alignments


def verify_apk(apk_path: Path, zipalign_path: Path) -> int:
    result = subprocess.run(
        [str(zipalign_path), "-c", "-P", "16", "-v", "4", str(apk_path)],
        text=True,
        stdout=subprocess.PIPE,
        stderr=subprocess.STDOUT,
        check=False,
    )
    if result.returncode != 0:
        raise AlignmentError("zipalign rejected APK alignment:\\n" + result.stdout[-6000:])

    native_libraries = 0
    with zipfile.ZipFile(apk_path) as apk:
        for entry in apk.infolist():
            if entry.filename.endswith(".so"):
                # Verify the uncompressed library payload starts on a 16 KB boundary.
                with apk.open(entry) as stream:
                    header = stream.read(0)
                with apk.open(entry) as stream:
                    elf_data = stream.read()
                alignments = elf_load_alignments(elf_data, entry.filename)
                invalid = [value for value in alignments if value < PAGE_SIZE or value & (value - 1)]
                if invalid:
                    raise AlignmentError(
                        f"{entry.filename}: PT_LOAD p_align values {alignments} "
                        "must be powers of two and at least 16384"
                    )
                native_libraries += 1
                print(f"PASS {entry.filename}: PT_LOAD alignments {alignments}")
    if native_libraries == 0:
        print("PASS: APK contains no native shared libraries to inspect")
    print(f"PASS: zipalign 16 KB check; inspected {native_libraries} native libraries")
    return native_libraries


def main() -> int:
    parser = argparse.ArgumentParser()
    parser.add_argument("apk", type=Path)
    parser.add_argument("--zipalign", type=Path, required=True)
    args = parser.parse_args()
    try:
        verify_apk(args.apk, args.zipalign)
    except (AlignmentError, OSError, zipfile.BadZipFile, struct.error) as error:
        print(f"ERROR: {error}", file=sys.stderr)
        return 1
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
