#include "Precomp.h"
#include "HP1.h"
#include "KW.h"
#include "Engine.h"
#include "Package/Package.h"
#include "Package/PackageManager.h"
#include "Packages/Core/UClass.h"
#include "Packages/Engine/Resources/UFont.h"
#include "Packages/Engine/Resources/UPalette.h"
#include "Packages/Engine/Resources/Textures/UTexture.h"
#include "Packages/Engine/UViewport.h"
#include "Utils/CommandLine.h"
#include "Utils/File.h"
#include "Utils/Logger.h"
#include "miniz/miniz.h"
#include <algorithm>
#include <cmath>
#include <cstdlib>
#include <filesystem>
#include <fstream>
#include <map>
#include <vector>

// The library is a single C file shipped with SurrealEngine (Thirdparty/schrift) that nothing else compiles. Its names (Point,
// Line, ...) clash with the engine's, so it lives in a namespace of its own; the C headers it includes are already in.
#include <assert.h>
#include <errno.h>
#include <math.h>
#include <stdint.h>
#include <stdlib.h>
#include <string.h>
// (an elaborated "struct Point" inside a namespace still finds the engine's Point, so the six types are renamed too)
#define Point SchriftPoint
#define Line SchriftLine
#define Curve SchriftCurve
#define Cell SchriftCell
#define Outline SchriftOutline
#define Raster SchriftRaster
namespace Schrift
{
#include "schrift/schrift.cpp"
}
#undef Point
#undef Line
#undef Curve
#undef Cell
#undef Outline
#undef Raster
using namespace Schrift;

// A text translation with letters the game's fonts lack (--text-encoding=cp1251|cp1257|geo, or --cyrillic for cp1251): HP1 and
// HP2 have no Cyrillic, Latvian or Georgian in their fonts. The translation's text files are single-byte (Windows-1251 for
// Russian, Ukrainian and Belarusian, Windows-1257 for Latvian, Windows-1250 for Slovenian, a table of our own for Georgian: KWTextEncoding.cpp), so the
// bytes the fonts show wrongly (0xC0..0xFF and a few more) stand for those letters. The game's fonts are textures with Latin
// glyphs only; for those bytes the font gets glyphs drawn here from Noto Sans and Noto Sans Georgian (SurrealEngine.pk3, SIL
// Open Font License), sized and coloured after the font's own 'A' so they sit on its baseline in its colours. Not a port of anything
// in the original game (a localized release shipped redrawn font textures instead).
//
// Chinese (--text-encoding=utf8) is thousands of characters, too fine to read as masked pixels of the 640x480 canvas: each one is
// drawn from Noto Sans SC (resources/noto, a subset: tools/texts/subset_font.py) when a text first needs it, anti-aliased, as large
// as it is on the screen (WideGlyph). Its line breaks: src/knowwonder/KWTextWrap.cpp.

namespace HP1
{
	namespace
	{
		KW::TextEncoding Encoding = KW::TextEncoding::Cp1251;

		char32_t ByteToUnicode(unsigned char c)
		{
			return KW::TextByteToUnicode(Encoding, c);
		}

		std::vector<uint8_t> TtfData, GeorgianData, ChineseData;
		SFT_Font* TtfFont = nullptr;
		SFT_Font* GeorgianFont = nullptr;
		SFT_Font* ChineseFont = nullptr;
		bool TtfTried = false, GeorgianTried = false, ChineseTried = false;

		bool ReadFile(const std::string& path, std::vector<uint8_t>& out)
		{
			std::ifstream file(path, std::ios::binary | std::ios::ate);
			if (!file)
				return false;
			std::streamsize size = file.tellg();
			if (size <= 0)
				return false;
			file.seekg(0);
			out.resize((size_t)size);
			return (bool)file.read((char*)out.data(), size);
		}

		bool ReadFromPk3(const std::string& pk3, const char* name, std::vector<uint8_t>& out)
		{
			mz_zip_archive zip = {};
			if (!mz_zip_reader_init_file(&zip, pk3.c_str(), 0))
				return false;
			size_t size = 0;
			void* data = mz_zip_reader_extract_file_to_heap(&zip, name, &size, 0);
			bool ok = data && size > 0;
			if (ok)
				out.assign((uint8_t*)data, (uint8_t*)data + size);
			if (data)
				mz_free(data);
			mz_zip_reader_end(&zip);
			return ok;
		}

