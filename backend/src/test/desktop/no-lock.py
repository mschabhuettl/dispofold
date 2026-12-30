#!/usr/bin/env python3
"""Starts the real launcher on a real file system that cannot lock and checks that it refuses the data folder.

The file system is a small one in memory, served here over /dev/fuse: it takes folders and files and answers every
request for a lock with ENOLCK ("No locks available"), as a network share without its lock service does. Mounted with
fusermount3, so it needs no root rights. The control is the same start on a folder of the disk: there the launcher
gets its lock and asks for the password.

Usage: backend/src/test/desktop/no-lock.py <java> <dispofold-launcher.jar> <program folder> <work folder>
Needs: Linux, /dev/fuse, fusermount3 (Debian and Ubuntu: package fuse3). Ends with 0 only when both starts are right.
"""
import array
import base64
import errno
import fcntl
import json
import os
import socket
import threading
import stat
import struct
import subprocess
import sys

LOOKUP, FORGET, GETATTR, SETATTR, MKDIR, OPEN, READ, WRITE = 1, 2, 3, 4, 9, 14, 15, 16
STATFS, RELEASE, FSYNC, FLUSH, INIT, OPENDIR, READDIR, RELEASEDIR = 17, 18, 20, 25, 26, 27, 28, 29
GETLK, SETLK, SETLKW, CREATE, DESTROY, BATCH_FORGET = 31, 32, 33, 35, 38, 42
POSIX_LOCKS = 1 << 1  # INIT flag: the kernel asks this file system for locks instead of keeping them itself


class Node:
    def __init__(self, mode):
        self.mode, self.data, self.children = mode, bytearray(), {}


def serve(fd):
    """Answers the kernel until the file system is unmounted (include/uapi/linux/fuse.h)."""
    nodes = {1: Node(stat.S_IFDIR | 0o700)}

    def attr(ino):
        n = nodes[ino]
        return struct.pack("<6Q10I", ino, len(n.data), 0, 0, 0, 0, 0, 0, 0, n.mode, 1, os.getuid(), os.getgid(), 0, 4096, 0)

    def entry(ino):
        return struct.pack("<4Q2I", ino, 0, 0, 0, 0, 0) + attr(ino)

    def add(parent, name, mode):
        ino = len(nodes) + 1
        nodes[ino] = Node(mode)
        nodes[parent].children[name] = ino
        return ino

    def answer(op, ino, body):
        if op == INIT:
            major, minor, readahead, flags = struct.unpack_from("<4I", body)
            assert major == 7 and flags & POSIX_LOCKS
            return struct.pack("<4I2H2I2HI28x", 7, 31, readahead, POSIX_LOCKS, 0, 0, 65536, 1, 0, 0, 0)
        if op in (GETLK, SETLK, SETLKW):
            return errno.ENOLCK
        if op == LOOKUP:
            found = nodes[ino].children.get(body.rstrip(b"\0"))
            return entry(found) if found else errno.ENOENT
        if op == GETATTR:
            return struct.pack("<Q2I", 0, 0, 0) + attr(ino)
        if op == SETATTR:
            valid, _, _, size = struct.unpack_from("<2I2Q", body)
            if valid & 1 << 3:
                nodes[ino].data = nodes[ino].data[:size].ljust(size, b"\0")
            return struct.pack("<Q2I", 0, 0, 0) + attr(ino)
        if op == MKDIR:
            mode, _ = struct.unpack_from("<2I", body)
            return entry(add(ino, body[8:].rstrip(b"\0"), stat.S_IFDIR | mode))
        if op == CREATE:
            _, mode, _, _ = struct.unpack_from("<4I", body)
            return entry(add(ino, body[16:].rstrip(b"\0"), mode)) + struct.pack("<Q2I", 0, 0, 0)
        if op in (OPEN, OPENDIR):
            return struct.pack("<Q2I", 0, 0, 0)
        if op == READ:
            _, offset, size = struct.unpack_from("<2QI", body)
            return bytes(nodes[ino].data[offset:offset + size])
        if op == WRITE:
            _, offset, size = struct.unpack_from("<2QI", body)
            data = nodes[ino].data
            data.extend(b"\0" * (offset - len(data)))
            data[offset:offset + size] = body[40:40 + size]
            return struct.pack("<2I", size, 0)
        if op == READDIR:
            return b""
        if op == STATFS:
            return struct.pack("<5Q4I24x", 1 << 20, 1 << 20, 1 << 20, 1 << 20, 1 << 20, 4096, 255, 4096, 0)
        if op in (RELEASE, RELEASEDIR, FLUSH, FSYNC, DESTROY):
            return b""
        return errno.ENOSYS

    while True:
        try:
            request = os.read(fd, 1 << 20)
        except OSError as e:
            if e.errno == errno.ENODEV:  # unmounted
                return
            if e.errno in (errno.EINTR, errno.ENOENT):
                continue
            raise
        _, op, unique, ino = struct.unpack_from("<2I2Q", request)
        if op in (FORGET, BATCH_FORGET):
            continue
        result = answer(op, ino, request[40:])
        error, body = (-result, b"") if isinstance(result, int) else (0, result)
        os.write(fd, struct.pack("<IiQ", 16 + len(body), error, unique) + body)


