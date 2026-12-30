#pragma once

#include <string>
#include <vector>

// The rules of the seamless-travel mod on plain values (SeamlessTravel.cpp, src/tests/TestSeamlessTravel.cpp). Maps are
// named by their KW::MapStem.
namespace HP1::Mods
{
	struct TravelExit
	{
		std::string Map;
		float Distance = 0.0f; // from Harry
	};

	// Harry's own walks between two hub maps: these cut straight over, without the fade and the title card
	bool IsHubLink(const std::string& from, const std::string& to);
	// Maps worth preparing: the hubs, challenges and adventures. Not duels, Quidditch, cutscene and menu maps.
	bool IsLoadedAhead(const std::string& map);
	// The map to have prepared: the nearest exit's, but the one already prepared (or none) while no exit is near, and
	// while its own exit isn't much further away than the nearest, so walking between two exits doesn't swap them
	std::string ChooseExit(const std::vector<TravelExit>& exits, const std::string& current, const std::string& prepared);
}
