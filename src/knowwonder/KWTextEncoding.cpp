#include "Precomp.h"
#include "KW.h"

// The single-byte encodings of the games' translated texts (tools/texts, docs/translation.md): HP1's and HP2's fonts are
// textures with Windows-1252 Latin glyphs only, so the texts of the other languages are 8-bit files whose bytes that the
// fonts cannot show are drawn from a TrueType font (src/hp1/HP1Cyrillic.cpp). This file says what each byte means; it needs no
// game data, so the tables are unit tested (src/tests/TestKWTextEncoding.cpp). Our own encodings, not a port of the games:
// the original localized releases shipped redrawn font textures instead.

namespace KW
{
	namespace
	{
		// Windows-1257 (Baltic), bytes 0x80..0xFF; 0 = undefined
		const char16_t Cp1257[128] =
		{
			0x20AC, 0x0000, 0x201A, 0x0000, 0x201E, 0x2026, 0x2020, 0x2021,  // 80
			0x0000, 0x2030, 0x0000, 0x2039, 0x0000, 0x00A8, 0x02C7, 0x00B8,  // 88
			0x0000, 0x2018, 0x2019, 0x201C, 0x201D, 0x2022, 0x2013, 0x2014,  // 90
			0x0000, 0x2122, 0x0000, 0x203A, 0x0000, 0x00AF, 0x02DB, 0x0000,  // 98
			0x00A0, 0x0000, 0x00A2, 0x00A3, 0x00A4, 0x0000, 0x00A6, 0x00A7,  // A0
			0x00D8, 0x00A9, 0x0156, 0x00AB, 0x00AC, 0x00AD, 0x00AE, 0x00C6,  // A8
			0x00B0, 0x00B1, 0x00B2, 0x00B3, 0x00B4, 0x00B5, 0x00B6, 0x00B7,  // B0
			0x00F8, 0x00B9, 0x0157, 0x00BB, 0x00BC, 0x00BD, 0x00BE, 0x00E6,  // B8
			0x0104, 0x012E, 0x0100, 0x0106, 0x00C4, 0x00C5, 0x0118, 0x0112,  // C0
			0x010C, 0x00C9, 0x0179, 0x0116, 0x0122, 0x0136, 0x012A, 0x013B,  // C8
			0x0160, 0x0143, 0x0145, 0x00D3, 0x014C, 0x00D5, 0x00D6, 0x00D7,  // D0
			0x0172, 0x0141, 0x015A, 0x016A, 0x00DC, 0x017B, 0x017D, 0x00DF,  // D8
			0x0105, 0x012F, 0x0101, 0x0107, 0x00E4, 0x00E5, 0x0119, 0x0113,  // E0
			0x010D, 0x00E9, 0x017A, 0x0117, 0x0123, 0x0137, 0x012B, 0x013C,  // E8
			0x0161, 0x0144, 0x0146, 0x00F3, 0x014D, 0x00F5, 0x00F6, 0x00F7,  // F0
			0x0173, 0x0142, 0x015B, 0x016B, 0x00FC, 0x017C, 0x017E, 0x02D9,  // F8
		};

		// The punctuation of Windows-1252 that the games' font textures lack (0x80..0x9F are empty cells there)
		char32_t Punctuation(unsigned char c)
		{
			switch (c)
			{
			case 0x84: return 0x201E; case 0x85: return 0x2026; case 0x8B: return 0x2039; case 0x9B: return 0x203A;
			case 0x91: return 0x2018; case 0x92: return 0x2019; case 0x93: return 0x201C; case 0x94: return 0x201D;
			case 0x96: return 0x2013; case 0x97: return 0x2014;
			default: return 0;
			}
		}

		char32_t Cp1251(unsigned char c)
		{
			if (c >= 0xC0)
				return 0x410 + (c - 0xC0);
			switch (c)
			{
			case 0xA8: return 0x401; case 0xB8: return 0x451; // Ё ё
			case 0xAA: return 0x404; case 0xBA: return 0x454; // Є є
			case 0xAF: return 0x407; case 0xBF: return 0x457; // Ї ї
			case 0xB2: return 0x406; case 0xB3: return 0x456; // І і
			case 0xA1: return 0x40E; case 0xA2: return 0x45E; // Ў ў
			case 0xA5: return 0x490; case 0xB4: return 0x491; // Ґ ґ
			case 0xB9: return 0x2116; // №
			default: return Punctuation(c);
			}
		}

		// Georgian: the 33 letters of Mkhedruli U+10D0..U+10F0 in the bytes 0xC0..0xE0, Windows-1252 for the rest
		char32_t Georgian(unsigned char c)
		{
			if (c >= 0xC0 && c <= 0xE0)
				return 0x10D0 + (c - 0xC0);
			return Punctuation(c);
		}
	}

	bool ParseTextEncoding(const std::string& name, TextEncoding& encoding)
	{
		if (name == "cp1251" || name == "windows-1251")
			encoding = TextEncoding::Cp1251;
		else if (name == "cp1257" || name == "windows-1257")
			encoding = TextEncoding::Cp1257;
		else if (name == "geo" || name == "georgian")
			encoding = TextEncoding::Georgian;
		else
			return false;
		return true;
	}

	char32_t TextByteToUnicode(TextEncoding encoding, unsigned char c)
	{
		if (c < 0x80)
			return 0;
		char32_t cp = 0;
		switch (encoding)
		{
		case TextEncoding::Cp1251: cp = Cp1251(c); break;
		case TextEncoding::Cp1257: cp = Cp1257[c - 0x80]; break;
		case TextEncoding::Georgian: cp = Georgian(c); break;
		}
		return cp == c ? 0 : cp; // a letter the font already has at this byte stays its own
	}

	char32_t TextCapitalOf(char32_t cp)
	{
		if (cp >= 0x430 && cp <= 0x44F)
			return cp - 0x20; // а-я
		if (cp >= 0x450 && cp <= 0x45F)
			return cp - 0x50; // ѐ ё ђ ... є ... і ї ... ў џ
		if (cp == 0x491)
			return 0x490; // ґ
		// Latin Extended-A comes in pairs: the lower case is the odd code point in 0x100-0x137 and 0x14A-0x177, the even one
		// in 0x139-0x148 and 0x179-0x17E (ļ ņ ž ...); ı (0x131) has no capital of this pair
		if ((cp >= 0x100 && cp <= 0x137 && cp != 0x131 && (cp & 1)) || (cp >= 0x14A && cp <= 0x177 && (cp & 1)) ||
			(cp >= 0x13A && cp <= 0x148 && !(cp & 1)) || (cp >= 0x17A && cp <= 0x17E && !(cp & 1)))
			return cp - 1;
		return cp;
	}
}
