#!/usr/bin/env python3
"""Checks our translated game texts (android/lang/<game>/<code>/<Name>.txt) against the player's own install.

  tools/texts/check_texts.py hp1 ukr          one game and language (needs the install: --src or HP1_TEXT_SRC ...)
  tools/texts/check_texts.py --all            every game and language that has files
  tools/texts/check_texts.py --no-source      structure only, no install needed (what CI runs): ini shape, UTF-8, encodable text

Errors (exit status 1): an id the game does not have, a missing id (with the install), an empty value, a placeholder or markup
token that changed, text longer than the field takes, a character the game's encoding cannot hold, letters of the wrong
alphabet, a Chinese character our font lacks, and a copy guard hit (our text equal or nearly equal to the publisher's own translation in the install's other
language: our files must be our own wording). Warnings: a text equal to the English, text 25% over the English length.
"""
import argparse
import difflib
import functools
import re
import sys
from pathlib import Path

import textlib as T

CYR = re.compile(r"[Ѐ-ӿ]")
LATIN = re.compile(r"[A-Za-z]")
HAN = re.compile(r"[\u4e00-\u9fff]")
# Chinese is set with full-width punctuation, straight quotes and no spaces between characters
CHINESE_STYLE = re.compile(r"[\u4e00-\u9fff][,;:?!]|[\u4e00-\u9fff] +[\u4e00-\u9fff]|[\u201c\u201d\u2018\u2019\uff10-\uff19\uff21-\uff3a\uff41-\uff5a]")
FORBIDDEN = {  # letters that do not exist in the language (they give away a Russian text)
    "ukr": "ыъэёЫЪЭЁ",
    "bel": "иъщщИЪЩ" + "їєґЇЄҐ",
    "slv": "ćđäöüßéèêëáàâíìîóòôúùûñçåãõœĆĐÄÖÜÉÈÊËÁÀÂÍÌÎÓÒÔÚÙÛÑÇÅÃÕ",  # only č š ž are Slovenian
}
# the product title is the same in every Russian edition: not a wording choice
OFFICIAL_TITLES = {"Гарри Поттер и Философский камень"}
LATIN_LANGS = ("ger", "fre", "est", "ptb", "ptp", "lav", "slv")


@functools.lru_cache(None)
def chinese_font():
    return T.font_characters(T.CHINESE_FONT)


def simplified(c):
    """Whether a Chinese character is one of GB 2312's, the everyday Simplified set."""
    try:
        c.encode("gb2312")
        return True
    except UnicodeEncodeError:
        return False


def reference_texts(game):
    """{ident: [publisher's texts in other languages]} from the install's other-language files (the copy guard)."""
    refs = {}
    for folder in T.GAMES[game]["ref"]:
        p = Path(folder)
        if not p.is_dir():
            continue
        for name, ext in T.GAMES[game]["files"]:
            for f in p.iterdir():
                if f.stem.lower() == name.lower() and f.suffix.lower() not in (".ini", ".dll", ".exe", ".u", ".txt"):
                    try:
                        data = f.read_bytes()
                        if data[:2] in (b"\xff\xfe", b"\xfe\xff") or data[:3] == b"\xef\xbb\xbf":
                            entries, _ = T.load_entries(f)
                        else:
                            entries, _ = T.load_entries(f, "cp1251" if f.suffix.lower() == ".rus" else "cp1252")
                    except Exception:
                        continue
                    for i, (_, _, v) in entries.items():
                        refs.setdefault(name.lower() + ":" + i, []).append(v)
    return refs


def similar(a, b):
    a, b = a.strip().lower(), b.strip().lower()
    if not a or not b:
        return 0.0
    if a == b:
        return 1.0
    return difflib.SequenceMatcher(None, a, b).ratio()


