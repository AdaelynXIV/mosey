"""Puts back the exact dates of compiled files.

An archive made without --format=posix keeps only whole seconds. The compiler tool (siso) compares dates to the
nanosecond, so it took every restored file as changed and compiled it again. Its own record still has the exact
dates. A date is only put back when its whole seconds match the file's.
"""
import gzip, os, subprocess, sys

OUT = "out/Default"
path = f"{OUT}/.siso_fs_state"
for f in sorted(os.listdir(OUT)):
    if f.startswith(".siso"):
        print(f, os.path.getsize(f"{OUT}/{f}"))
if not os.path.exists(path):
    sys.exit("mend: the compiler tool left no record")

data = open(path, "rb").read()
if data[:2] == b"\x1f\x8b":
    data = gzip.decompress(data)
elif data[:4] == b"\x28\xb5\x2f\xfd":
    data = subprocess.run(["zstd", "-dc"], input=data, capture_output=True, check=True).stdout


def fields(buf):
    """The fields of one protobuf message: (number, value). Raises on anything that isn't one."""
    i, n = 0, len(buf)

    def varint():
        nonlocal i
        v = shift = 0
        while True:
            b = buf[i]
            i += 1
            v |= (b & 0x7F) << shift
            if b < 0x80:
                return v
            shift += 7
            if shift > 63:
                raise ValueError

    while i < n:
        key = varint()
        kind = key & 7
        if kind == 0:
            yield key >> 3, varint()
        elif kind == 2:
            size = varint()
            if i + size > n:
                raise ValueError
            yield key >> 3, buf[i:i + size]
            i += size
        elif kind in (1, 5):
            i += 8 if kind == 1 else 4
        else:
            raise ValueError


NANOS = range(1_600_000_000 * 10**9, 2_100_000_000 * 10**9)
root = os.getcwd()
seen = mended = exact = 0
for _, entry in fields(memoryview(data)):
    if isinstance(entry, int):
        continue
    name, times = None, []
    try:
        for _, v in fields(entry):
            if isinstance(v, int):
                if v in NANOS:
                    times.append(v)
                continue
            raw = bytes(v)
            if name is None and b"/" in raw and raw.isascii() and raw.decode().isprintable():
                name = raw.decode()
                continue
            try:
                # The date the file had is in a message of its own, so it goes before any other date.
                times[:0] = [x for _, x in fields(v) if isinstance(x, int) and x in NANOS]
            except (ValueError, IndexError):
                pass
    except (ValueError, IndexError):
        continue
    if not name or not times:
        continue
    seen += 1
    file = name if name.startswith("/") else os.path.join(root, name)
    if not file.startswith(f"{root}/{OUT}/"):
        continue
    try:
        now = os.lstat(file).st_mtime_ns
    except OSError:
        continue
    if now in times:
        exact += 1
        continue
    for t in times:
        if now % 10**9 == 0 and t // 10**9 == now // 10**9:
            os.utime(file, ns=(t, t), follow_symlinks=False)
            mended += 1
            break
print(f"mend: {seen} files on record, {exact} already right, {mended} put back")
