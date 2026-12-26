"""Reads the binary word list (format 2) that ships with Android's open-source keyboard, LatinIME (Apache 2.0)."""
import struct


def read(path):
    """Returns (header, {word: (frequency, [(next word, strength)], unwanted)})."""
    b = open(path, 'rb').read()
    magic, version, _, size = struct.unpack('>IHHI', b[:12])
    assert magic == 0x9BC13AFE, hex(magic)
    head, field, i = {}, [], 12

    def char(i):
        if b[i] >= 0x20: return b[i], i + 1
        if b[i] == 0x1F: return None, i + 1
        return b[i] << 16 | b[i + 1] << 8 | b[i + 2], i + 3

    parts, now = [], ''
    while i < size:
        c, i = char(i)
        if c is None: parts.append(now); now = ''
        else: now += chr(c)
    head = dict(zip(parts[::2], parts[1::2]))
    table = [ord(c) for c in head.get('codePointTable', '')]
    real = lambda c: chr(table[c - 0x20]) if table and 0x20 <= c < 0x20 + len(table) else chr(c)

    at, pairs, words = {}, {}, {}

    def address(i, kind):
        n = kind; return int.from_bytes(b[i:i + n], 'big'), i + n

    todo = [(size, '')]
    while todo:
        i, stem = todo.pop()
        n = b[i]; i += 1
        if n & 0x80: n = (n & 0x7F) << 8 | b[i]; i += 1
        for _ in range(n):
            here = i - size
            flags = b[i]; i += 1
            c, i = char(i); text = real(c)
            if flags & 0x20:
                while True:
                    c, i = char(i)
                    if c is None: break
                    text += real(c)
            word = stem + text
            if flags & 0x10: f = b[i]; i += 1
            kind = flags >> 6
            if kind:
                base = i; off, i = address(i, kind); todo.append((base + off, word))
            if flags & 0x08: i += struct.unpack('>H', b[i:i + 2])[0]
            out = []
            if flags & 0x04:
                more = True
                while more:
                    g = b[i]; i += 1; base = i
                    off, i = address(i, g >> 4 & 3)
                    out.append(((base - off if g & 0x40 else base + off) - size, g & 15)); more = g & 0x80
            if flags & 0x10:
                at[here] = word; pairs[word] = out; words[word] = (f, bool(flags & 0x02), bool(flags & 0x01))
    missing = 0
    done = {}
    for w, (f, notword, rude) in words.items():
        nxt = []
        for a, s in pairs[w]:
            if a in at: nxt.append((at[a], s))
            else: missing += 1
        if not notword: done[w] = (f, nxt, rude)
    head['unresolved pairs'] = missing
    return head, done
