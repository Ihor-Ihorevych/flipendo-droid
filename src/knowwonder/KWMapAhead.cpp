#include "Precomp.h"
#include "KWMapAhead.h"
#include "Engine.h"
#include "GC/GC.h"
#include "Package/Package.h"
#include "Package/PackageManager.h"
#include "Packages/Core/UObject.h"
#include "Packages/Core/UClass.h"
#include "Utils/Logger.h"
#include <algorithm>
#include <chrono>
#include <future>
#include <map>
#include <unordered_set>

// Loading a map while the game goes on. PackageManager builds an object in two steps: GetUObject creates it and queues it in
// delayLoads, then the queue is worked off, each object's contents creating and queueing the ones it names. Here that queue
// is worked off a few milliseconds per frame. Nothing of the map runs or is seen before Engine::LoadMap asks for it: no
// script, no Level->Actors. The objects a map names in other packages (classes, textures, sounds) are the game's own, so a
// part-loaded one must never be handed out: see Requested.
namespace KW
{
	namespace
	{
		using Clock = std::chrono::steady_clock;

		MapAhead::State state = MapAhead::State::None;
		std::string mapStem;
		std::string mapName, mapFile;
		std::future<FileBytes> reading;
		Package* package = nullptr;
		Array<UObject*> queue;                  // what PackageManager::delayLoads would hold
		std::unordered_set<UObject*> unfinished; // every object this load created, until all of them have their contents
		bool stepping = false;
		int frames = 0;
		double spent = 0.0, longest = 0.0;
		std::string longestName;

		// The bytes of the maps being loaded, by file
		std::map<std::string, FileBytes> openMaps;

		double Since(Clock::time_point start)
		{
			return std::chrono::duration<double, std::milli>(Clock::now() - start).count();
		}

		FileBytes ReadBytes(const std::string& file)
		{
			auto in = File::open_existing(file);
			auto bytes = std::make_shared<std::vector<uint8_t>>((size_t)in->size());
			in->read(bytes->data(), bytes->size());
			return bytes;
		}

		void Fail(const std::string& why)
		{
			LogMessage("Could not prepare map " + mapStem + ": " + why);
			state = MapAhead::State::Failed;
		}

		void Clear()
		{
			state = MapAhead::State::None;
			mapStem.clear();
			mapName.clear();
			mapFile.clear();
			package = nullptr;
			frames = 0;
			spent = longest = 0.0;
			longestName.clear();
		}

		void Finished()
		{
			queue.clear();
			unfinished.clear();
			if (state == MapAhead::State::Loading)
				state = MapAhead::State::Ready;
		}
	}

	std::string MapStem(const std::string& map)
	{
		size_t start = map.find_last_of("/\\");
		std::string stem = start == std::string::npos ? map : map.substr(start + 1);
		stem = stem.substr(0, stem.find_first_of(".?#"));
		std::transform(stem.begin(), stem.end(), stem.begin(), [](unsigned char c) { return (char)std::tolower(c); });
		return stem;
	}

	MapAhead::State MapAhead::GetState() { return state; }
	const std::string& MapAhead::Map() { return mapStem; }

	void MapAhead::Start(const std::string& map)
	{
		if (state != State::None)
			return;
		mapStem = MapStem(map);
		try
		{
			std::tie(mapName, mapFile) = engine->packages->FindMap(map);
			state = State::Reading;
			reading = std::async(std::launch::async, ReadBytes, mapFile);
		}
		catch (const std::exception& e)
		{
			Fail(e.what());
		}
	}

