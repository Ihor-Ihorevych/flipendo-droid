#!/usr/bin/env python3
"""Makes resources/noto/NotoSansSC-Regular.ttf, the font the Chinese texts are drawn with, out of the full Noto Sans SC.

  tools/texts/subset_font.py <NotoSansSC[wght].ttf>

The full font (https://github.com/google/fonts/tree/main/ofl/notosanssc, SIL Open Font License) is 17 MB; ours keeps the regular
weight and the characters of our translations plus the 3755 everyday ones of GB 2312 level 1, so a corrected text rarely needs a new
font. check_texts.py reports a character the font lacks: run this again then. Needs fonttools (pip install fonttools).
"""
import sys

from fontTools import subset
from fontTools.ttLib import TTFont
from fontTools.varLib import instancer

import textlib as T


def main():
    if len(sys.argv) != 2:
        print(__doc__)
        sys.exit(2)
    wanted = {bytes((row, cell)).decode("gb2312") for row in range(0xB0, 0xD7 + 1) for cell in range(0xA1, 0xFE + 1) if row < 0xD7 or cell <= 0xF9}
    wanted |= {chr(c) for c in range(0x20, 0x7F)} | set("\u00a0\u00a9\u00b7\u2014\u2026\u2018\u2019\u201c\u201d")
    wanted |= {chr(c) for c in range(0x3000, 0x3018)} | {chr(c) for c in range(0xFF01, 0xFF5F)}
    for f in T.LANG_DIR.glob("*/zhs/*.txt"):
        wanted |= set(T.read_text(f))
    font = TTFont(sys.argv[1])
    if "fvar" in font:
        font = instancer.instantiateVariableFont(font, {"wght": 400})
    options = subset.Options()
    options.layout_features = []
    options.hinting = False
    options.notdef_outline = True
    options.name_IDs = [0, 1, 2, 3, 4, 5, 6, 13, 14]  # the names, the copyright and the licence
    s = subset.Subsetter(options)
    s.populate(unicodes=[ord(c) for c in wanted if c >= " "])
    s.subset(font)
    T.CHINESE_FONT.parent.mkdir(parents=True, exist_ok=True)
    font.save(T.CHINESE_FONT)
    print("%s: %d characters, %d bytes" % (T.CHINESE_FONT.relative_to(T.ROOT), len(font.getBestCmap()), T.CHINESE_FONT.stat().st_size))


if __name__ == "__main__":
    main()
