#include "Precomp.h"
#include "Test.h"
#include "KW.h"

// KW::TextByteToUnicode / TextCapitalOf / ParseTextEncoding: the single-byte encodings of the translated texts.

TEST(TextEncoding_ParsesTheFlagValues)
{
	KW::TextEncoding e = KW::TextEncoding::Cp1251;
	CHECK(KW::ParseTextEncoding("cp1257", e));
	CHECK(e == KW::TextEncoding::Cp1257);
	CHECK(KW::ParseTextEncoding("cp1250", e));
	CHECK(e == KW::TextEncoding::Cp1250);
	CHECK(KW::ParseTextEncoding("geo", e));
	CHECK(e == KW::TextEncoding::Georgian);
	CHECK(KW::ParseTextEncoding("cp1251", e));
	CHECK(e == KW::TextEncoding::Cp1251);
	CHECK(!KW::ParseTextEncoding("koi8", e));
	CHECK(e == KW::TextEncoding::Cp1251);
	CHECK(KW::ParseTextEncoding("utf8", e));
	CHECK(e == KW::TextEncoding::Utf8);
}

TEST(TextEncoding_AsciiIsNeverRemapped)
{
	for (unsigned c = 0; c < 0x80; c++)
	{
		CHECK_EQ((int)KW::TextByteToUnicode(KW::TextEncoding::Cp1251, (unsigned char)c), 0);
		CHECK_EQ((int)KW::TextByteToUnicode(KW::TextEncoding::Cp1257, (unsigned char)c), 0);
		CHECK_EQ((int)KW::TextByteToUnicode(KW::TextEncoding::Georgian, (unsigned char)c), 0);
		CHECK_EQ((int)KW::TextByteToUnicode(KW::TextEncoding::Utf8, (unsigned char)(c + 0x80)), 0); // its characters are code points
	}
}

TEST(TextEncoding_Cyrillic1251)
{
	using E = KW::TextEncoding;
	CHECK_EQ((int)KW::TextByteToUnicode(E::Cp1251, 0xC0), 0x410); // А
	CHECK_EQ((int)KW::TextByteToUnicode(E::Cp1251, 0xFF), 0x44F); // я
	CHECK_EQ((int)KW::TextByteToUnicode(E::Cp1251, 0xA8), 0x401); // Ё
	CHECK_EQ((int)KW::TextByteToUnicode(E::Cp1251, 0xB3), 0x456); // і
	CHECK_EQ((int)KW::TextByteToUnicode(E::Cp1251, 0xA2), 0x45E); // ў
	CHECK_EQ((int)KW::TextByteToUnicode(E::Cp1251, 0xB4), 0x491); // ґ
	CHECK_EQ((int)KW::TextByteToUnicode(E::Cp1251, 0x93), 0x201C); // “
	CHECK_EQ((int)KW::TextByteToUnicode(E::Cp1251, 0xA9), 0); // © stays the font's own
}

TEST(TextEncoding_LatvianLetters1257)
{
	using E = KW::TextEncoding;
	// the eleven letters of the Latvian alphabet beyond Latin-1, capitals then small
	const unsigned char capitals[] = { 0xC2, 0xC8, 0xC7, 0xCC, 0xCE, 0xCD, 0xCF, 0xD2, 0xD0, 0xDB, 0xDE };
	const int capitalCodes[] = { 0x100, 0x10C, 0x112, 0x122, 0x12A, 0x136, 0x13B, 0x145, 0x160, 0x16A, 0x17D }; // Ā Č Ē Ģ Ī Ķ Ļ Ņ Š Ū Ž
	for (size_t i = 0; i < sizeof(capitals); i++)
	{
		CHECK_EQ((int)KW::TextByteToUnicode(E::Cp1257, capitals[i]), capitalCodes[i]);
		CHECK_EQ((int)KW::TextByteToUnicode(E::Cp1257, (unsigned char)(capitals[i] + 0x20)), capitalCodes[i] + 1); // the small letter is the next code point
	}
}

TEST(TextEncoding_Cp1257KeepsLatin1WhereTheFontHasIt)
{
	using E = KW::TextEncoding;
	CHECK_EQ((int)KW::TextByteToUnicode(E::Cp1257, 0xE4), 0); // ä
	CHECK_EQ((int)KW::TextByteToUnicode(E::Cp1257, 0xF6), 0); // ö
	CHECK_EQ((int)KW::TextByteToUnicode(E::Cp1257, 0xDC), 0); // Ü
	CHECK_EQ((int)KW::TextByteToUnicode(E::Cp1257, 0xDF), 0); // ß
	CHECK_EQ((int)KW::TextByteToUnicode(E::Cp1257, 0xA9), 0); // ©
	CHECK_EQ((int)KW::TextByteToUnicode(E::Cp1257, 0x92), 0x2019); // ’ is not in the font textures
	CHECK_EQ((int)KW::TextByteToUnicode(E::Cp1257, 0x81), 0); // undefined
}

