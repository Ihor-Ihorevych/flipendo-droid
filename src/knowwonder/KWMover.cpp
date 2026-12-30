#include "Precomp.h"
#include "KW.h"
#include "KWGame.h"
#include "Packages/Engine/Actors/UActor.h"
#include "Package/PackageManager.h"
#include "Packages/Core/UClass.h"
#include "Packages/Core/Properties/UProperty.h"
#include "Packages/Engine/Actors/Brush/UMover.h"
#include "Packages/Engine/Actors/Triggers/UTrigger.h"
#include "Packages/Engine/Actors/Info/UZoneInfo.h"
#include "Packages/Engine/Resources/Level/ULevel.h"
#include "Packages/Engine/Resources/Level/UModel.h"
#include "KWMove.h"
#include "Collision/TopLevel/CollisionHit.h"
#include "Math/coords.h"
#include "VM/ScriptCall.h"
#include "Engine.h"

// HP1's Mover.uc re-declares PhysAlpha and PhysRate, shadowing Actor's. Mover script (InterpolateTo etc.) and
// KnowWonder's native mover physics use the Mover copies; upstream's TickMovingBrush uses Actor's, which stay 0.
// KnowWonder's physMovingBrush also lets a mover with bCollideWorld (GridMover, the Flipendo blocks) fall with the zone's
// gravity, and stops a mover whose move was blocked. It moves with ULevel::MoveActor (KWMove.cpp), which collides a
// bCollideWorld brush with the world by its bounding box and pushes encroached actors.

namespace KW
{
	// Mover.FindTriggerActor, line by line. ForEach AllActors(class'Actor') in script took about 0.6 ms per mover.
	static void NFindTriggerActor(UObject* self, ExpressionValue*)
	{
		static const NameString Trigger("Trigger"), Mover("Mover"), Counter("Counter"), Pawn("Pawn");
		constexpr uint8_t BT_PlayerBump = 0, TT_PlayerProximity = 0;
		UMover* mover = UObject::Cast<UMover>(self);
		mover->TriggerActor() = nullptr;
		mover->TriggerActor2() = nullptr;
		const NameString tag = mover->Tag();
		for (UActor* a : engine->Level->Actors)
		{
			if (!a || a->Event() != tag || !(a->IsA(Trigger) || a->IsA(Mover)))
				continue;
			if (a->IsA(Counter) || a->IsA(Pawn))
			{
				mover->bPlayerOnly() = true;
				return;
			}
			if (!mover->TriggerActor())
				mover->TriggerActor() = a;
			else if (!mover->TriggerActor2())
				mover->TriggerActor2() = a;
		}

		if (!mover->TriggerActor())
		{
			mover->bPlayerOnly() = mover->BumpType() == BT_PlayerBump;
			return;
		}
		auto byPlayer = [](UActor* a) // the script tests the first actor's TriggerType both times
		{
			UTrigger* trigger = UObject::TryCast<UTrigger>(a);
			return trigger && trigger->TriggerType() == TT_PlayerProximity;
		};
		bool playerOnly = byPlayer(mover->TriggerActor());
		if (playerOnly && mover->TriggerActor2())
		{
			playerOnly = mover->TriggerActor2()->IsA(Trigger) && byPlayer(mover->TriggerActor());
			if (!playerOnly)
				std::swap(mover->TriggerActor(), mover->TriggerActor2());
		}
		mover->bPlayerOnly() = playerOnly;
	}

	void WrapMoverSearch()
	{
		static UClass* wrapped = nullptr;
		if (wrapped)
			return;
		wrapped = engine->packages->FindClass("Engine.Mover");
		WrapScriptFunction(wrapped, nullptr, "FindTriggerActor", &NFindTriggerActor);
	}

	struct MoverProps
	{
		PropertyDataOffset PhysAlpha, PhysRate;
		// HP2 only: MV_SpringByTime's settings, and where a blocked move hit
		PropertyDataOffset MoverSpringTime, MoverMaxAmplitude, MoverFluctuations, HitPosition, HitNormal;
	};

	// UObject::GetPropertyDataOffset returns the first (base-most) property with a name; we want the
	// Mover's own, which comes last in the class property list.
	static PropertyDataOffset LastPropertyOffset(UClass* cls, const NameString& name)
	{
		PropertyDataOffset result;
		for (UProperty* prop : cls->Properties)
			if (prop->Name == name)
				result = prop->DataOffset;
		return result;
	}

