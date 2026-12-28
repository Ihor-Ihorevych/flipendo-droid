#!/usr/bin/env python3
"""Turns a translator's answers into our files.

  tools/texts/assemble.py hp1 ukr [--in tools/texts/work/hp1/out-ukr]

A translator answers one chunk (`<name>-NNN.tsv` of extract.py) with lines `id <TAB> our translation`. This reads all the answers of
a language, orders them like the game's own file (sections and keys come from the player's install; the texts are only ours) and
writes android/lang/<game>/<code>/<Name>.txt, UTF-8. Ids that were not answered are left out (the game falls back to English
for them), and the script says how many.
"""
import argparse
import re
import sys
from pathlib import Path

import textlib as T


def tidy(code, text):
    """French: a non-breaking space before ! ? : ; (both engines wrap at plain spaces only), and no oe ligature or curly
    apostrophe (the HP1/HP2 fonts have no glyph for them)."""
    if code != "fre":
        return text
    text = text.replace("\u0153", "oe").replace("\u0152", "Oe").replace("\u2019", "'")
    return re.sub(r" +([!?:;])", "\u00a0\\1", text)


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("game", choices=sorted(T.GAMES))
    ap.add_argument("code")
    ap.add_argument("--in", dest="indir")
    ap.add_argument("--src")
    a = ap.parse_args()
    if a.src:
        T.GAMES[a.game]["src"] = a.src
    indir = Path(a.indir) if a.indir else T.WORK_DIR / a.game / ("out-" + a.code)
    answers = {}
    for f in sorted(indir.glob("*.tsv")):
        name = f.name.rsplit("-", 1)[0].lower()
        for line in f.read_text(encoding="utf-8").split("\n"):
            if not line.strip() or "\t" not in line:
                continue
            ident, text = line.split("\t", 1)
            answers.setdefault(name, {})[ident.lower()] = tidy(a.code, text.replace("\\t", "\t").rstrip("\r"))
    total = missing = 0
    for name, ext in T.GAMES[a.game]["files"]:
        src = T.source_file(a.game, name, ext)
        if src is None:
            continue
        entries, _ = T.load_entries(src)
        mine = answers.get(name.lower(), {})
        rows = []
        for i, (section, key, value) in entries.items():
            if not T.is_text(key, value):
                continue
            total += 1
            text = mine.get(section.lower() + "/" + key.lower())
            if text is None:
                missing += 1
                continue
            rows.append((section, key, text))
        if rows:
            dest = T.our_file(a.game, a.code, name)
            dest.parent.mkdir(parents=True, exist_ok=True)
            dest.write_text(T.dump_ini(rows), encoding="utf-8", newline="\n")
            print("%s: %d texts" % (dest.relative_to(T.ROOT), len(rows)))
    print("answered %d of %d" % (total - missing, total))
    if missing:
        sys.exit(1)


if __name__ == "__main__":
    main()