		// A font of SurrealEngine.pk3 (noto/<name>) or of the noto folder next to the exe, else one of the system's
		SFT_Font* LoadFont(const char* name, std::vector<const char*> systemPaths, std::vector<uint8_t>& data)
		{
			std::vector<std::string> pk3s;
			if (const char* home = std::getenv("HOME"))
				pk3s.push_back(std::string(home) + "/.surrealengine/SurrealEngine.pk3");
			pk3s.push_back((std::filesystem::path(OS::executable_path()) / "SurrealEngine.pk3").string()); // desktop: next to the exe
			pk3s.push_back("SurrealEngine.pk3");
			for (const std::string& pk3 : pk3s)
			{
				if (ReadFromPk3(pk3, (std::string("noto/") + name).c_str(), data))
					break;
			}
			const std::filesystem::path exeFolder = OS::executable_path();
			for (const char* folder : { "noto", "../Resources/noto" }) // the second one: inside the macOS app
			{
				if (data.empty())
					ReadFile((exeFolder / folder / name).string(), data);
			}
			if (data.empty())
			{
				for (const char* path : systemPaths)
				{
					if (ReadFile(path, data))
						break;
				}
			}
			return data.empty() ? nullptr : sft_loadmem(data.data(), data.size());
		}

		SFT_Font* LoadTtf()
		{
			if (TtfTried)
				return TtfFont;
			TtfTried = true;
			TtfFont = LoadFont("NotoSans-Regular.ttf", { "/system/fonts/NotoSans-Regular.ttf", "/system/fonts/Roboto-Regular.ttf" }, TtfData);
			LogMessage(std::string("Text glyphs: ") + (TtfFont ? "Noto Sans loaded" : "no TrueType font found, the translated letters stay blank"));
			return TtfFont;
		}

		SFT_Font* LoadGeorgian()
		{
			if (GeorgianTried)
				return GeorgianFont;
			GeorgianTried = true;
			GeorgianFont = LoadFont("NotoSansGeorgian-Regular.ttf", { "/system/fonts/NotoSansGeorgian-Regular.ttf" }, GeorgianData);
			LogMessage(std::string("Georgian glyphs: ") + (GeorgianFont ? "Noto Sans Georgian loaded" : "no Georgian font found, Georgian text stays blank"));
			return GeorgianFont;
		}

		// libschrift reads TrueType outlines only, not the CFF ones or the collections most systems have their Chinese in
		SFT_Font* LoadChinese()
		{
			if (ChineseTried)
				return ChineseFont;
			ChineseTried = true;
			ChineseFont = LoadFont("NotoSansSC-Regular.ttf", { "C:/Windows/Fonts/simhei.ttf" }, ChineseData);
			LogMessage(std::string("Chinese glyphs: ") + (ChineseFont ? "font loaded" : "no Chinese font found, Chinese text stays blank"));
			return ChineseFont;
		}

		// What a game font looks like, from its 'A'
		struct FontLook
		{
			int cellHeight = 16;
			int baseline = 13;   // row of the cell the letters stand on
			int capHeight = 10;  // cap height, without the outline
			int outline = 0;     // outline thickness in pixels (0: none)
			int padding = 1;     // empty columns a glyph cell has besides the ink
			uint8_t fill[3] = { 255, 255, 255 };
			uint8_t edge[3] = { 0, 0, 0 };
			bool upperOnly = false;
		};

