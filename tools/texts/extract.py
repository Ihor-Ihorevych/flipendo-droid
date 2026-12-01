#!/usr/bin/env python3
"""Cuts the player's own English texts into chunks for translators (local use only).

  tools/texts/extract.py hp1 [--src <folder>] [--chunk 150]

writes tools/texts/work/<game>/<name>-NNN.tsv (gitignored): one line per translatable text, `id <TAB> kind <TAB> max <TAB> text`
(`\\t` and `\\n` escaped), and tools/texts/work/<game>/manifest.txt. The work folder holds the publisher's text: it is never
committed, and a translator returns only `id <TAB> our translation` (tools/texts/assemble.py writes our files from that).
"""
import argparse
import sys
from pathlib import Path

import textlib as T


def kind_of(name, section, key):
    n = name.lower()
    if n in ("hpdialog", "bumpdialog"):
        return "subtitle"
    if n == "pickup2" or key.lower().startswith("localized_kn") or key.lower().startswith("localized_keyname"):
        return "keycap"
    if n == "hpcredits":
        return "credit"
    if n == "savetips":
        return "tip"
    if section.lower() == "help":
        return "help"
    return "ui"


def esc(s):
    return s.replace("\t", "\\t")


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("game", choices=sorted(T.GAMES))
    ap.add_argument("--src")
    ap.add_argument("--chunk", type=int, default=150)
    a = ap.parse_args()
    if a.src:
        T.GAMES[a.game]["src"] = a.src
    out = T.WORK_DIR / a.game
    out.mkdir(parents=True, exist_ok=True)
    manifest = []
    for name, ext in T.GAMES[a.game]["files"]:
        f = T.source_file(a.game, name, ext)
        if f is None:
            print("missing source:", name + "." + ext, "in", T.GAMES[a.game]["src"], file=sys.stderr)
            continue
        entries, dups = T.load_entries(f)
        rows = []
        for i, (section, key, value) in entries.items():
            if not T.is_text(key, value):
                continue
            ident = section + "/" + key
            rows.append((ident, kind_of(name, section, key), T.max_length(value), esc(value)))
        for n in range(0, len(rows), a.chunk):
            part = rows[n:n + a.chunk]
            path = out / ("%s-%03d.tsv" % (name, n // a.chunk + 1))
            path.write_text("\n".join("\t".join(map(str, r)) for r in part) + "\n", encoding="utf-8")
            manifest.append("%s %d" % (path.name, len(part)))
        print("%s: %d texts (%d duplicate ids ignored)" % (name, len(rows), len(dups)))
    (out / "manifest.txt").write_text("\n".join(manifest) + "\n", encoding="utf-8")


if __name__ == "__main__":
    main()
