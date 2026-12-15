#!/usr/bin/env python3
"""The AppImage starts with the pinned runtime (scripts/desktop/appimage-tools.sh): the first bytes equal the
runtime file, except inside the ELF sections appimagetool fills (.digest_md5, .upd_info, .sha256_sig, .sig_key).
Usage: scripts/desktop/check-appimage-runtime.py <runtime> <AppImage>"""
import struct
import sys

FILLED = {b".digest_md5", b".upd_info", b".sha256_sig", b".sig_key"}


def filled_ranges(elf):
    shoff, = struct.unpack_from("<Q", elf, 0x28)
    shentsize, shnum, shstrndx = struct.unpack_from("<HHH", elf, 0x3A)
    def sh(i):
        return struct.unpack_from("<IIQQQQ", elf, shoff + i * shentsize)
    strtab = sh(shstrndx)[4]
    ranges = []
    for i in range(shnum):
        name, _, _, _, off, size = sh(i)
        if elf[strtab + name:elf.index(b"\0", strtab + name)] in FILLED:
            ranges.append((off, off + size))
    return ranges


runtime = open(sys.argv[1], "rb").read()
image = open(sys.argv[2], "rb").read(len(runtime))
assert runtime[:5] == b"\x7fELF\x02", "the runtime is no 64-bit ELF file"
ranges = filled_ranges(runtime)
outside = [i for i in range(len(runtime)) if runtime[i] != image[i] and not any(a <= i < b for a, b in ranges)]
if len(image) < len(runtime) or outside:
    sys.exit(f"AppImage runtime: not the pinned one ({len(outside)} bytes differ outside the filled sections)")
print(f"AppImage runtime: the pinned one ({len(runtime)} bytes, {len(ranges)} sections filled by appimagetool)")