def mount(folder):
    """The /dev/fuse handle of the new mount: fusermount3 sends it over the socket named in _FUSE_COMMFD."""
    ours, theirs = socket.socketpair(socket.AF_UNIX, socket.SOCK_STREAM)
    subprocess.run(["fusermount3", "-o", "fsname=nolock,subtype=nolock", "--", folder], check=True,
                   pass_fds=[theirs.fileno()], env={**os.environ, "_FUSE_COMMFD": str(theirs.fileno())})
    fds = array.array("i")
    _, extra, _, _ = ours.recvmsg(1, socket.CMSG_LEN(fds.itemsize))
    fds.frombytes(extra[0][2][:fds.itemsize])
    return fds[0]


def launch(java, jar, program, data):
    """Starts the launcher as the window does and quits after its first line: the protocol's lines, stderr, exit code."""
    hello = {"type": "hello", "secret": base64.b64encode(os.urandom(32)).decode(), "protocol": 1}
    p = subprocess.Popen([java, "-jar", jar, "--shell", "--program-dir", program, "--data", data, "--app", program],
                         stdin=subprocess.PIPE, stdout=subprocess.PIPE, stderr=subprocess.PIPE, text=True)
    p.stdin.write(json.dumps(hello) + "\n")
    p.stdin.flush()
    first = p.stdout.readline()
    p.stdin.close()  # the launcher takes that as quit
    timer = threading.Timer(60, p.kill)  # a launcher that hangs ends the read below
    timer.start()
    # not communicate(): it reads the raw pipe and would lose what readline() already buffered
    out, err = p.stdout.read(), p.stderr.read()
    p.wait(timeout=60)
    timer.cancel()
    print(f"{first}{out}{err}exit code {p.returncode}", flush=True)
    return [json.loads(line) for line in (first + out).splitlines()], err, p.returncode


def main():
    java, jar, program, work = sys.argv[1:]
    nolock, control = os.path.join(work, "nolock"), os.path.join(work, "lock")
    os.makedirs(nolock)
    os.makedirs(control)
    fd = mount(nolock)
    if os.fork() == 0:
        serve(fd)
        os._exit(0)
    os.close(fd)
    try:
        # the same call as Java's FileChannel.tryLock (fcntl F_SETLK): the file is made, only its lock is refused
        with open(os.path.join(nolock, "file"), "w") as f:
            try:
                fcntl.lockf(f, fcntl.LOCK_EX | fcntl.LOCK_NB)
                sys.exit("the file system took a lock")
            except OSError as e:
                assert e.errno == errno.ENOLCK, e
                print(f"file system {nolock}: {e}")
        lines, stderr, code = launch(java, jar, program, nolock)
        assert [x["type"] for x in lines] == ["failed", "exit"] and lines[0]["code"] == "desktop.lock.unsupported", lines
        assert lines[1]["code"] == 2 and code == 2, code
        assert "dispofold.lock: java.io.IOException: " in stderr, stderr
        lines, _, _ = launch(java, jar, program, control)
        assert lines[0]["type"] == "needPassword", lines
    finally:
        subprocess.run(["fusermount3", "-u", "-z", nolock], check=True)
    print("OK: the launcher refuses the file system without locks and takes the other one")


main()
