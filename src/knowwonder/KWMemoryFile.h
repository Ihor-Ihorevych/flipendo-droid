#pragma once

#include "Utils/File.h"
#include "Utils/Exception.h"
#include <cstring>
#include <memory>
#include <vector>

namespace KW
{
	using FileBytes = std::shared_ptr<std::vector<uint8_t>>;

	// A File over bytes in memory. PackageStream reads and writes a few bytes at a time, and each of those is a system call
	// on a real file: a map's tables took 100 ms to read and a save 2.4 s to write.
	class MemoryFile : public File
	{
	public:
		explicit MemoryFile(FileBytes data = std::make_shared<std::vector<uint8_t>>()) : data(std::move(data)) {}

		const std::vector<uint8_t>& Data() const { return *data; }

		int64_t size() override { return (int64_t)data->size(); }

		void read(void* dest, size_t size) override
		{
			if (pos > data->size() || size > data->size() - pos)
				Exception::Throw("Read past the end of the file");
			if (size > 0)
				std::memcpy(dest, data->data() + pos, size);
			pos += size;
		}

		void write(const void* src, size_t size) override
		{
			if (size == 0)
				return;
			if (pos + size > data->size())
				data->resize(pos + size);
			std::memcpy(data->data() + pos, src, size);
			pos += size;
		}

		void seek(int64_t offset, SeekPoint origin) override
		{
			int64_t base = origin == SeekPoint::begin ? 0 : origin == SeekPoint::current ? (int64_t)pos : (int64_t)data->size();
			if (base + offset < 0)
				Exception::Throw("Seek before the start of the file");
			pos = (size_t)(base + offset);
		}

		uint64_t tell() override { return pos; }

	private:
		FileBytes data;
		size_t pos = 0;
	};
}