	static const MoverProps& GetMoverProps()
	{
		static MoverProps props;
		static bool initialized = false;
		if (!initialized)
		{
			UClass* actorCls = engine->packages->FindClass("Engine.Actor");
			UClass* moverCls = engine->packages->FindClass("Engine.Mover");
			props.PhysAlpha = LastPropertyOffset(moverCls, "PhysAlpha");
			props.PhysRate = LastPropertyOffset(moverCls, "PhysRate");
			if (props.PhysAlpha.DataOffset == actorCls->GetPropertyDataOffset("PhysAlpha").DataOffset)
				Exception::Throw("HP1: expected Mover.PhysAlpha to shadow Actor.PhysAlpha");
			if (IsHP2())
			{
				props.MoverSpringTime = moverCls->GetPropertyDataOffset("MoverSpringTime");
				props.MoverMaxAmplitude = moverCls->GetPropertyDataOffset("MoverMaxAmplitude");
				props.MoverFluctuations = moverCls->GetPropertyDataOffset("MoverFluctuations");
				props.HitPosition = moverCls->GetPropertyDataOffset("HitPosition");
				props.HitNormal = moverCls->GetPropertyDataOffset("HitNormal");
			}
			initialized = true;
		}
		return props;
	}

	// HP2's MV_SpringByTime (physMovingBrush [HP2 0x104137A0]): linear until the last MoverSpringTime seconds of MoveTime
	// (0.75 of the move when that isn't between 0 and 1), then MoverFluctuations (at least 1) dips back from the end and
	// returns, each a triangle as wide as the rest of the move shared out, the first MoverMaxAmplitude deep (0.1 when not
	// between 0 and 1), each next one half as deep.
	static float SpringAlpha(UMover* mover, const MoverProps& p, float alpha)
	{
		float springStart = (mover->MoveTime() - mover->Value<float>(p.MoverSpringTime)) / mover->MoveTime();
		float amplitude = mover->Value<float>(p.MoverMaxAmplitude);
		int fluctuations = mover->Value<uint8_t>(p.MoverFluctuations);
		if (fluctuations == 0)
			fluctuations = 1;
		if (springStart <= 0.0f || springStart >= 1.0f)
			springStart = 0.75f;
		if (amplitude <= 0.0f || amplitude >= 1.0f)
			amplitude = 0.1f;
		if (alpha <= springStart)
			return alpha / springStart;

		float halfWidth = (1.0f - springStart) / (fluctuations * 2.0f);
		for (int i = 0; i < fluctuations; i++)
		{
			float peak = (i * 2.0f + 1.0f) * halfWidth + springStart;
			float start = peak - halfWidth;
			float end = peak + halfWidth;
			float depth = amplitude / (float)(1 << i);
			float slope = depth / halfWidth;
			if (alpha > start && alpha <= peak)
				return 1.0f - slope * alpha - depth + slope * peak;
			if (alpha > peak && alpha <= end)
				return slope * alpha + 1.0f - depth - slope * peak;
		}
		return 1.0f;
	}

