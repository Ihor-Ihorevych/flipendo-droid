#!/usr/bin/env python3
"""Writes our UTF-8 translation files (android/lang/<game>/<code>/*.txt) in the encoding the game reads them in.

  tools/texts/encode.py hp1 <outdir>      -> <outdir>/<code>/<Name>.txt, single-byte text (UTF-8 with a BOM for Chinese) with CRLF line ends

HP1 and HP2 read single-byte text on Android (Windows-1252 for the Latin languages, Windows-1251 for the Cyrillic ones, 1257 for
Latvian, "geo" for Georgian: textlib.encode_text; Chinese is UTF-8); android/build-apk.sh runs this and packs the result as assets/text/<game>/<code>/.
The engine draws the letters the fonts lack (src/hp1/HP1Cyrillic.cpp, src/knowwonder/KWTextEncoding.cpp). A language without an
encoding is skipped with a note.
"""
import codecs
import sys
from pathlib import Path

import textlib as T


def main():
    if len(sys.argv) != 3 or sys.argv[1] not in T.GAMES:
        print(__doc__)
        sys.exit(2)
    game, out = sys.argv[1], Path(sys.argv[2])
    base = T.LANG_DIR / game
    count = 0
    for d in sorted(p for p in base.iterdir() if p.is_dir()) if base.is_dir() else []:
        enc = T.CODE_ENCODING.get(d.name)
        if enc is None:
            print("skipped %s/%s: no encoding yet" % (game, d.name), file=sys.stderr)
            continue
        for f in sorted(d.glob("*.txt")):
            text = f.read_bytes().decode("utf-8-sig").replace("\r\n", "\n").replace("\n", "\r\n")
            dest = out / d.name / f.name
            dest.parent.mkdir(parents=True, exist_ok=True)
            dest.write_bytes((codecs.BOM_UTF8 if enc == "utf8" else b"") + T.encode_text(text, enc))
            count += 1
    print("encoded %d files for %s" % (count, game))


if __name__ == "__main__":
    main()
