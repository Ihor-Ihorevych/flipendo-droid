// Browser build: the widgets' resource loader. The page puts the fonts in /fonts (Noto Sans); the engine's own UI only needs them
// for its launcher widgets, the game draws its text itself.
#include "surrealwidgets/core/resourcedata.h"
#include <fstream>
#include <stdexcept>

static std::vector<uint8_t> ReadAllBytesFile(const std::string& filename)
{
	std::ifstream file(filename, std::ios::binary | std::ios::ate);
	if (!file)
		throw std::runtime_error("Could not open: " + filename);
	std::streamsize size = file.tellg();
	file.seekg(0, std::ios::beg);
	std::vector<uint8_t> buffer(size);
	if (!file.read(reinterpret_cast<char*>(buffer.data()), size))
		throw std::runtime_error("Could not read: " + filename);
	return buffer;
}

std::vector<SingleFontData> ResourceData::LoadSystemFont()
{
	return { SingleFontData{ReadAllBytesFile("/fonts/NotoSans-Regular.ttf"), ""} };
}

std::vector<SingleFontData> ResourceData::LoadMonospaceSystemFont()
{
	return { SingleFontData{ReadAllBytesFile("/fonts/NotoSans-Regular.ttf"), ""} };
}

double ResourceData::GetSystemFontSize()
{
	return 11.0;
}

class ResourceLoaderWeb : public ResourceLoader
{
public:
	std::vector<SingleFontData> LoadFont(const std::string& name) override
	{
		if (name == "system" || name == "monospace")
			return ResourceData::LoadSystemFont();
		return { SingleFontData{ReadAllBytesFile(name + ".ttf"), ""} };
	}

	std::vector<uint8_t> ReadAllBytes(const std::string& filename) override
	{
		return ReadAllBytesFile(filename);
	}
};

static std::unique_ptr<ResourceLoader>& GetLoader()
{
	static std::unique_ptr<ResourceLoader> loader = std::make_unique<ResourceLoaderWeb>();
	return loader;
}

ResourceLoader* ResourceLoader::Get()
{
	return GetLoader().get();
}

void ResourceLoader::Set(std::unique_ptr<ResourceLoader> instance)
{
	GetLoader() = std::move(instance);
}