		FontLook LookOf(const UFont* font)
		{
			FontLook look;
			FontGlyph a = font->GetGlyph('A');
			FontGlyph small = font->GetGlyph('a');
			look.upperOnly = small.Texture == a.Texture && small.StartU == a.StartU && small.StartV == a.StartV;
			if (!a.Texture || a.VSize <= 0)
				return look;
			look.cellHeight = a.VSize;
			look.baseline = (int)std::lround(a.VSize * 0.8f);
			look.capHeight = std::max((int)std::lround(a.VSize * 0.6f), 4);

			UTexture* tex = a.Texture;
			if (tex->UsedFormat != TextureFormat::P8 || tex->UsedMipmaps.empty() || !tex->Palette())
				return look;
			const UnrealMipmap& mip = tex->UsedMipmaps[0];
			const uint8_t* palette = (const uint8_t*)tex->Palette()->Colors.data();
			size_t paletteSize = tex->Palette()->Colors.size();

			int top = -1, bottom = -1, left = a.USize, right = -1;
			std::vector<int> counts(256, 0);
			for (int y = 0; y < a.VSize; y++)
			{
				for (int x = 0; x < a.USize; x++)
				{
					int u = a.StartU + x, v = a.StartV + y;
					if (u < 0 || v < 0 || u >= mip.Width || v >= mip.Height)
						continue;
					uint8_t index = mip.Data[(size_t)v * mip.Width + u];
					if (index == 0)
						continue;
					counts[index]++;
					if (top < 0)
						top = y;
					bottom = y;
					left = std::min(left, x);
					right = std::max(right, x);
				}
			}
			if (top < 0)
				return look;

			auto lum = [&](int i) { return (int)palette[i * 4] * 299 + (int)palette[i * 4 + 1] * 587 + (int)palette[i * 4 + 2] * 114; };
			int maxLum = 0, total = 0;
			for (int i = 1; i < 256 && (size_t)i < paletteSize; i++)
			{
				if (counts[i])
				{
					maxLum = std::max(maxLum, lum(i));
					total += counts[i];
				}
			}
			// the fill: the average of the bright pixels; an outline: dark pixels around them, when there are enough
			double fill[3] = {}, edge[3] = {};
			int fillCount = 0, edgeCount = 0;
			for (int i = 1; i < 256 && (size_t)i < paletteSize; i++)
			{
				if (!counts[i])
					continue;
				int l = lum(i);
				double* target = nullptr;
				if (l >= maxLum / 2)
				{
					target = fill;
					fillCount += counts[i];
				}
				else if (l < maxLum * 3 / 10)
				{
					target = edge;
					edgeCount += counts[i];
				}
				if (target)
				{
					for (int c = 0; c < 3; c++)
						target[c] += palette[i * 4 + c] * (double)counts[i];
				}
			}
			for (int c = 0; c < 3; c++)
			{
				if (fillCount)
					look.fill[c] = (uint8_t)std::clamp(fill[c] / fillCount, 0.0, 255.0);
				if (edgeCount)
					look.edge[c] = (uint8_t)std::clamp(edge[c] / edgeCount, 0.0, 255.0);
			}
			int inkHeight = bottom - top + 1;
			look.outline = edgeCount * 100 >= total * 15 ? std::max(1, (int)std::lround(inkHeight / 14.0)) : 0;
			look.baseline = bottom + 1 - look.outline;
			look.capHeight = std::max(inkHeight - 2 * look.outline, 4);
			look.padding = std::max(a.USize - (right - left + 1), 0);
			return look;
		}

		struct Atlas
		{
			UTexture* texture = nullptr;
			FontGlyph glyphs[256];
			bool built = false;
		};

		std::map<const UFont*, Atlas> Atlases;
		int AtlasCount = 0;

		// A transparent BGRA8 texture for glyphs; sizes are powers of two
		UTexture* NewGlyphTexture(int width, int height)
		{
			UClass* cls = engine->packages->FindClass("Engine.Texture");
			Package* transient = engine->packages->GetTransientPackage();
			if (!cls || !transient)
				return nullptr;
			UTexture* tex = UObject::Cast<UTexture>(transient->NewObject(NameString("FlipendoGlyphs" + std::to_string(AtlasCount++)), cls, ObjectFlags::Transient));
			if (!tex)
				return nullptr;
			auto bits = [](int v) { int b = 0; while ((1 << b) < v) b++; return b; };
			tex->USize() = width;
			tex->VSize() = height;
			tex->UBits() = (uint8_t)bits(width);
			tex->VBits() = (uint8_t)bits(height);
			tex->Palette() = nullptr;
			tex->UsedFormat = TextureFormat::BGRA8;
			UnrealMipmap mip;
			mip.Width = width;
			mip.Height = height;
			mip.UBits = bits(width);
			mip.VBits = bits(height);
			mip.Data.resize((size_t)width * height * 4);
			std::fill(mip.Data.begin(), mip.Data.end(), (uint8_t)0);
			tex->UsedMipmaps.push_back(std::move(mip));
			return tex;
		}