def check(game, code, with_source, refs):
    errors, warnings = [], []
    enc = T.CODE_ENCODING.get(code)
    base = T.LANG_DIR / game / code
    files = sorted(base.glob("*.txt")) if base.is_dir() else []
    if not files:
        return None
    by_name = {n.lower(): (n, e) for n, e in T.GAMES[game]["files"]}
    for f in files:
        label = "%s/%s/%s" % (game, code, f.name)
        raw = f.read_bytes()
        if raw[:2] in (b"\xff\xfe", b"\xfe\xff"):
            errors.append("%s: must be UTF-8 (found UTF-16)" % label)
            continue
        try:
            text = raw.decode("utf-8-sig")
        except UnicodeDecodeError:
            errors.append("%s: not valid UTF-8" % label)
            continue
        entries, dups = T.load_entries(f)
        for d in dups:
            errors.append("%s: duplicate id %s" % (label, d))
        name = f.stem
        src = None
        if with_source and name.lower() in by_name:
            sf = T.source_file(game, *by_name[name.lower()])
            if sf is not None:
                src, _ = T.load_entries(sf)
        elif with_source:
            errors.append("%s: not a translatable file of %s" % (label, game))
        if src is not None:
            want = {i for i, (s, k, v) in src.items() if T.is_text(k, v)}
            for i in sorted(want - set(entries)):
                errors.append("%s: missing %s" % (label, i))
            for i in sorted(set(entries) - set(src)):
                errors.append("%s: id the game does not have: %s" % (label, i))
        for i, (section, key, value) in entries.items():
            where = "%s: %s" % (label, section + "/" + key)
            if not value.strip():
                errors.append("%s: empty" % where)
                continue
            if enc:
                try:
                    data = T.encode_text(value, enc)
                except UnicodeEncodeError as e:
                    errors.append("%s: %r cannot be written in %s" % (where, value[e.start:e.end], enc))
                    data = b""
                if enc == "cp1250" and any(0x80 <= b <= 0x9F and b not in (0x8A, 0x8E, 0x9A, 0x9E) for b in data):
                    errors.append("%s: typographic quote/dash/ellipsis (0x80-0x9F) has no glyph in the game's fonts: use ASCII punctuation" % where)
                if enc == "cp1252" and any(0x80 <= b <= 0x9F for b in data):
                    errors.append("%s: typographic quote/dash/ellipsis (0x80-0x9F) has no glyph in the game's fonts: use ASCII punctuation" % where)
            if code != "zhs" and HAN.search(value):
                errors.append("%s: Chinese characters in another language" % where)
            if code == "zhs":
                if CYR.search(value):
                    errors.append("%s: Cyrillic letters in Chinese" % where)
                if CHINESE_STYLE.search(value):
                    errors.append("%s: half-width punctuation, a space between characters, curly quotes or full-width letters" % where)
                lacking = [c for c in value if ord(c) >= 0x2E80 and ord(c) not in chinese_font()]
                if lacking:
                    errors.append("%s: not in the Chinese font (tools/texts/subset_font.py): %s" % (where, "".join(lacking)))
                traditional = [c for c in value if HAN.match(c) and not simplified(c)]
                if traditional:
                    errors.append("%s: not Simplified Chinese: %s" % (where, "".join(traditional)))
            if code in LATIN_LANGS and CYR.search(value):
                errors.append("%s: Cyrillic letters in a Latin-script language" % where)
            if code in FORBIDDEN and any(c in value for c in FORBIDDEN[code]):
                errors.append("%s: letters that do not exist in this language (%s)" % (where, "".join(c for c in FORBIDDEN[code] if c in value)))
            if code in ("rsl", "ukr", "bel") and not CYR.search(value) and LATIN.search(value) and len(value) > 8:
                warnings.append("%s: no Cyrillic letters" % where)
            if src is not None and i in src:
                source = src[i][2]
                if sorted(T.TOKEN.findall(source)) != sorted(T.TOKEN.findall(value)):
                    errors.append("%s: placeholders or markup changed (%s -> %s)" % (where, T.TOKEN.findall(source), T.TOKEN.findall(value)))
                size = T.width(value) if code == "zhs" else len(value)
                if size > T.max_length(source):
                    errors.append("%s: %d characters, the field takes %d" % (where, size, T.max_length(source)))
                elif len(source) > 20 and size > len(source) * 1.25:
                    warnings.append("%s: 25%% longer than the English" % where)
                if value.strip().lower() == source.strip().lower() and len(source) > 3 and " " in source.strip():
                    warnings.append("%s: same as the English" % where)
            if refs and "://" not in value:  # an address is not a wording
                # Ukrainian and Belarusian share words with the publisher's Russian (interjections, short phrases), so only long lines
                # that are near-identical count; our own Russian (rsl) is held to a much stricter bar.
                for other in refs.get(name.lower() + ":" + i, []):
                    r = similar(value, other)
                    # short lines converge naturally (a menu label, "Осторожно!"); long ones must be our own wording
                    strict = code == "rsl" and len(value) > 30 and r >= 0.93 and value not in OFFICIAL_TITLES
                    loose = code != "rsl" and len(value) > 20 and r >= 0.97
                    if strict or loose:
                        errors.append("%s: copy guard: equals or nearly equals the publisher's own translation" % where)
                        break
    return errors, warnings


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("game", nargs="?", choices=sorted(T.GAMES))
    ap.add_argument("code", nargs="?")
    ap.add_argument("--all", action="store_true")
    ap.add_argument("--no-source", action="store_true")
    ap.add_argument("--no-ref", action="store_true")
    ap.add_argument("--src")
    ap.add_argument("--quiet", action="store_true")
    a = ap.parse_args()
    if not a.all and not (a.game and a.code):
        ap.error("give a game and a language code, or --all")
    games = [a.game] if a.game else sorted(T.GAMES)
    bad = 0
    for game in games:
        if a.src:
            T.GAMES[game]["src"] = a.src
        refs = None if (a.no_ref or a.no_source) else reference_texts(game)
        codes = [a.code] if a.code else sorted(c for c, _ in T.LANGS.values())
        for code in codes:
            res = check(game, code, not a.no_source, refs)
            if res is None:
                continue
            errors, warnings = res
            print("%s %s: %d errors, %d warnings" % (game, code, len(errors), len(warnings)))
            if not a.quiet:
                for line in errors[:60]:
                    print("  ERROR", line)
                for line in warnings[:15]:
                    print("  warn ", line)
                if len(errors) > 60:
                    print("  ... %d more errors" % (len(errors) - 60))
            bad += len(errors)
    sys.exit(1 if bad else 0)


if __name__ == "__main__":
    main()
