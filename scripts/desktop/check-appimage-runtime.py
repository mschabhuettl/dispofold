#!/usr/bin/env python3
"""The AppImage starts with the pinned runtime (scripts/desktop/appimage-tools.sh): the first bytes equal the
runtime file, except inside the ELF sections appimagetool fills. Of these only .digest_md5 may be set: no update
information (.upd_info) and no signature (.sha256_sig, .sig_key), which the release does not use, so these stay zero.
Usage: scripts/desktop/check-appimage-runtime.py <runtime> <AppImage>"""
import struct
import sys

FILLED = {b".digest_md5", b".upd_info", b".sha256_sig", b".sig_key"}
ZERO = FILLED - {b".digest_md5"}


def filled_ranges(elf):
    shoff, = struct.unpack_from("<Q", elf, 0x28)
    shentsize, shnum, shstrndx = struct.unpack_from("<HHH", elf, 0x3A)
    def sh(i):
        return struct.unpack_from("<IIQQQQ", elf, shoff + i * shentsize)
    strtab = sh(shstrndx)[4]
    ranges = {}
    for i in range(shnum):
        name, _, _, _, off, size = sh(i)
        section = elf[strtab + name:elf.index(b"\0", strtab + name)]
        if section in FILLED:
            ranges[section] = (off, off + size)
    return ranges


runtime = open(sys.argv[1], "rb").read()
image = open(sys.argv[2], "rb").read(len(runtime))
if runtime[:5] != b"\x7fELF\x02":
    sys.exit("AppImage runtime: the pinned runtime file is no 64-bit ELF file")
if len(image) < len(runtime):
    sys.exit(f"AppImage runtime: the AppImage ({len(image)} bytes) is shorter than the runtime ({len(runtime)} bytes)")
ranges = filled_ranges(runtime)
if set(ranges) != FILLED:
    sys.exit(f"AppImage runtime: sections missing in the runtime: {sorted(s.decode() for s in FILLED - set(ranges))}")
outside = [i for i in range(len(runtime))
           if runtime[i] != image[i] and not any(a <= i < b for a, b in ranges.values())]
if outside:
    sys.exit(f"AppImage runtime: not the pinned one ({len(outside)} bytes differ outside the filled sections)")
for section in sorted(ZERO):
    a, b = ranges[section]
    if any(image[a:b]):
        sys.exit(f"AppImage runtime: {section.decode()} is set, it must stay empty (no update information, no signature)")
print(f"AppImage runtime: the pinned one ({len(runtime)} bytes; only .digest_md5 filled by appimagetool)")
