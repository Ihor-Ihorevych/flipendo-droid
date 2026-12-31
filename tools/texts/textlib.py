"""Shared helpers of the game-text translation tools (see docs/translation.md).

The publisher's texts are read from the player's own install at run time, never copied into the repository: our files
(`android/lang/<game>/<code>/<Name>.txt`, UTF-8) hold only our own translated values under the games' own ids
(`section/key`).
"""
import codecs
import os
import re
import struct
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent.parent
LANG_DIR = ROOT / "android" / "lang"
CHINESE_FONT = ROOT / "resources" / "noto" / "NotoSansSC-Regular.ttf"  # made by subset_font.py
WORK_DIR = Path(__file__).resolve().parent / "work"  # gitignored: English source chunks live here

# The launcher language -> the code of our files, and the encoding the games read them in on Android (HP1 and HP2 are 8 bit there).
LANGS = {
    "ru": ("rsl", "cp1251"),
    "uk": ("ukr", "cp1251"),
    "be": ("bel", "cp1251"),
    "de": ("ger", "cp1252"),
    "fr": ("fre", "cp1252"),
    "es": ("est", "cp1252"),
    "pt-BR": ("ptb", "cp1252"),
    "pt-PT": ("ptp", "cp1252"),
    "lv": ("lav", "cp1257"),
    "sl": ("slv", "cp1250"),
    "zh-CN": ("zhs", "utf8"),  # Simplified Chinese ("sim" is the publisher's code): thousands of characters, so not a byte each
    "ka": ("geo", "geo"),  # our own byte table: the 33 letters of Mkhedruli in 0xC0..0xE0, Windows-1252 for the rest (encode_text)
}
CODE_ENCODING = {code: enc for code, enc in LANGS.values()}

# Where the English source is, per game (override with --src), and the translatable files (name, extension of the source).
GAMES = {
    "hp1": {
        "src": os.environ.get("HP1_TEXT_SRC", "C:/Games/HP/system"),
        "ref": [os.environ.get("HP1_TEXT_REF", "C:/Games/Harry Potter TM/System")],  # publisher Russian, for the copy guard
        "files": [("hpmenu", "int"), ("pickup", "int"), ("pickup2", "int"), ("hpcredits", "int"), ("hpdialog", "int")],
    },
    "hp2": {
        "src": os.environ.get("HP2_TEXT_SRC", str(ROOT.parent / "eagames" / "hp2" / "system")),
        "ref": [os.environ.get("HP2_TEXT_REF", "C:/Games/HP2 RTX - Copy/harry2")],
        "files": [("HpMenu", "usa"), ("hpcredits", "usa"), ("BumpDialog", "usa"), ("HpDialog", "usa")],
    },
    "hp3": {
        "src": os.environ.get("HP3_TEXT_SRC", "C:/Games/hp3-eng/System"),
        "ref": [os.environ.get("HP3_TEXT_REF", "C:/Games/hp3/System")],
        "files": [("HpMenu", "int"), ("SaveTips", "int"), ("BumpDialog", "int"), ("HpDialog", "int")],
    },
}

# Keys that are not text (picture numbers, counts) and values without a letter are never translated.
NON_TEXT_KEY = re.compile(r"^(picture\d*|count)$", re.IGNORECASE)
LETTER = re.compile(r"[^\W\d_]", re.UNICODE)
# What must survive a translation unchanged: printf placeholders, markup, and the literal \n of the files.
TOKEN = re.compile(r"%\d*[sdifc]|\\n|<[^<>]+>|\[[A-Za-z_]+\]")


def encode_text(value, enc):
    """The bytes a game reads for a text: Python's own codecs, "utf8" (encode.py puts a BOM before the file, without one the engine
    takes it for Windows-1252), and "geo", the Georgian table of src/knowwonder/KWTextEncoding.cpp
    (U+10D0..U+10F0 -> 0xC0..0xE0, anything else Windows-1252 outside that byte range). Raises UnicodeEncodeError at the character
    that has no byte."""
    if enc != "geo":
        return value.encode(enc)
    out = bytearray()
    for i, ch in enumerate(value):
        cp = ord(ch)
        if 0x10D0 <= cp <= 0x10F0:
            out.append(0xC0 + cp - 0x10D0)
            continue
        try:
            b = ch.encode("cp1252")
        except UnicodeEncodeError:
            raise UnicodeEncodeError("geo", value, i, i + 1, "not Georgian and not in Windows-1252")
        if 0xC0 <= b[0] <= 0xE0:
            raise UnicodeEncodeError("geo", value, i, i + 1, "its byte is one of the Georgian letters")
        out += b
    return bytes(out)


