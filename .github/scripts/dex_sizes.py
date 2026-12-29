"""Which packages the dex files of an APK are made of: classes, methods and bytes of code."""
import collections
import struct
import sys
import zipfile


def uleb(data, at):
    value = shift = 0
    while True:
        byte = data[at]
        at += 1
        value |= (byte & 0x7F) << shift
        if byte < 0x80:
            return value, at
        shift += 7


def package(name):
    parts = name[1:-1].split("/")[:-1]
    deep = 4 if parts[:2] == ["androidx", "compose"] else 3
    return ".".join(parts[:deep]) or "(no package)"


def classes(dex):
    """(class name, methods, bytes of instructions) of every class defined in one dex file."""
    u32 = lambda at: struct.unpack_from("<I", dex, at)[0]
    strings, types, count, defs = u32(0x3C), u32(0x44), u32(0x60), u32(0x64)
    for i in range(count):
        item = defs + 32 * i
        string = u32(strings + 4 * u32(types + 4 * u32(item)))
        _, start = uleb(dex, string)
        name = dex[start:dex.index(b"\0", start)].decode("utf-8", "replace")
        at = u32(item + 24)
        methods = code = 0
        if at:
            sizes = []
            for _ in range(4):
                size, at = uleb(dex, at)
                sizes.append(size)
            for _ in range(2 * (sizes[0] + sizes[1])):
                _, at = uleb(dex, at)
            methods = sizes[2] + sizes[3]
            for _ in range(methods):
                _, at = uleb(dex, at)
                _, at = uleb(dex, at)
                body, at = uleb(dex, at)
                if body:
                    code += 16 + 2 * u32(body + 12)
        yield name, methods, code


def main(apk):
    total = collections.Counter()
    found = collections.defaultdict(lambda: [0, 0, 0])
    with zipfile.ZipFile(apk) as z:
        for entry in z.namelist():
            if entry.startswith("classes") and entry.endswith(".dex"):
                dex = z.read(entry)
                total["dex KB"] += len(dex) // 1024
                for name, methods, code in classes(dex):
                    row = found[package(name)]
                    for k, v in enumerate((1, methods, code)):
                        row[k] += v
    count, methods, code = (sum(r[k] for r in found.values()) for k in range(3))
    rows = [f"dex {total['dex KB']} KB, {count} classes, {methods} methods, {code // 1024} KB of code",
            "package: KB of code, classes"]
    for name, row in sorted(found.items(), key=lambda kv: -kv[1][2])[:25]:
        rows.append(f"{name}: {row[2] // 1024}, {row[0]}")
    print("::notice title=DEX by package::" + "%0A".join(rows))


if __name__ == "__main__":
    main(sys.argv[1])
