#include "Precomp.h"
#include "KW.h"
#include "Engine.h"
#include "VM/ScriptCall.h"
#include "Packages/Core/UClass.h"
#include "Packages/Engine/UViewport.h"
#include "Packages/Engine/Actors/Pawn/UPlayerPawn.h"
#include <algorithm>
#include <cstdlib>
#include <string>

// What the player should feel (vibration on a phone or a gamepad): a hit that costs Harry health, a hard landing after a fall.
// The engine only says what happened and how strongly (0 to 1); the platform decides how to show it. On Android that is
// FlipendoActivity.haptic (android_main.cpp: AndroidHaptic); elsewhere nothing happens.
// Not a port of the original game, which has no vibration: our own addition for the phone, same for HP1 and HP2.
// Health is read the way the scripts keep it: HP1's Harry has the count lifePotions, HP2's status manager GetHealthCount().

#ifdef __ANDROID__
void AndroidHaptic(int kind, int strengthThousandths); // android_main.cpp
#endif

namespace KW
{
	namespace
	{
		// The speed (units per second) a fall must have to be felt on landing, and the one that feels strongest. A jump's own
		// landing is about 400, so ordinary hops do not buzz.
		constexpr float LandMin = 650.0f;
		constexpr float LandMax = 1500.0f;

		// The player's health, or -1 when the game has none to read (a menu, a level without Harry)
		int PlayerHealth(UPlayerPawn* player)
		{
			if (!player)
				return -1;
			if (engine->LaunchInfo.IsHarryPotter2())
			{
				UObject* status = KW::ObjectProperty(player, "managerStatus");
				return status ? CallEvent(status, NameString("GetHealthCount")).ToInt() : -1;
			}
			if (!player->Class->GetProperty(NameString("lifePotions")))
				return -1;
			return std::atoi(player->GetPropertyAsString(NameString("lifePotions")).c_str());
		}
	}

	void Haptic(HapticKind kind, float strength)
	{
		strength = std::max(0.0f, std::min(strength, 1.0f));
#ifdef __ANDROID__
		AndroidHaptic((int)kind, (int)(strength * 1000.0f));
#else
		(void)kind;
#endif
	}

	void HapticLanded(float fallSpeed)
	{
		if (fallSpeed >= LandMin)
			Haptic(HapticKind::Landed, (fallSpeed - LandMin) / (LandMax - LandMin));
	}

	void TickHaptics()
	{
#ifdef __ANDROID__
		static UPlayerPawn* watched = nullptr;
		static int health = 0, most = 1, ticks = 0;
		if (++ticks % 3 != 0) // a hit is felt a few frames late at most
			return;
		UPlayerPawn* player = engine->viewport ? engine->viewport->Actor() : nullptr;
		int now = PlayerHealth(player);
		if (now < 0)
			return;
		if (player != watched)
		{
			// another Harry (a new level, a loaded game): start again from what he has
			watched = player;
			health = now;
			most = std::max(now, 1);
			return;
		}
		most = std::max(most, now);
		if (now < health)
			Haptic(HapticKind::Damage, 0.35f + 2.0f * (float)(health - now) / (float)std::max(most, 1));
		health = now;
#endif
	}
}