	void MapAhead::Step(float milliseconds)
	{
		PackageManager* packages = engine->packages.get();
		if (state == State::Reading && reading.wait_for(std::chrono::seconds(0)) != std::future_status::ready)
			return;
		if ((state != State::Reading && state != State::Loading) || packages->delayLoadActive != 0 || !packages->delayLoads.empty())
			return;

		auto start = Clock::now();
		std::swap(packages->delayLoads, queue);
		stepping = true;
		std::string error;
		try
		{
			SetDelayLoadActive hold(packages); // GetUObject only queues
			auto created = [&](size_t from)
			{
				for (size_t i = from; i < packages->delayLoads.size(); i++)
					unfinished.insert(packages->delayLoads[i]);
			};
			if (state == State::Reading)
			{
				openMaps[mapFile] = reading.get();
				package = GC::Alloc<Package>(packages, mapName, mapFile);
				state = State::Loading;
				longest = Since(start);
				longestName = "tables";
				// In the order Engine::LoadMap asks for them
				UObject* levelInfo = package->GetUObject("LevelInfo", "LevelInfo0");
				UObject* level = package->GetUObject("Level", "MyLevel");
				created(0);
				if (!levelInfo || !level)
					error = "no LevelInfo0 or MyLevel";
			}
			while (error.empty() && !packages->delayLoads.empty() && Since(start) < milliseconds)
			{
				UObject* object = packages->delayLoads.back();
				packages->delayLoads.pop_back();
				size_t before = packages->delayLoads.size();
				auto objectStart = Clock::now();
				object->LoadNow();
				created(before);
				double time = Since(objectStart);
				if (time > longest)
				{
					longest = time;
					longestName = object->Name.ToString();
				}
			}
		}
		catch (const std::exception& e)
		{
			error = e.what();
		}
		stepping = false;
		std::swap(packages->delayLoads, queue);
		frames++;
		spent += Since(start);

		if (!error.empty())
		{
			Fail(error);
		}
		else if (queue.empty())
		{
			Finished();
			char text[160];
			std::snprintf(text, sizeof(text), " in %d frames, %.0f ms of work, longest %.1f ms (", frames, spent, longest);
			LogMessage("Prepared map " + mapStem + text + longestName + ")");
		}
	}

	void MapAhead::Requested(PackageManager* packages, UObject* object)
	{
		if (stepping || unfinished.empty() || unfinished.find(object) == unfinished.end())
			return;
		LogMessage("Map " + mapStem + ": " + object->Name.ToString() + " is needed now, loading the other " + std::to_string(queue.size()) + " objects");
		// Under whatever is queued already: the caller's own objects come first, as they would have
		packages->delayLoads.insert(packages->delayLoads.begin(), queue.begin(), queue.end());
		Finished();
	}

	// After a failure: the objects it shares with other packages still need their contents
	void MapAhead::Abandon(PackageManager* packages)
	{
		packages->delayLoads.insert(packages->delayLoads.begin(), queue.begin(), queue.end());
		openMaps.erase(mapFile);
		Finished();
	}

	bool MapAhead::Drop()
	{
		if (state == State::None)
			return true;
		if (state == State::Reading)
		{
			reading.wait();
			reading = {};
		}
		else if (state == State::Failed)
		{
			Abandon(engine->packages.get());
		}
		else if (!queue.empty())
		{
			return false;
		}
		if (package)
		{
			engine->packages->UnloadPackage(package);
			openMaps.erase(mapFile);
			// Nothing outside the map names its objects before it is played, so they can go without a full collection
			Package* dropped = package;
			GC::Free([dropped](GCObject* object)
			{
				if (object == dropped)
					return true;
				auto o = dynamic_cast<UObject*>(object);
				return o && o->package == dropped;
			});
			LogMessage("Dropped the prepared map " + mapStem);
		}
		Clear();
		return true;
	}

	Package* MapAhead::Open(PackageManager* packages, const std::string& name, const std::string& file)
	{
		if (file == mapFile && (state == State::Reading || state == State::Loading || state == State::Ready))
		{
			State found = state;
			while ((state == State::Reading || state == State::Loading) && packages->delayLoadActive == 0 && packages->delayLoads.empty())
			{
				if (state == State::Reading)
					reading.wait();
				Step(1000.0f);
			}
			if (state == State::Ready)
			{
				LogMessage("Map " + mapStem + (found == State::Ready ? " was prepared" : " was partly prepared"));
				Package* prepared = package;
				Clear();
				return prepared;
			}
		}
		if (state == State::Failed) // loaded again below, which reports what is wrong with it
		{
			Abandon(packages);
			Clear();
		}
		openMaps[file] = ReadBytes(file);
		return GC::Alloc<Package>(packages, name, file);
	}

	std::shared_ptr<File> MapAhead::OpenFile(const std::string& file)
	{
		auto it = openMaps.find(file);
		if (it != openMaps.end())
			return std::make_shared<MemoryFile>(it->second);
		return File::open_existing(file);
	}

	void MapAhead::Loaded(PackageManager* packages, Package* loaded)
	{
		if (loaded && openMaps.erase(loaded->GetPackageFilePath()) > 0)
			packages->UnloadPackage(loaded); // closes its stream; anything read later comes from the file
	}
}