		void Build(const UFont* font, Atlas& atlas)
		{
			atlas.built = true;
			SFT_Font* ttf = LoadTtf();
			if (!ttf)
				return;
			FontLook look = LookOf(font);

			SFT sft = {};
			sft.font = ttf;
			sft.flags = SFT_DOWNWARD_Y;
			// the scale that gives Н (a capital with a flat top and bottom) the font's cap height
			sft.xScale = sft.yScale = 100.0;
			SFT_Glyph probe = 0;
			SFT_GMetrics probeMetrics = {};
			double em = look.capHeight / 0.714;
			if (sft_lookup(&sft, 0x41D, &probe) == 0 && sft_gmetrics(&sft, probe, &probeMetrics) == 0 && probeMetrics.minHeight > 0)
				em = look.capHeight * 100.0 / probeMetrics.minHeight;
			sft.xScale = sft.yScale = std::max(em, 6.0);

			// Georgian (Mkhedruli) has no capitals: its round letters stand about as tall as a lower-case Latin x-height, so
			// the Georgian font is scaled for ო (U+10DD) to reach four fifths of the cap height
			SFT georgian = {};
			if (Encoding == KW::TextEncoding::Georgian && LoadGeorgian())
			{
				georgian.font = GeorgianFont;
				georgian.flags = SFT_DOWNWARD_Y;
				georgian.xScale = georgian.yScale = 100.0;
				SFT_Glyph round = 0;
				SFT_GMetrics roundMetrics = {};
				double gem = look.capHeight / 0.714;
				if (sft_lookup(&georgian, 0x10DD, &round) == 0 && sft_gmetrics(&georgian, round, &roundMetrics) == 0 && roundMetrics.minHeight > 0)
					gem = look.capHeight * 0.8 * 100.0 / roundMetrics.minHeight;
				georgian.xScale = georgian.yScale = std::max(gem, 6.0);
			}

			struct Drawn
			{
				int byte;
				int width;     // cell width
				int inkX;      // where the coverage image starts in the cell
				int inkY;
				int imageWidth, imageHeight;
				std::vector<uint8_t> coverage;
			};
			std::vector<Drawn> drawn;
			for (int b = 0x80; b < 0x100; b++)
			{
				char32_t cp = ByteToUnicode((unsigned char)b);
				if (!cp)
					continue;
				if (look.upperOnly)
					cp = KW::TextCapitalOf(cp); // a capitals-only font: lowercase drawn as capitals, like its Latin
				const bool isGeorgian = cp >= 0x10D0 && cp <= 0x10FF;
				if (isGeorgian && !georgian.font)
					continue;
				const SFT& drawer = isGeorgian ? georgian : sft;
				SFT_Glyph glyph = 0;
				SFT_GMetrics metrics = {};
				if (sft_lookup(&drawer, cp, &glyph) != 0 || sft_gmetrics(&drawer, glyph, &metrics) != 0)
					continue;
				Drawn d;
				d.byte = b;
				d.imageWidth = (metrics.minWidth + 3) & ~3;
				d.imageHeight = metrics.minHeight;
				d.inkX = look.outline + look.padding / 2 + std::max((int)std::lround(metrics.leftSideBearing), 0);
				d.inkY = look.baseline + metrics.yOffset;
				d.width = std::max((int)std::lround(metrics.advanceWidth), d.inkX + metrics.minWidth) + 2 * look.outline + look.padding;
				if (d.imageWidth > 0 && d.imageHeight > 0)
				{
					d.coverage.resize((size_t)d.imageWidth * d.imageHeight);
					SFT_Image image = { d.coverage.data(), d.imageWidth, d.imageHeight };
					if (sft_render(&drawer, glyph, image) != 0)
						d.coverage.clear();
				}
				drawn.push_back(std::move(d));
			}
			if (drawn.empty())
				return;

			// one texture, the glyphs in rows
			int height = look.cellHeight;
			int width = 256;
			for (;;)
			{
				int x = 0, rows = 1;
				for (const Drawn& d : drawn)
				{
					if (x + d.width > width)
					{
						x = 0;
						rows++;
					}
					x += d.width + 1;
				}
				if (rows * (height + 1) <= width || width >= 2048)
					break;
				width *= 2;
			}
			std::vector<FontCharacter> cells(drawn.size());
			int x = 0, y = 0;
			for (size_t i = 0; i < drawn.size(); i++)
			{
				if (x + drawn[i].width > width)
				{
					x = 0;
					y += height + 1;
				}
				cells[i] = { x, y, drawn[i].width, height };
				x += drawn[i].width + 1;
			}
			int texHeight = 1;
			while (texHeight < y + height)
				texHeight *= 2;
			int texWidth = width;

			std::vector<uint8_t> pixels((size_t)texWidth * texHeight * 4, 0); // BGRA, transparent black
			auto put = [&](int px, int py, const uint8_t* rgb) {
				if (px < 0 || py < 0 || px >= texWidth || py >= texHeight)
					return;
				uint8_t* p = &pixels[((size_t)py * texWidth + px) * 4];
				p[0] = rgb[2];
				p[1] = rgb[1];
				p[2] = rgb[0];
				p[3] = 255;
			};
			for (size_t i = 0; i < drawn.size(); i++)
			{
				const Drawn& d = drawn[i];
				if (d.coverage.empty())
					continue;
				const FontCharacter& cell = cells[i];
				for (int pass = (look.outline ? 0 : 1); pass < 2; pass++)
				{
					for (int iy = 0; iy < d.imageHeight; iy++)
					{
						for (int ix = 0; ix < d.imageWidth; ix++)
						{
							if (d.coverage[(size_t)iy * d.imageWidth + ix] < 110)
								continue;
							int cx = d.inkX + ix, cy = d.inkY + iy;
							if (cx < 0 || cy < 0 || cx >= cell.USize || cy >= cell.VSize)
								continue;
							if (pass == 0)
							{
								for (int oy = -look.outline; oy <= look.outline; oy++)
								{
									for (int ox = -look.outline; ox <= look.outline; ox++)
									{
										int ex = cx + ox, ey = cy + oy;
										if (ex >= 0 && ey >= 0 && ex < cell.USize && ey < cell.VSize)
											put(cell.StartU + ex, cell.StartV + ey, look.edge);
									}
								}
							}
							else
							{
								put(cell.StartU + cx, cell.StartV + cy, look.fill);
							}
						}
					}
				}
			}

			UTexture* tex = NewGlyphTexture(texWidth, texHeight);
			if (!tex)
				return;
			std::copy(pixels.begin(), pixels.end(), tex->UsedMipmaps[0].Data.begin());
			atlas.texture = tex;
			for (size_t i = 0; i < drawn.size(); i++)
				atlas.glyphs[drawn[i].byte] = FontGlyph(tex, cells[i]);

			LogMessage("Text glyphs for font " + font->Name.ToString() + ": cell " + std::to_string(look.cellHeight) + ", cap " +
				std::to_string(look.capHeight) + ", outline " + std::to_string(look.outline) + (look.upperOnly ? ", capitals only" : "") +
				", " + std::to_string(drawn.size()) + " glyphs in " + std::to_string(texWidth) + "x" + std::to_string(texHeight));
		}