def decode_bytes(data):
    """UTF-16 (BOM), UTF-8 (BOM or valid), else Windows-1252."""
    if data.startswith(codecs.BOM_UTF16_LE) or data.startswith(codecs.BOM_UTF16_BE):
        return data.decode("utf-16")
    if data.startswith(codecs.BOM_UTF8):
        return data[3:].decode("utf-8")
    try:
        return data.decode("utf-8")
    except UnicodeDecodeError:
        return data.decode("cp1252", errors="replace")


def read_text(path, encoding=None):
    data = Path(path).read_bytes()
    return data.decode(encoding) if encoding else decode_bytes(data)


def find_ignoring_case(folder, name):
    folder = Path(folder)
    low = name.lower()
    if folder.is_dir():
        for f in folder.iterdir():
            if f.name.lower() == low:
                return f
    return None


def parse_ini(text):
    """[(section, key, value)] in file order; keys are kept as written (ids compare case-insensitively through `ident`)."""
    out = []
    section = ""
    for raw in text.replace("\r\n", "\n").replace("\r", "\n").split("\n"):
        line = raw.strip("\ufeff")
        if not line.strip() or line.lstrip().startswith(";"):
            continue
        m = re.match(r"^\[(.*)\]\s*$", line)
        if m:
            section = m.group(1)
            continue
        if "=" in line:
            key, value = line.split("=", 1)
            out.append((section, key.strip(), value.rstrip()))
    return out


def ident(section, key):
    return (section.lower() + "/" + key.lower())


def load_entries(path, encoding=None):
    """{ident: (section, key, value)} (the first of a duplicated id wins, as in the engine) and the list of duplicates."""
    entries = {}
    dups = []
    for section, key, value in parse_ini(read_text(path, encoding)):
        i = ident(section, key)
        if i in entries:
            dups.append(i)
        else:
            entries[i] = (section, key, value)
    return entries, dups


def is_text(key, value):
    return bool(LETTER.search(value)) and not NON_TEXT_KEY.match(key)


def dump_ini(entries):
    """entries: [(section, key, value)] -> ini text grouped by section in first-seen order."""
    order = []
    groups = {}
    for section, key, value in entries:
        if section not in groups:
            groups[section] = []
            order.append(section)
        groups[section].append((key, value))
    lines = []
    for section in order:
        lines.append("[" + section + "]")
        for key, value in groups[section]:
            lines.append(key + "=" + value)
        lines.append("")
    return "\n".join(lines)


def source_file(game, name, ext):
    g = GAMES[game]
    return find_ignoring_case(g["src"], name + "." + ext)


def our_file(game, code, name):
    return LANG_DIR / game / code / (name + ".txt")


def font_characters(path):
    """The code points a TrueType font has glyphs for (its format 4 cmap table), without fonttools."""
    data = Path(path).read_bytes()
    tables = {data[12 + 16 * i:16 + 16 * i]: struct.unpack_from(">II", data, 20 + 16 * i) for i in range(struct.unpack_from(">H", data, 4)[0])}
    cmap = tables[b"cmap"][0]
    out = set()
    for i in range(struct.unpack_from(">H", data, cmap + 2)[0]):
        at = cmap + struct.unpack_from(">HHI", data, cmap + 4 + 8 * i)[2]
        if struct.unpack_from(">H", data, at)[0] != 4:
            continue
        n = struct.unpack_from(">H", data, at + 6)[0] // 2
        ends = struct.unpack_from(">%dH" % n, data, at + 14)
        starts = struct.unpack_from(">%dH" % n, data, at + 16 + 2 * n)
        for first, last in zip(starts, ends):
            out.update(range(first, last + 1))
    out.discard(0xFFFF)
    return out


def width(text):
    """Letters a text is as wide as: a Chinese character, its punctuation and the full-width forms take two."""
    return sum(2 if ord(c) >= 0x2E80 or c in "\u2014\u2026" else 1 for c in text)


def max_length(source):
    """The longest translation the bitmap fonts and subtitle boxes are expected to take."""
    n = len(source)
    if n <= 12:
        return n * 2 + 6
    return int(n * 1.4) + 4
