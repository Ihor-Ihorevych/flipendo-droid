#include "Precomp.h"
#include "KW.h"
#include "KWGame.h"
#include "Engine.h"
#include "Package/PackageManager.h"
#include "Packages/Core/UClass.h"
#include "Packages/Core/UFunction.h"
#include "Packages/Core/Properties/UProperty.h"
#include "Packages/Engine/Resources/UFont.h"
#include "Render/RenderSubsystem.h"
#include "VM/ExpressionValue.h"
#include "VM/Frame.h"
#include <algorithm>
#include <cstring>

// Line breaks for text without spaces (the Chinese translation, --text-encoding=utf8). The games and the engine break a line at a
// space only; Chinese may break between any two characters, except before closing and after opening punctuation. Not a port:
// the original games have no such text. The breaking itself needs no game data and is unit tested (src/tests/TestKWTextWrap.cpp).

namespace KW
{
	bool IsWideCharacter(char32_t c)
	{
		return (c >= 0x2E80 && c <= 0x303F) || (c >= 0x3400 && c <= 0x4DBF) || (c >= 0x4E00 && c <= 0x9FFF) ||
			(c >= 0xF900 && c <= 0xFAFF) || (c >= 0xFF00 && c <= 0xFF60);
	}

	bool LineBreakAllowed(char32_t previous, char32_t next)
	{
		static const std::u32string notFirst = U"\u3001\u3002\uFF0C\uFF0E\uFF1A\uFF1B\uFF1F\uFF01\uFF09\u300B\u3009\u300D\u300F\u3011\u3015\u2026\u2014\u00B7\uFF5E,.:;?!)]}>%"; // 、。，．：；？！）》〉」』】〕…—·～
		static const std::u32string notLast = U"\uFF08\u300A\u3008\u300C\u300E\u3010\u3014([{<"; // （《〈「『【〔
		static const std::u32string quotes = U"\"'\u201C\u201D\u2018\u2019`"; // “”‘’
		if (!IsWideCharacter(previous) && !IsWideCharacter(next))
			return false;
		return notFirst.find(next) == std::u32string::npos && notLast.find(previous) == std::u32string::npos &&
			quotes.find(previous) == std::u32string::npos && quotes.find(next) == std::u32string::npos;
	}

	namespace
	{
		// The UTF-8 character at pos, which moves on to the next one. A byte that starts no character is returned as it is.
		char32_t NextCharacter(const std::string& text, size_t& pos)
		{
			const unsigned char lead = (unsigned char)text[pos];
			const size_t length = lead >= 0xF0 ? 4 : lead >= 0xE0 ? 3 : lead >= 0xC0 ? 2 : 1;
			if (length == 1 || pos + length > text.size())
				return (unsigned char)text[pos++];
			char32_t c = lead & (0x7F >> length);
			for (size_t i = 1; i < length; i++)
				c = (c << 6) | ((unsigned char)text[pos + i] & 0x3F);
			pos += length;
			return c;
		}

		// Every wide character is three bytes long in UTF-8, the first one 0xE2..0xEF
		bool MayHaveWideCharacters(const std::string& text)
		{
			return std::any_of(text.begin(), text.end(), [](char c) { return (unsigned char)c >= 0xE2; });
		}
	}

	std::vector<std::string> SplitWideText(const std::string& text)
	{
		if (!MayHaveWideCharacters(text))
			return { text };
		std::vector<std::string> pieces;
		size_t start = 0, pos = 0;
		char32_t previous = 0;
		while (pos < text.size())
		{
			const size_t here = pos;
			const char32_t c = NextCharacter(text, pos);
			if (previous && LineBreakAllowed(previous, c))
			{
				pieces.push_back(text.substr(start, here - start));
				start = here;
			}
			previous = c;
		}
		pieces.push_back(text.substr(start));
		return pieces;
	}

	std::string WrapWideText(const std::string& text, float width, const std::function<float(const std::string&)>& measure)
	{
		if (!MayHaveWideCharacters(text) || width <= 0.0f)
			return text;
		std::string result, line;
		size_t pos = 0;
		auto newLine = [&] { result += line; result += "\\n"; line.clear(); };
		while (pos < text.size())
		{
			// The text's own line breaks, written as \n or as the character 13
			if (text.compare(pos, 2, "\\n") == 0 || text[pos] == '\r')
			{
				pos += text[pos] == '\r' ? 1 : 2;
				newLine();
				continue;
			}
			if (text[pos] == ' ')
			{
				line += ' ';
				pos++;
				continue;
			}
			size_t end = std::min(std::min(text.find(' ', pos), text.find('\r', pos)), std::min(text.find("\\n", pos), text.size()));
			for (const std::string& piece : SplitWideText(text.substr(pos, end - pos)))
			{
				if (!line.empty() && measure(line + piece) > width)
				{
					while (!line.empty() && line.back() == ' ')
						line.pop_back();
					newLine();
				}
				line += piece;
			}
			pos = end;
		}
		return result + line;
	}

	namespace
	{
		constexpr size_t MaxFonts = 10; // UWindowRootWindow.Fonts
		UFunction* PaintTextArea = nullptr;

		size_t ArraySize(UObject* self, const char* name)
		{
			size_t size = 0;
			for (UProperty* prop : self->Class->Properties)
			{
				if (prop->Name == name)
					size = prop->ArrayDimension;
			}
			return size;
		}

		// UWindowWrappedTextArea.Paint draws its text with UWindowWindow.WrapClipText, which breaks at spaces and at \n: for the
		// call the texts get a \n where a line is full.
		void NPaintTextArea(UObject* self, ExpressionValue* args)
		{
			UObject* root = ObjectProperty(self, "Root");
			const int fontIndex = self->Value<int>(LastPropertyOffset(self->Class, "Font")); // the base class has one too
			UFont* font = root && fontIndex >= 0 && (size_t)fontIndex < MaxFonts ?
				UObject::TryCast<UFont>((&root->Value<UObject*>(root->GetPropertyDataOffset("Fonts")))[fontIndex]) : nullptr;
			std::vector<std::pair<std::string*, std::string>> changed;
			if (font)
			{
				const float scale = std::max(root->Value<float>(root->GetPropertyDataOffset("GUIScale")), 0.01f);
				auto measure = [&](const std::string& text) { return engine->render->GetTextSize(font, text).x / scale; };
				// the script starts the first line at 2 and measures every word with a space behind it
				const float width = self->Value<float>(self->GetPropertyDataOffset("WinWidth")) - 2.0f - measure(" ");
				std::string* texts = &self->Value<std::string>(self->GetPropertyDataOffset("TextArea"));
				for (size_t i = 0, count = ArraySize(self, "TextArea"); i < count; i++)
				{
					if (texts[i].empty() || !MayHaveWideCharacters(texts[i]))
						continue;
					changed.push_back({ &texts[i], texts[i] });
					texts[i] = WrapWideText(texts[i], width, measure);
				}
			}
			Frame::Call(PaintTextArea, self, ArrayView<ExpressionValue>(args, 3));
			for (auto& entry : changed)
				*entry.first = entry.second;
		}
	}

	void WrapMenuText()
	{
		if (PaintTextArea || UFont::ByteText || !UFont::ExtraGlyph)
			return;
		PaintTextArea = WrapScriptFunction(engine->packages->FindClass("UWindow.UWindowWrappedTextArea"), nullptr, "Paint", &NPaintTextArea);
	}
}