TEST(TextEncoding_SlovenianLetters1250)
{
	using E = KW::TextEncoding;
	// č š ž and their capitals (Windows-1250 puts č at the byte that is è in Latin-1)
	CHECK_EQ((int)KW::TextByteToUnicode(E::Cp1250, 0xE8), 0x10D); // č
	CHECK_EQ((int)KW::TextByteToUnicode(E::Cp1250, 0xC8), 0x10C); // Č
	CHECK_EQ((int)KW::TextByteToUnicode(E::Cp1250, 0x9A), 0x161); // š is not in the font textures (0x80..0x9F are empty cells)
	CHECK_EQ((int)KW::TextByteToUnicode(E::Cp1250, 0x8A), 0x160); // Š
	CHECK_EQ((int)KW::TextByteToUnicode(E::Cp1250, 0x9E), 0x17E); // ž
	CHECK_EQ((int)KW::TextByteToUnicode(E::Cp1250, 0x8E), 0x17D); // Ž
	CHECK_EQ((int)KW::TextByteToUnicode(E::Cp1250, 0xE9), 0); // é stays the font's own
	CHECK_EQ((int)KW::TextByteToUnicode(E::Cp1250, 0x81), 0); // undefined
	CHECK_EQ((int)KW::TextCapitalOf(0x10D), 0x10C); // č -> Č for fonts that draw capitals only
	CHECK_EQ((int)KW::TextCapitalOf(0x161), 0x160);
	CHECK_EQ((int)KW::TextCapitalOf(0x17E), 0x17D);
}

TEST(TextEncoding_GeorgianAlphabet)
{
	using E = KW::TextEncoding;
	CHECK_EQ((int)KW::TextByteToUnicode(E::Georgian, 0xC0), 0x10D0); // ა
	CHECK_EQ((int)KW::TextByteToUnicode(E::Georgian, 0xE0), 0x10F0); // ჰ, the 33rd letter
	CHECK_EQ((int)KW::TextByteToUnicode(E::Georgian, 0xBF), 0); // neighbours stay Latin-1
	CHECK_EQ((int)KW::TextByteToUnicode(E::Georgian, 0xE1), 0);
	CHECK_EQ((int)KW::TextByteToUnicode(E::Georgian, 0x94), 0x201D); // ” for the quotes
	for (unsigned c = 0xC0; c <= 0xE0; c++)
		CHECK_EQ((int)KW::TextByteToUnicode(E::Georgian, (unsigned char)c), 0x10D0 + (int)(c - 0xC0));
}

TEST(TextEncoding_CapitalsForCapitalsOnlyFonts)
{
	CHECK_EQ((int)KW::TextCapitalOf(0x430), 0x410); // а -> А
	CHECK_EQ((int)KW::TextCapitalOf(0x44F), 0x42F); // я -> Я
	CHECK_EQ((int)KW::TextCapitalOf(0x451), 0x401); // ё -> Ё
	CHECK_EQ((int)KW::TextCapitalOf(0x454), 0x404); // є -> Є
	CHECK_EQ((int)KW::TextCapitalOf(0x456), 0x406); // і -> І
	CHECK_EQ((int)KW::TextCapitalOf(0x45E), 0x40E); // ў -> Ў
	CHECK_EQ((int)KW::TextCapitalOf(0x491), 0x490); // ґ -> Ґ
	CHECK_EQ((int)KW::TextCapitalOf(0x101), 0x100); // ā -> Ā
	CHECK_EQ((int)KW::TextCapitalOf(0x10D), 0x10C); // č -> Č
	CHECK_EQ((int)KW::TextCapitalOf(0x123), 0x122); // ģ -> Ģ
	CHECK_EQ((int)KW::TextCapitalOf(0x13C), 0x13B); // ļ -> Ļ (the even one is the small one here)
	CHECK_EQ((int)KW::TextCapitalOf(0x146), 0x145); // ņ -> Ņ
	CHECK_EQ((int)KW::TextCapitalOf(0x161), 0x160); // š -> Š
	CHECK_EQ((int)KW::TextCapitalOf(0x17E), 0x17D); // ž -> Ž
	CHECK_EQ((int)KW::TextCapitalOf(0x100), 0x100); // a capital stays
	CHECK_EQ((int)KW::TextCapitalOf(0x13B), 0x13B);
	CHECK_EQ((int)KW::TextCapitalOf(0x10D0), 0x10D0); // Georgian has no case
}
