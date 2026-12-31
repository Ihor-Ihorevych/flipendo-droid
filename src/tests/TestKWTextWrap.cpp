#include "Precomp.h"
#include "Test.h"
#include "KW.h"

// KW::LineBreakAllowed / SplitWideText / WrapWideText: line breaks in the Chinese translation.

namespace
{
	std::string Utf8(const char8_t* text)
	{
		return reinterpret_cast<const char*>(text);
	}

	// Chinese characters are two columns wide, the others one
	float Columns(const std::string& text)
	{
		float width = 0.0f;
		for (size_t i = 0; i < text.size(); i++)
		{
			unsigned char c = (unsigned char)text[i];
			if (c < 0x80)
				width += 1.0f;
			else if (c >= 0xC0)
				width += 2.0f;
		}
		return width;
	}
}

TEST(TextWrap_BreaksBetweenChineseCharacters)
{
	CHECK(KW::LineBreakAllowed(U'\u4F60', U'\u597D')); // 你好
	CHECK(KW::LineBreakAllowed(U'\u6309', U'E')); // 按
	CHECK(KW::LineBreakAllowed(U'E', U'\u952E')); // 键
	CHECK(KW::LineBreakAllowed(U'\u3002', U'\u4F60')); // 。你
	CHECK(!KW::LineBreakAllowed(U'a', U'b'));
	CHECK(!KW::LineBreakAllowed(U'\u597D', U'\u3002')); // 好。
	CHECK(!KW::LineBreakAllowed(U'\uFF08', U'\u4F60')); // （你
	CHECK(!KW::LineBreakAllowed(U'\u597D', U'\u201D')); // 好”
	CHECK(!KW::LineBreakAllowed(U'\u201C', U'\u4F60')); // “你
}

TEST(TextWrap_SplitsOnlyWideText)
{
	CHECK_EQ(KW::SplitWideText("Hogwarts").size(), (size_t)1);
	CHECK_EQ(KW::SplitWideText(Utf8(u8"Flei\u00DFig")).size(), (size_t)1); // ß
	auto pieces = KW::SplitWideText(Utf8(u8"\u4F60\u597D\uFF0C\u54C8\u5229\uFF01")); // 你好，哈利！
	CHECK_EQ(pieces.size(), (size_t)4);
	if (pieces.size() == 4)
	{
		CHECK(pieces[1] == Utf8(u8"\u597D\uFF0C")); // 好，
		CHECK(pieces[3] == Utf8(u8"\u5229\uFF01")); // 利！
	}
	std::string joined;
	for (const std::string& piece : pieces)
		joined += piece;
	CHECK(joined == Utf8(u8"\u4F60\u597D\uFF0C\u54C8\u5229\uFF01")); // 你好，哈利！
}

TEST(TextWrap_MarksFullLines)
{
	CHECK(KW::WrapWideText("one two three", 4.0f, Columns) == "one two three"); // the menu breaks this itself
	CHECK(KW::WrapWideText(Utf8(u8"\u4E00\u4E8C\u4E09\u56DB\u4E94"), 4.0f, Columns) == Utf8(u8"\u4E00\u4E8C\\n\u4E09\u56DB\\n\u4E94")); // 一二三四五
	CHECK(KW::WrapWideText(Utf8(u8"\u4E00\u4E8C\u4E09\u3002"), 6.0f, Columns) == Utf8(u8"\u4E00\u4E8C\\n\u4E09\u3002")); // 一二三。 : 。 never starts a line
	CHECK(KW::WrapWideText(Utf8(u8"\u4E00\\n\u4E8C\u4E09\u56DB"), 4.0f, Columns) == Utf8(u8"\u4E00\\n\u4E8C\u4E09\\n\u56DB")); // 一二三四 : the text's own break stays
	CHECK(KW::WrapWideText(Utf8(u8"\u4E00\u4E8C Ron \u4E09"), 6.0f, Columns) == Utf8(u8"\u4E00\u4E8C\\nRon \u4E09")); // 一二三
}

TEST(TextWrap_SurvivesBrokenUtf8)
{
	std::string cut = Utf8(u8"\u4F60\u597D").substr(0, 5); // 你好
	std::string joined;
	for (const std::string& piece : KW::SplitWideText(cut))
		joined += piece;
	CHECK(joined == cut);
}
