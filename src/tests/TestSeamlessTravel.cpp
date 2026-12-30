#include "Precomp.h"
#include "Test.h"
#include "KWMapAhead.h"
#include "mods/SeamlessTravel.h"

// The seamless-travel mod's rules: which exit's map to prepare, when a prepared one is stale, which links cut straight over; and the
// in-memory file maps are read from.

using namespace HP1::Mods;

TEST(MapStem_NamesTheSameMap)
{
	CHECK(KW::MapStem("EntryHall_hub") == "entryhall_hub");
	CHECK(KW::MapStem("Entryhall_hub.unr") == "entryhall_hub");
	CHECK(KW::MapStem("..\\Maps\\Entryhall_hub.unr") == "entryhall_hub");
	CHECK(KW::MapStem("../Maps/Entryhall_hub.unr?game=x") == "entryhall_hub");
	CHECK(KW::MapStem("") == "");
}

TEST(HubLink_OnlyBetweenTwoHubs)
{
	CHECK(IsHubLink("entryhall_hub", "grounds_hub"));
	CHECK(!IsHubLink("entryhall_hub", "entryhall_hub")); // the map reloads itself for the story
	CHECK(!IsHubLink("entryhall_hub", "ch1rictusempra"));
	CHECK(!IsHubLink("ch1rictusempra", "entryhall_hub"));
	CHECK(!IsHubLink("entryhall_hub", "grounds_night"));
}

TEST(LoadedAhead_HubsChallengesAdventures)
{
	CHECK(IsLoadedAhead("grounds_hub"));
	CHECK(IsLoadedAhead("ch6wizardcard"));
	CHECK(IsLoadedAhead("adv11acorridor"));
	CHECK(!IsLoadedAhead("arena"));
	CHECK(!IsLoadedAhead("quidditch"));
	CHECK(!IsLoadedAhead("transition"));
	CHECK(!IsLoadedAhead("credits"));
	CHECK(!IsLoadedAhead("startup"));
	CHECK(!IsLoadedAhead("ch"));
}

TEST(ChooseExit_Nearest)
{
	std::vector<TravelExit> exits = { { "grounds_hub", 900.0f }, { "grandstaircase_hub", 400.0f }, { "arena", 50.0f }, { "entryhall_hub", 10.0f } };
	CHECK(ChooseExit(exits, "entryhall_hub", "") == "grandstaircase_hub");
	CHECK(ChooseExit({}, "entryhall_hub", "") == "");
	CHECK(ChooseExit({ { "grounds_hub", 9000.0f } }, "entryhall_hub", "") == "");
}

TEST(ChooseExit_PreparedMapGoesStale)
{
	// no exit near: what is prepared stays
	CHECK(ChooseExit({ { "grounds_hub", 9000.0f } }, "entryhall_hub", "grounds_hub") == "grounds_hub");
	// about as near as the nearest: stays
	CHECK(ChooseExit({ { "grounds_hub", 500.0f }, { "ch2skurge", 400.0f } }, "entryhall_hub", "grounds_hub") == "grounds_hub");
	// clearly further, out of range or not an exit of this map: replaced
	CHECK(ChooseExit({ { "grounds_hub", 900.0f }, { "ch2skurge", 400.0f } }, "entryhall_hub", "grounds_hub") == "ch2skurge");
	CHECK(ChooseExit({ { "grounds_hub", 9000.0f }, { "ch2skurge", 2000.0f } }, "entryhall_hub", "grounds_hub") == "ch2skurge");
	CHECK(ChooseExit({ { "ch2skurge", 2000.0f } }, "entryhall_hub", "grounds_hub") == "ch2skurge");
	// two exits to one map: the nearer one counts
	CHECK(ChooseExit({ { "grounds_hub", 2400.0f }, { "ch2skurge", 400.0f }, { "grounds_hub", 450.0f } }, "entryhall_hub", "grounds_hub") == "grounds_hub");
}

TEST(MemoryFile_LikeAFile)
{
	KW::MemoryFile file;
	uint32_t a = 0x11223344, b = 0x55667788, read = 0;
	file.write(&a, 4);
	file.write(&b, 4);
	file.seek(0, SeekPoint::begin);
	file.write(&b, 4); // the header is written over at the end
	CHECK(file.size() == 8);
	CHECK(file.tell() == 4);
	file.seek(-4, SeekPoint::end);
	file.read(&read, 4);
	CHECK(read == b);
	bool threw = false;
	try { file.read(&read, 1); }
	catch (const std::exception&) { threw = true; }
	CHECK(threw);
}