	// IDA Engine.dll: ?physMovingBrush@AActor@@QAEXM@Z [HP1 0x104061F0] [HP2 0x104137A0]
	void PhysMovingBrush(UActor* actor, float deltaTime)
	{
		// Only movers move: any other actor with PHYS_MovingBrush stays put (Lev2_Inc_A's spellTrigger2)
		UMover* mover = UObject::TryCast<UMover>(actor);
		if (!mover)
			return;
		const MoverProps& p = GetMoverProps();
		float& physAlpha = mover->Value<float>(p.PhysAlpha);
		float& physRate = mover->Value<float>(p.PhysRate);
		int key = std::min((int)mover->KeyNum(), 7);

		while (mover->bInterpolating() && deltaTime > 0.0f)
		{
			if (physAlpha <= 0.0f && deltaTime > 0.0f) // a move starts: which mover, to which key, from where
			{
				static UMover* lastMover = nullptr;
				static int lastKey = -1;
				if (lastMover != mover || lastKey != key)
				{
					lastMover = mover;
					lastKey = key;
					LogMessage("Mover " + mover->Name.ToString() + " (tag " + mover->Tag().ToString() + ") starts moving to key " + std::to_string(key) + " from " + std::to_string(mover->Location().x) + "," + std::to_string(mover->Location().y) + "," + std::to_string(mover->Location().z));
				}
			}
			// Fall: the velocity along the zone's gravity, plus gravity. What it falls is added to the current key and to
			// OldPos, so the rest of the move happens at the new height. Not ported: AActor::FindBase when it can't fall.
			bool fell = false;
			UZoneInfo* zone = mover->Region().Zone;
			if (mover->bCollideWorld() && zone)
			{
				vec3 gravity = zone->ZoneGravity();
				float gravity2 = dot(gravity, gravity);
				if (gravity2 > 0.0f)
				{
					vec3 along = gravity * (dot(gravity, mover->Velocity()) / gravity2);
					vec3 delta = along * deltaTime + gravity * (deltaTime * deltaTime * 0.5f);
					mover->Velocity() += gravity * deltaTime;
					vec3 start = mover->Location();
					CheckResult hit;
					MoveActor(mover, delta, mover->Rotation(), hit);
					if (hit.Time <= 0.0f)
					{
						FindBase(mover);
					}
					else
					{
						vec3 moved = mover->Location() - start;
						mover->KeyPos()[key] += moved;
						mover->OldPos() += moved;
						fell = true;
					}
				}
			}

			float alpha = physAlpha + physRate * deltaTime;
			if (alpha <= 1.0f)
			{
				deltaTime = 0.0f;
			}
			else if (physAlpha >= 1.0f)
			{
				deltaTime = 0.0f;
				alpha = 1.0f;
			}
			else
			{
				deltaTime = (alpha - 1.0f) / (alpha - physAlpha) * deltaTime;
				alpha = 1.0f;
			}

			// HP2's MV_SpringByTime springs only into the first and the last key; between them the move is linear
			uint8_t glide = mover->MoverGlideType();
			if (IsHP2() && glide == 2 && mover->PrevKeyNum() < mover->KeyNum() && mover->KeyNum() != mover->NumKeys() - 1)
				glide = 0;
			else if (IsHP2() && glide == 2 && mover->PrevKeyNum() > mover->KeyNum() && mover->KeyNum() != 0)
				glide = 0;

			float t = alpha;
			if (glide == 1/*MV_GlideByTime*/)
				t = t * t * 3.0f - t * t * t * 2.0f;
			else if (IsHP2() && glide == 2/*MV_SpringByTime*/)
				t = SpringAlpha(mover, p, alpha);

			Rotator oldRot = mover->OldRot();
			Rotator rotDelta = mover->BaseRot() + mover->KeyRot()[key] - oldRot;
			Rotator targetRot(oldRot.Pitch + (int)(rotDelta.Pitch * t), oldRot.Yaw + (int)(rotDelta.Yaw * t), oldRot.Roll + (int)(rotDelta.Roll * t));
			vec3 oldPos = mover->OldPos();
			vec3 targetPos = oldPos + (mover->BasePos() + mover->KeyPos()[key] - oldPos) * t;

			CheckResult hit;
			if (MoveActor(mover, targetPos - mover->Location(), targetRot, hit))
				physAlpha += (alpha - physAlpha) * hit.Time;
			float time = hit.Time;
			if (time >= 1.0f && physAlpha < 1.0f && !fell && deltaTime > 0.0f)
				break; // refused or not there yet with time left over: try again next tick

			if (!fell)
			{
				if (time < 1.0f)
				{
					mover->bInterpolating() = false; // blocked: GridMover's Tick sees this and finishes the move
					LogMessage("Mover " + mover->Name.ToString() + " blocked at key " + std::to_string(key) + " (alpha " + std::to_string(physAlpha) + ") by " + (hit.Actor ? hit.Actor->Name.ToString() : std::string("the world")) + " time " + std::to_string(hit.Time));
					if (IsHP2())
					{
						mover->Value<vec3>(p.HitPosition) = hit.Location;
						mover->Value<vec3>(p.HitNormal) = hit.Normal;
					}
				}
				else if (physAlpha >= 1.0f)
				{
					mover->bInterpolating() = false;
					CallEvent(mover, NameString("KeyFrameReached")); // Mover's calls InterpolateEnd(self)
				}
			}
		}
	}
}