		// The Chinese characters of one game font at one screen scale
		struct WideAtlas
		{
			FontLook look;
			float scale = 1.0f; // texels per canvas unit
			double em = 12.0;   // font size in canvas units
			UTexture* page = nullptr; // the texture that still has room
			int x = 0, y = 0;         // where the next glyph goes in it
			std::map<uint32_t, FontGlyph> glyphs;
		};

		constexpr int WidePageSize = 512;
		std::map<std::pair<const UFont*, int>, WideAtlas> WideAtlases;

		void DrawWideGlyph(WideAtlas& atlas, uint32_t c, FontGlyph& result)
		{
			const FontLook& look = atlas.look;
			SFT sft = {};
			sft.font = ChineseFont;
			sft.flags = SFT_DOWNWARD_Y;
			sft.xScale = sft.yScale = atlas.em * atlas.scale;
			SFT_Glyph glyph = 0;
			SFT_GMetrics metrics = {};
			if (sft_lookup(&sft, c, &glyph) != 0 || glyph == 0 || sft_gmetrics(&sft, glyph, &metrics) != 0)
				return;

			FontCharacter cell;
			cell.USize = std::max((int)std::lround(metrics.advanceWidth / atlas.scale) + look.outline, 1);
			cell.VSize = look.cellHeight;
			const int width = std::min(std::max((int)std::lround(cell.USize * atlas.scale), 1), WidePageSize);
			const int height = std::min(std::max((int)std::lround(cell.VSize * atlas.scale), 1), WidePageSize);

			const int imageWidth = (metrics.minWidth + 3) & ~3, imageHeight = metrics.minHeight;
			std::vector<uint8_t> image((size_t)std::max(imageWidth, 0) * std::max(imageHeight, 0));
			if (!image.empty())
			{
				SFT_Image target = { image.data(), imageWidth, imageHeight };
				if (sft_render(&sft, glyph, target) != 0)
					return;
			}

			// the coverage in the cell: centred, on the baseline of the font's own letters
			std::vector<float> ink((size_t)width * height, 0.0f);
			const int inkX = (int)std::lround((width - metrics.advanceWidth) * 0.5 + metrics.leftSideBearing);
			const int inkY = (int)std::lround(look.baseline * atlas.scale) + metrics.yOffset;
			for (int y = 0; y < imageHeight; y++)
			{
				for (int x = 0; x < imageWidth; x++)
				{
					const int cx = inkX + x, cy = inkY + y;
					if (cx >= 0 && cy >= 0 && cx < width && cy < height)
						ink[(size_t)cy * width + cx] = image[(size_t)y * imageWidth + x] / 255.0f;
				}
			}
			// the outline: the ink spread by the outline's thickness
			std::vector<float> edge = ink;
			if (look.outline > 0)
			{
				const float radius = look.outline * atlas.scale;
				const int reach = (int)std::ceil(radius);
				for (int y = 0; y < height; y++)
				{
					for (int x = 0; x < width; x++)
					{
						const float value = ink[(size_t)y * width + x];
						if (value <= 0.0f)
							continue;
						for (int oy = -reach; oy <= reach; oy++)
						{
							for (int ox = -reach; ox <= reach; ox++)
							{
								const int ex = x + ox, ey = y + oy;
								if (ex < 0 || ey < 0 || ex >= width || ey >= height)
									continue;
								const float cover = std::clamp(radius + 0.5f - std::sqrt((float)(ox * ox + oy * oy)), 0.0f, 1.0f);
								float& target = edge[(size_t)ey * width + ex];
								target = std::max(target, value * cover);
							}
						}
					}
				}
			}

			if (atlas.x + width > WidePageSize)
			{
				atlas.x = 0;
				atlas.y += height + 1;
			}
			if (!atlas.page || atlas.y + height > WidePageSize)
			{
				atlas.page = NewGlyphTexture(WidePageSize, WidePageSize);
				atlas.x = atlas.y = 0;
			}
			if (!atlas.page)
				return;
			cell.StartU = atlas.x;
			cell.StartV = atlas.y;
			atlas.x += width + 1;

			auto& pixels = atlas.page->UsedMipmaps[0].Data;
			for (int y = 0; y < height; y++)
			{
				for (int x = 0; x < width; x++)
				{
					const float fill = ink[(size_t)y * width + x];
					const float behind = edge[(size_t)y * width + x] * (1.0f - fill);
					uint8_t* p = &pixels[((size_t)(cell.StartV + y) * WidePageSize + cell.StartU + x) * 4]; // BGRA, premultiplied
					for (int channel = 0; channel < 3; channel++)
						p[2 - channel] = (uint8_t)std::lround(look.fill[channel] * fill + look.edge[channel] * behind);
					p[3] = (uint8_t)std::lround(std::min(fill + behind, 1.0f) * 255.0f);
				}
			}
			atlas.page->TextureModified = true;

			result = FontGlyph(atlas.page, cell);
			result.TexUSize = width;
			result.TexVSize = height;
			result.Smooth = true;
		}

