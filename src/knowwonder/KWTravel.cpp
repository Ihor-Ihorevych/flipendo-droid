#include "Precomp.h"
#include "KW.h"
#include "KWMapAhead.h"
#include "HP1.h"
#include "Engine.h"
#include "GC/GC.h"
#include "Utils/Logger.h"
#include <chrono>
#include <cstdio>

// Where the time of a level change goes: one "Level change:" line in the log per change, in milliseconds, up to the new level's
// second frame (the first one uploads its textures). Phones send this log, so it is always written.
namespace KW
{
	namespace
	{
		using Clock = std::chrono::steady_clock;
		bool timing = false;
		int framesLeft = 0;
		std::string line;
		Clock::time_point last, first;

		void Add(const char* name)
		{
			auto now = Clock::now();
			char buf[64];
			std::snprintf(buf, sizeof(buf), " %s %.1f", name, std::chrono::duration<double, std::milli>(now - last).count());
			line += buf;
			last = now;
		}
	}

	void TravelTimeStart(const std::string& map)
	{
		timing = true;
		framesLeft = 0;
		line = "Level change: " + map + " |";
		first = last = Clock::now();
	}

	void TravelTimeMark(const char* name)
	{
		if (timing)
			Add(name);
	}

	void TravelTimeLoaded()
	{
		if (timing)
			framesLeft = 2;
	}

	void MapLoaded()
	{
		TravelTimeLoaded();
		if (engine->LaunchInfo.IsHarryPotter2())
		{
			MapAhead::Loaded(engine->packages.get(), engine->LevelPackage);
			HP1::ModsMapLoaded();
		}
	}

	void TravelTimeFrame()
	{
		if (!timing || framesLeft == 0)
			return;
		Add(framesLeft == 2 ? "frame1" : "frame2");
		if (--framesLeft > 0)
			return;
		timing = false;
		char buf[96];
		std::snprintf(buf, sizeof(buf), " | total %.1f ms, objects %.1f MB", std::chrono::duration<double, std::milli>(last - first).count(), GC::GetStats().memoryUsage / 1048576.0);
		LogMessage(line + buf);
	}
}
