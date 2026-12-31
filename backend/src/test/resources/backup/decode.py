#!/usr/bin/env python3
"""Reads a Dispofold backup (.dfsicherung, format dispofold/backup version 1 to 3) without Dispofold's code, from the
description in docs/datenformat.md ("Vollsicherung") alone: only the Python standard library, AES-256-GCM written out here.
Usage: decode.py <file>, the password on standard input; writes the decrypted content to standard output.
Used by the backend tests only. An aid to show the format can be read without Dispofold, not a conforming reader:
it refuses much of what Dispofold refuses (the tests check some of it), but not all, and it holds the whole file
and its content in memory."""
import hashlib
import json
import struct
import sys
import unicodedata
import zipfile
import zlib

# --- AES (FIPS 197), encryption only, as GCM needs ---
SBOX = []
def _sbox():
    p = q = 1
    box = [0] * 256
    while True:
        p = p ^ ((p << 1) & 0xFF) ^ (0x1B if p & 0x80 else 0)
        q ^= q << 1
        q ^= q << 2
        q ^= q << 4
        q &= 0xFF
        if q & 0x80:
            q ^= 0x09
        x = q ^ ((q << 1 | q >> 7) & 0xFF) ^ ((q << 2 | q >> 6) & 0xFF) ^ ((q << 3 | q >> 5) & 0xFF) \
            ^ ((q << 4 | q >> 4) & 0xFF)
        box[p] = x ^ 0x63
        if p == 1:
            break
    box[0] = 0x63
    return box
SBOX = _sbox()

def _xtime(a):
    return ((a << 1) ^ 0x1B) & 0xFF if a & 0x80 else a << 1

def expand_key(key):
    words = [list(key[i:i + 4]) for i in range(0, 32, 4)]
    rcon = 1
    for i in range(8, 60):
        t = list(words[i - 1])
        if i % 8 == 0:
            t = [SBOX[b] for b in t[1:] + t[:1]]
            t[0] ^= rcon
            rcon = _xtime(rcon)
        elif i % 8 == 4:
            t = [SBOX[b] for b in t]
        words.append([a ^ b for a, b in zip(words[i - 8], t)])
    return [sum(words[4 * r:4 * r + 4], []) for r in range(15)]

def encrypt_block(keys, block):
    s = [b ^ k for b, k in zip(block, keys[0])]
    for r in range(1, 15):
        s = [SBOX[b] for b in s]
        s = [s[(i + 4 * (i % 4)) % 16] for i in range(16)]  # shift rows (column-major state)
        if r != 14:
            m = []
            for c in range(4):
                a = s[4 * c:4 * c + 4]
                t = a[0] ^ a[1] ^ a[2] ^ a[3]
                m += [a[i] ^ t ^ _xtime(a[i] ^ a[(i + 1) % 4]) for i in range(4)]
            s = m
        s = [b ^ k for b, k in zip(s, keys[r])]
    return bytes(s)

# --- GCM (NIST SP 800-38D) with a 96-bit nonce ---
def _gmul(x, y):
    r = 0xE1 << 120
    z = 0
    for i in range(127, -1, -1):
        if (y >> i) & 1:
            z ^= x
        x = (x >> 1) ^ r if x & 1 else x >> 1
    return z

def gcm_open(keys, nonce, ciphertext, tag, aad):
    h = int.from_bytes(encrypt_block(keys, bytes(16)), 'big')
    def ghash(data, acc):
        for i in range(0, len(data), 16):
            acc = _gmul(acc ^ int.from_bytes(data[i:i + 16].ljust(16, b'\0'), 'big'), h)
        return acc
    acc = ghash(aad, 0)
    acc = ghash(ciphertext, acc)
    acc = _gmul(acc ^ ((len(aad) * 8) << 64 | len(ciphertext) * 8), h)
    j0 = nonce + b'\0\0\0\1'
    expected = (acc ^ int.from_bytes(encrypt_block(keys, j0), 'big')).to_bytes(16, 'big')
    if expected != tag:
        raise ValueError('tag')
    out = bytearray()
    counter = 2
    for i in range(0, len(ciphertext), 16):
        ks = encrypt_block(keys, nonce + struct.pack('>I', counter))
        out += bytes(a ^ b for a, b in zip(ciphertext[i:i + 16], ks))
        counter += 1
    return bytes(out)

def refuse(case):
    sys.stderr.write('refused: ' + case + '\n')
    sys.exit(2)

def main():
    # the password exactly as given: its UTF-8 bytes in NFC, nothing stripped. The format means NFC of Unicode 15.0;
    # Python's own version may differ, which changes nothing for the characters Unicode 15.0 assigns (Dispofold
    # takes no other in a new password)
    password = unicodedata.normalize('NFC', sys.stdin.buffer.read().decode('utf-8')).encode('utf-8')
    with zipfile.ZipFile(sys.argv[1]) as z:
        if [i.filename for i in z.infolist()] != ['manifest.json', 'payload.bin']:
            refuse('entries')
        raw = z.read('manifest.json')
        payload = z.read('payload.bin')
    manifest = json.loads(raw)
    assert manifest['format'] == 'dispofold/backup' and manifest['version'] in (1, 2, 3)
    kdf, cipher = manifest['kdf'], manifest['cipher']
    assert kdf['name'] == 'PBKDF2-HMAC-SHA256' and cipher['name'] == 'AES-256-GCM'
    if not 600000 <= kdf['iterations'] <= 2000000 or cipher['blockSize'] != 1048576:
        refuse('iterations')
    import base64
    import hmac
    master = hashlib.pbkdf2_hmac('sha256', password, base64.b64decode(kdf['salt'], validate=True),
                                 kdf['iterations'], 32)
    key = hmac.new(master, b'dispofold/backup 1 encryption', 'sha256').digest()
    check_key = hmac.new(master, b'dispofold/backup 1 check key', 'sha256').digest()
    check = hmac.new(check_key, b'dispofold/backup 1 password check', 'sha256').digest()
    if not hmac.compare_digest(check, base64.b64decode(kdf['check'], validate=True)):
        refuse('password')
    keys = expand_key(key)
    prefix = base64.b64decode(cipher['noncePrefix'], validate=True)
    block = cipher['blockSize']
    digest = hashlib.sha256(raw).digest()
    # every block but the last is full (blockSize + 16 bytes); the last holds at least its tag
    rest = len(payload) % (block + 16)
    if not payload or 0 < rest < 16:
        refuse('block')
    plain = bytearray()
    offset = 0
    counter = 0
    while True:
        chunk = payload[offset:offset + block + 16]
        offset += len(chunk)
        last = offset == len(payload)
        aad = digest + struct.pack('>I', counter) + (b'\1' if last else b'\0')
        plain += gcm_open(keys, prefix + struct.pack('>I', counter), chunk[:-16], chunk[-16:], aad)
        counter += 1
        if last:
            break
    # exactly one complete zlib stream, nothing after it
    z = zlib.decompressobj()
    try:
        content = z.decompress(bytes(plain)) + z.flush()
    except zlib.error:
        refuse('zlib')
    if not z.eof or z.unused_data:
        refuse('zlib')
    sys.stdout.buffer.write(content)

main()