		// The characters of UTF-8 text that are not Latin-1, and the middle dot, which the Chinese text uses in names
		FontGlyph WideGlyph(const UFont* font, uint32_t c)
		{
			if ((c < 0x100 && c != 0xB7) || !LoadChinese())
				return {};
			const float scale = std::clamp(engine->viewport ? KW::CanvasUIScale(engine->viewport->ViewportHeight()) : 1.0f, 1.0f, 4.0f);
			auto [it, created] = WideAtlases.try_emplace({ font, (int)std::lround(scale * 100.0f) });
			WideAtlas& atlas = it->second;
			if (created)
			{
				atlas.look = LookOf(font);
				atlas.scale = scale;
				// a character stands from 0.88 em above the baseline to 0.12 em below: a little taller than the capitals, inside the cell
				const FontLook& look = atlas.look;
				atlas.em = std::max(look.capHeight / 0.72, 8.0);
				atlas.em = std::min(atlas.em, std::max(look.baseline - look.outline, 6) / 0.86);
				LogMessage("Chinese glyphs for font " + font->Name.ToString() + ": cell " + std::to_string(look.cellHeight) + ", cap " +
					std::to_string(look.capHeight) + ", outline " + std::to_string(look.outline) + ", size " + std::to_string(atlas.em) + ", scale " + std::to_string(scale));
			}
			auto [glyph, missing] = atlas.glyphs.try_emplace(c);
			if (missing)
				DrawWideGlyph(atlas, c, glyph->second);
			return glyph->second;
		}

