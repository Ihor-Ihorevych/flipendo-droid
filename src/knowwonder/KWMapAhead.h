#pragma once

#include "KWMemoryFile.h"
#include <string>

class Package;
class PackageManager;
class UObject;

namespace KW
{
	// Loads a map before the game switches to it (src/knowwonder/KWMapAhead.cpp). At most one map is prepared at a time.
	// Everything here runs on the main thread, except that a worker thread reads the file's bytes.
	class MapAhead
	{
	public:
		enum class State { None, Reading, Loading, Ready, Failed };

		static State GetState();
		// The prepared map's name (MapStem), empty with State::None
		static const std::string& Map();
		// Starts preparing a map; the one prepared before must have been dropped
		static void Start(const std::string& map);
		// A frame's share of the work: loads objects until the time is up (always at least one)
		static void Step(float milliseconds);
		// Forgets the prepared map and frees its objects. False while it is still loading: it shares objects with other
		// packages that must be finished first (keep calling Step).
		static bool Drop();

		// PackageManager::LoadMap: the map's package, the prepared one if it is this map
		static Package* Open(PackageManager* packages, const std::string& name, const std::string& file);
		// PackageManager::GetStream: the map's bytes while it is being loaded, any other file from disk
		static std::shared_ptr<File> OpenFile(const std::string& file);
		// Package::GetUObject: something asks for this object. If it belongs to a load that is only partly done, the rest
		// of that load joins the current one, so nobody sees an object without its contents.
		static void Requested(PackageManager* packages, UObject* object);
		// Engine::LoginPlayer, the level is loaded: lets go of the file's bytes
		static void Loaded(PackageManager* packages, Package* package);

	private:
		static void Abandon(PackageManager* packages);
	};

	// "Maps\\EntryHall_hub.unr" -> "entryhall_hub": how scripts and URLs name a map varies in case and extension
	std::string MapStem(const std::string& map);
}
