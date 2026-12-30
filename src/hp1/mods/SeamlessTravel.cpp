#include "Precomp.h"
#include "HP1.h"
#include "HP1Mods.h"
#include "SeamlessTravel.h"
#include "KWMapAhead.h"
#include "Engine.h"
#include "Package/PackageManager.h"
#include "Packages/Core/UClass.h"
#include "Packages/Engine/UConsole.h"
#include "Packages/Engine/UViewport.h"
#include "Packages/Engine/Actors/Info/ULevelInfo.h"
#include "Packages/Engine/Actors/Pawn/UPlayerPawn.h"
#include "Packages/Engine/Resources/Level/ULevel.h"
#include <algorithm>
#include <cctype>
#include <utility>

// Seamless travel (HP2, on by default). The original fades to black, shows the title card and stands still while the next
// map loads. Here the map behind the nearest exit is loaded while Harry walks up to it (src/knowwonder/KWMapAhead.cpp),
// and between two hub maps the last frame stays on the screen until the new map's first one. Challenges and adventures are loaded
// ahead too but keep their title card: it shows the objective. What the switch itself does is unchanged: the saved
// persistent actors, Harry's items and the story state are applied by Engine::LoadMap, in the original's order.
namespace HP1::Mods
{
	namespace
	{
		constexpr float ExitRange = 2500.0f;     // Harry runs about 300 units a second
		constexpr float NearExit = 700.0f;
		constexpr float KeepFactor = 1.5f;
		constexpr float SettleSeconds = 1.5f;    // after arriving, before preparing another map
		constexpr float StepMs = 3.0f, NearStepMs = 8.0f;

		bool StartsWithNumbered(const std::string& map, const char* prefix)
		{
			std::string p = prefix;
			return map.size() > p.size() && map.compare(0, p.size(), p) == 0 && std::isdigit((unsigned char)map[p.size()]);
		}

		bool IsHub(const std::string& map)
		{
			return map.size() > 4 && map.compare(map.size() - 4, 4, "_hub") == 0;
		}

		ULevel* settledIn = nullptr;
		float settled = 0.0f;

		bool cutting = false; // from the end of the old level to the new one being ready
		bool skipFrame = false;
	}

	bool IsHubLink(const std::string& from, const std::string& to)
	{
		return IsHub(from) && IsHub(to) && from != to;
	}

	bool IsLoadedAhead(const std::string& map)
	{
		return IsHub(map) || StartsWithNumbered(map, "ch") || StartsWithNumbered(map, "adv");
	}

	std::string ChooseExit(const std::vector<TravelExit>& exits, const std::string& current, const std::string& prepared)
	{
		const TravelExit* nearest = nullptr;
		float preparedDistance = -1.0f;
		for (const TravelExit& exit : exits)
		{
			if (exit.Distance > ExitRange || exit.Map == current || !IsLoadedAhead(exit.Map))
				continue;
			if (!nearest || exit.Distance < nearest->Distance)
				nearest = &exit;
			if (exit.Map == prepared && (preparedDistance < 0.0f || exit.Distance < preparedDistance))
				preparedDistance = exit.Distance;
		}
		if (!nearest || (preparedDistance >= 0.0f && preparedDistance <= nearest->Distance * KeepFactor))
			return prepared;
		return nearest->Map;
	}

	void TickSeamlessTravel(float realElapsed)
	{
#ifndef __EMSCRIPTEN__ // a browser tab has no memory to spare for a second map
		using KW::MapAhead;
		if (!IsOn("seamless-travel") || !engine->Level || !engine->LevelInfo || !engine->viewport)
			return;
		UPlayerPawn* player = engine->viewport->Actor();
		if (!player)
			return;
		if (engine->Level != settledIn)
		{
			settledIn = engine->Level;
			settled = 0.0f;
		}
		settled += realElapsed;
		if (settled < SettleSeconds)
			return;

		static UClass* triggerClass = nullptr;
		if (!triggerClass)
			triggerClass = engine->packages->FindClass("hgame.TriggerChangeLevel");
		if (!triggerClass)
			return;

		std::vector<TravelExit> exits;
		float nearest = ExitRange;
		for (UActor* actor : engine->Level->Actors)
		{
			// An exit out of the current story state doesn't collide (Triggers.OnResolveGameState)
			if (!actor || actor->bDeleteMe() || !actor->bCollideActors() || !actor->IsA(triggerClass->Name) || !actor->HasProperty("NewMapName"))
				continue;
			TravelExit exit;
			exit.Map = KW::MapStem(*static_cast<std::string*>(actor->GetProperty("NewMapName")));
			exit.Distance = length(actor->Location() - player->Location());
			if (exit.Map == MapAhead::Map())
				nearest = std::min(nearest, exit.Distance);
			exits.push_back(std::move(exit));
		}

		std::string wanted = ChooseExit(exits, KW::MapStem(engine->LevelInfo->URL.Map), MapAhead::Map());
		if (wanted != MapAhead::Map() && MapAhead::Drop())
			MapAhead::Start(wanted);
		MapAhead::Step(nearest < NearExit ? NearStepMs : StepMs);
#endif
	}
}

namespace HP1
{
	bool ModsHoldLastFrame(const std::string& map)
	{
		using namespace Mods;
		cutting = engine->LaunchInfo.IsHarryPotter2() && IsOn("seamless-travel") && engine->LevelInfo && !engine->console->bNoDrawWorld() &&
			IsHubLink(KW::MapStem(engine->LevelInfo->URL.Map), KW::MapStem(map));
		return cutting;
	}

	// The camera is still where the map (or the saved actors) left it in the new level's first tick, and behind Harry from
	// the second one on. The original's fade from black hides that frame.
	bool ModsSkipFrame()
	{
		return std::exchange(Mods::skipFrame, false);
	}

	void ModsMapLoaded()
	{
		if (!Mods::cutting)
			return;
		Mods::cutting = false;
		Mods::skipFrame = true;
		// Harry arrives black and fades in over Console.FadeInTime (1 s: ConstantGlowFog.W from -1 to 0 at FadeRate). Here he
		// arrives lit. A cutscene that opens the level holds the black by stopping that fade (CutScene.OnResolveGameState
		// with bDelayLevelFadeIn sets FadeRate 0): that one is left alone.
		UPlayerPawn* player = engine->viewport ? engine->viewport->Actor() : nullptr;
		if (!player || !player->HasProperty("ConstantGlowFog") || !player->HasProperty("FadeRate"))
			return;
		float& glow = (&player->ConstantGlowFog().x)[3];
		float& fadeRate = *static_cast<float*>(player->GetProperty("FadeRate"));
		if (glow < 0.0f && fadeRate <= 0.0f)
			return;
		glow = 0.0f;
		fadeRate = 0.0f;
		(&player->FlashFog().x)[3] = 1.0f;
	}
}