		FontGlyph CyrillicGlyph(const UFont* font, uint32_t code)
		{
			if (code < 0x80 || code > 0xFF || !ByteToUnicode((unsigned char)code))
				return {};
			const unsigned char c = (unsigned char)code;
			Atlas& atlas = Atlases[font];
			if (!atlas.built)
				Build(font, atlas);
			return atlas.glyphs[c];
		}
	}

	void InitCyrillic()
	{
		static bool done = false;
		if (done)
			return;
		done = true;
#ifdef __ANDROID__
		// the texts are 8-bit here (IniFile narrows the UTF-16 ones): a code point is a byte, drawn from the font page of that byte
		UFont::ByteText = true;
#endif
		// --text-encoding=cp1251|cp1257|cp1250|geo|utf8 (the launcher writes the one of the installed translation); --cyrillic is cp1251
		bool on = false;
		if (commandline && commandline->HasArg("", "--cyrillic"))
			on = true;
		if (commandline && commandline->HasArg("", "--text-encoding"))
		{
			std::string name = commandline->GetArg("", "--text-encoding");
			if (KW::ParseTextEncoding(name, Encoding))
				on = true;
			else
				LogMessage("Text encoding: unknown '" + name + "' (cp1251, cp1257, cp1250, geo or utf8)");
		}
		if (on && Encoding == KW::TextEncoding::Utf8)
		{
			UFont::ExtraGlyph = &WideGlyph;
			UFont::ByteText = false;
			LogMessage("Text encoding: UTF-8 (Chinese), glyphs from Noto Sans SC");
		}
		else if (on)
		{
			UFont::ExtraGlyph = &CyrillicGlyph;
			UFont::ByteText = true; // the texts are 8-bit: a code point is a byte
			LogMessage(std::string("Text encoding: ") + (Encoding == KW::TextEncoding::Cp1257 ? "Windows-1257 (Latvian)" :
				Encoding == KW::TextEncoding::Cp1250 ? "Windows-1250 (Slovenian)" :
				Encoding == KW::TextEncoding::Georgian ? "Georgian byte table" : "Windows-1251 (Cyrillic)") + ", glyphs from Noto Sans");
		}
	}
}
