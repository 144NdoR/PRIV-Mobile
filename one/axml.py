"""Android's binary XML (a packed AndroidManifest.xml), read into plain elements and written again."""
import struct

ANDROID = 'http://schemas.android.com/apk/res/android'
REF, STRING, INT, HEX, BOOL = 0x01, 0x03, 0x10, 0x11, 0x12


class Element:
    """name, attributes [(name, resource id or None, type, value)], children, line. A string's value is the string itself."""
    def __init__(self, name, attributes=(), children=(), line=0):
        self.name, self.attributes, self.children, self.line = name, list(attributes), list(children), line

    def get(self, name): return next((a[3] for a in self.attributes if a[0] == name), None)

    def put(self, name, rid, kind, value):
        self.attributes = [a for a in self.attributes if a[0] != name] + [(name, rid, kind, value)]

    def drop(self, name): self.attributes = [a for a in self.attributes if a[0] != name]

    def all(self):
        yield self
        for c in self.children: yield from c.all()


def _strings(b, at):
    _t, _h, _size, count, _styles, flags, start, _s = struct.unpack_from('<HHIIIIII', b, at)
    out = []
    for off in struct.unpack_from(f'<{count}I', b, at + 28):
        p = at + start + off
        if flags & 256:
            for _ in range(2):                              # its length in letters, then in bytes
                n = b[p]; p += 1
                if n & 128: n = (n & 127) << 8 | b[p]; p += 1
            out.append(b[p:p + n].decode('utf-8'))
        else:
            n, = struct.unpack_from('<H', b, p); p += 2
            if n & 0x8000: n = (n & 0x7FFF) << 16 | struct.unpack_from('<H', b, p)[0]; p += 2
            out.append(b[p:p + 2 * n].decode('utf-16le'))
    return out


def read(b: bytes) -> Element:
    at, S, ids, top, stack = 8, [], [], None, []
    while at < len(b):
        kind, _head, size = struct.unpack_from('<HHI', b, at)
        if kind == 1: S = _strings(b, at)
        elif kind == 0x180: ids = list(struct.unpack_from(f'<{(size - 8) // 4}I', b, at + 8))
        elif kind == 0x102:
            line, _c, _ns, name, _start, step, count = struct.unpack_from('<IIIIHHH', b, at + 8)
            e = Element(S[name], line=line)
            for i in range(count):
                _ns, n, _raw, _sz, _z, t, v = struct.unpack_from('<IIIHBBI', b, at + 36 + i * step)
                e.attributes.append((S[n], ids[n] if n < len(ids) else None, t, S[v] if t == STRING else v))
            if stack: stack[-1].children.append(e)
            else: top = e
            stack.append(e)
        elif kind == 0x103: stack.pop()
        elif kind == 0x104: raise ValueError('text')
        at += size
    return top


def write(top: Element) -> bytes:
    named = sorted({(rid, n) for e in top.all() for n, rid, _t, _v in e.attributes if rid is not None})
    S = [n for _r, n in named]; at = {('id', r, n): i for i, (r, n) in enumerate(named)}

    def s(text):
        if text not in at: at[text] = len(S); S.append(text)
        return at[text]
    prefix, uri, body = s('android'), s(ANDROID), bytearray()

    def walk(e):
        rows = sorted(e.attributes, key=lambda a: (a[1] is None, a[1] or 0)); name = s(e.name); a = bytearray()
        for n, rid, t, v in rows:
            v = s(v) if t == STRING else v
            a += struct.pack('<IIIHBBI', uri if rid is not None else 0xFFFFFFFF, at['id', rid, n] if rid is not None else s(n), v if t == STRING else 0xFFFFFFFF, 8, 0, t, v)
        body.extend(struct.pack('<HHIIIIIHHHHHH', 0x102, 16, 36 + len(a), e.line, 0xFFFFFFFF, 0xFFFFFFFF, name, 20, 20, len(rows), 0, 0, 0) + a)
        for c in e.children: walk(c)
        body.extend(struct.pack('<HHIIIII', 0x103, 16, 24, e.line, 0xFFFFFFFF, 0xFFFFFFFF, name))
    walk(top)
    space = lambda kind: struct.pack('<HHIIIII', kind, 16, 24, 1, 0xFFFFFFFF, prefix, uri)
    offsets, data = [], bytearray()
    for text in S: offsets.append(len(data)); data += struct.pack('<H', len(text.encode('utf-16le')) // 2) + text.encode('utf-16le') + b'\0\0'
    data += b'\0' * (-len(data) % 4)
    pool = struct.pack('<HHIIIIII', 1, 28, 28 + 4 * len(S) + len(data), len(S), 0, 0, 28 + 4 * len(S), 0) + struct.pack(f'<{len(S)}I', *offsets) + data
    ids = struct.pack('<HHI', 0x180, 8, 8 + 4 * len(named)) + b''.join(struct.pack('<I', r) for r, _n in named)
    out = pool + ids + space(0x100) + bytes(body) + space(0x101)
    return struct.pack('<HHI', 3, 8, 8 + len(out)) + out
