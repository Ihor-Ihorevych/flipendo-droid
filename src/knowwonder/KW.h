#pragma once

#include "Math/vec.h"
#include "Math/mat.h"
#include "Math/rotator.h"
#include <string>
#include <memory>
#include <vector>
#include <filesystem>
#include <functional>

// KnowWonder's engine (src/knowwonder/): what Flipendo reimplements of the modified Engine.dll / Fire.dll that the Harry Potter
// games share. These are the entry points called from our hooks inside src/engine/, each gated by
// engine->LaunchInfo.IsKnowWonder() (HP1 and HP2).
// Game-specific code is in src/hp1/HP1.h (HP1's mods) and src/hp2/HP2.h.

class UObject;
class UActor;
class Rotator;
class UCanvas;
class UPawn;
class UZoneInfo;
class UPlayerPawn;
class AudioDevice;
class ULevelInfo;
class CollisionHit;
class UAnimation;
class USkeletalMesh;
class UIceTexture;
class ObjectStream;
class VisibleFrame;
class BBox;
class RenderDevice;
class GameWindow;
struct SceneNode;
struct GouraudVertex;

class Image;
class UClass;
class UFunction;
class NameString;
struct PropertyDataOffset;
class ExpressionValue;

namespace KW
{
	// Flipendo's version, from the release tag or git describe (src/flipendo.cmake): "1.1", "1.1-17-g9c0a8ed", "dev".
	std::string FlipendoVersion();

	// Engine::OpenWindow: the game's own icon from the player's folder (System/<exe>.ico, src/knowwonder/KWIcon.cpp); empty if missing.
	std::vector<std::shared_ptr<Image>> GameIcons(const std::string& gameRootFolder, const std::string& exeName);

	// Script property helpers: an object reference / bool property by name (nullptr / false if absent).
	UObject* ObjectProperty(UObject* obj, const char* name);
	bool BoolProperty(UObject* obj, const char* name);
	// UObject::GetPropertyDataOffset returns the first (base-most) property with a name; this is the class's own, which comes
	// last in its property list, for classes that declare a name again (Mover.PhysAlpha, UWindowTextAreaControl.Font).
	PropertyDataOffset LastPropertyOffset(UClass* cls, const NameString& name);

	// Replaces a script function of the class (of its state, or its own with state nullptr) with a native handler
	// (args: one ExpressionValue per parameter) and returns the script function, which the handler can still run with
	// Frame::Call. nullptr, and nothing replaced, if the state or function is missing or already native. Package
	// files are left alone, so saves don't depend on it (src/knowwonder/KWNatives.cpp).
	UFunction* WrapScriptFunction(UClass* cls, const char* state, const char* function, void (*handler)(UObject* self, ExpressionValue* args));

	// Mover.FindTriggerActor in C++, once Engine.Mover is loaded (src/knowwonder/KWMover.cpp): same result, but the script
	// walks every actor of the level for every mover, a quarter of the time of a level change.
	void WrapMoverSearch();

	// PackageManager::RegisterFunctions, after upstream registered its natives.
	void RegisterNatives();

	// PackageManager (constructor): the folder the SE-*.ini files are written to and SavePath is relative to. The game's
	// System folder when it can be written, else <local app data>/Flipendo/<UserFolderName>/System, an install under
	// Program Files (src/knowwonder/KWUserFolder.cpp).
	std::filesystem::path WritableSystemFolder(const std::filesystem::path& gameRoot, const std::filesystem::path& systemFolder);
	// "<install folder name>-<hash of its full path>"
	std::string UserFolderName(const std::filesystem::path& gameRoot);
	// Whether a file can be created in the folder (a probe file, removed again).
	bool FolderWritable(const std::filesystem::path& folder);

	// UAnimation::Load: HP1's packed animation format.
	void LoadAnimation(UAnimation* anim, ObjectStream* stream);

	// UActor::TickAnimation.
	void TickAnimation(UActor* actor, float elapsed);
	// UActor::Touch: AActor::BeginTouch, Actor (the one moving) touches Other (src/knowwonder/KWTouch.cpp).
	void BeginTouch(UActor* actor, UActor* other);

	// UActor::Tick, at the end: bAnimMove root motion moves the actor (src/knowwonder/Anim/KWSkeletal.cpp).
	void TickRootMotion(UActor* actor);

	// VisibleMesh::DrawSkeletalMesh, after the mesh textures are set up: pose, skin and draw.
	bool DrawSkeletalMesh(VisibleFrame* frame, UActor* actor, UActor* lightLocationActor, USkeletalMesh* mesh, bool translucentPass);

	// UActor::TickPhysics: true when KnowWonder's own physics runs (not with FLIPENDO_SE_PHYSICS=1, which keeps
	// SurrealEngine's for comparison). Then KW::PhysicsTick replaces the whole physics step.
	bool UseKWPhysics();
	void SetStartupZones(size_t loadedCount);
	// UActor::CheckLocation (spawning): ULevel::SpawnActor's FindSpot(cylinder, Location, no actors, check first)
	bool SpawnFindSpot(float radius, float height, vec3& location);
	void PhysicsTick(UActor* actor, float elapsed);

	// UActor::TickMovingBrush: KnowWonder's physMovingBrush (Mover's own PhysAlpha/PhysRate, falling, world collision).
	void PhysMovingBrush(UActor* mover, float deltaTime);

	// RenderSubsystem::DrawGame, after Unlock (the frame is presented): HP1_SHOTS debug screenshots (src/knowwonder/KWDebug.cpp).
	void OnFrameRendered(RenderDevice* device);
	// Engine::Tick, after PlayerCalcView: HP1_CAMERA="x,y,z,pitch,yaw" replaces the view (src/knowwonder/KWDebug.cpp).
	void DebugCamera(vec3& location, Rotator& rotation);
	// Engine::OpenWindow: HP1_BACKGROUND=1 shows the window windowed, behind the others and without taking focus
	// (src/knowwonder/KWDebug.cpp). Returns false (window shown as usual) when it isn't set.
	bool ShowWindowInBackground(GameWindow* window, int width, int height);
	// HP1::ModsKeyDown (window key events and HP1_KEYS): HP1_FLY=1 toggles fly mode on F (src/knowwonder/KWDebug.cpp).
	void DebugKeyDown(int key);

	// Engine::ConsoleCommand "open": FESlotPage loads a slot with "open saveN.usa". Returns "?load=N" when the map names
	// an existing save file in the Save folder, else empty (src/knowwonder/KWSave.cpp).
	// Engine::ConsoleCommand "SaveGame N": UGameEngine::SaveGame (LevelAction, the progress frame, then the save).
	void SaveGame(int slot, const std::string& description);
	std::string SaveGameLoadURL(const std::string& map);
	// Engine::ConsoleCommand, before the exec functions: console commands of KnowWonder's UViewport::Exec and
	// URender::Exec that SurrealEngine doesn't know ("Snap", "MLOD"). Returns true when handled.
	bool ViewportCommand(const Array<std::string>& args);
	// Engine, right after a save is loaded: every actor's BSP leaf found again from its location.
	void SaveGameLoaded();
	// An 8-bit (paletted) or 24/32-bit uncompressed Windows BMP as BGRA8 rows, top row first: the save thumbnails
	// (src/knowwonder/KWSave.cpp) and HP2's front end art.
	bool ReadBMP(const Array<uint8_t>& file, int& width, int& height, Array<uint8_t>& bgra);

	// What the player should feel (src/knowwonder/KWHaptics.cpp): vibration of the phone or a gamepad on Android, nothing elsewhere.
	// strength is 0 to 1; HapticLanded takes the downward speed (units per second) of the player's landing; TickHaptics, once a tick,
	// turns a loss of Harry's health into a Damage.
	enum class HapticKind { Damage = 1, Landed = 2 };
	void Haptic(HapticKind kind, float strength);
	void HapticLanded(float fallSpeed);
	void TickHaptics();

	// The encodings of the translated texts (src/knowwonder/KWTextEncoding.cpp, docs/translation.md): HP1's and HP2's fonts only
	// have Windows-1252 glyphs, the other letters are drawn from a TrueType font (src/hp1/HP1Cyrillic.cpp). All are single-byte
	// except Utf8 (Chinese), whose characters are code points.
	enum class TextEncoding { Cp1251, Cp1257, Georgian, Cp1250, Utf8 };
	// "cp1251", "cp1257", "cp1250", "geo" or "utf8" (the --text-encoding= values); false for any other name
	bool ParseTextEncoding(const std::string& name, TextEncoding& encoding);
	// The character a byte (0x80..0xFF) stands for in the encoding; 0 when the game's own font glyph at that byte is the right one
	char32_t TextByteToUnicode(TextEncoding encoding, unsigned char c);
	// The capital of a lower-case letter (Cyrillic, Latin Extended-A), the letter itself when it has none: for fonts that draw capitals only
	char32_t TextCapitalOf(char32_t cp);

	// Line breaks in text without spaces, Chinese (src/knowwonder/KWTextWrap.cpp). A wide character is a Chinese one or its punctuation.
	bool IsWideCharacter(char32_t c);
	// Whether a line may end between these two characters
	bool LineBreakAllowed(char32_t previous, char32_t next);
	// UTF-8 text cut everywhere a line may end (RenderSubsystem::FindTextBlocks); text without wide characters stays in one piece
	std::vector<std::string> SplitWideText(const std::string& text);
	// The text with \n (backslash, n: the menus' line break) where a line reaches the width; unchanged without wide characters
	std::string WrapWideText(const std::string& text, float width, const std::function<float(const std::string&)>& measure);
	// The menus' wrapped texts (UWindowWrappedTextArea) break such text too; once, when the class is loaded
	void WrapMenuText();
	// Engine::LoadMap, after the LevelInfo is found: UGameEngine::LoadMap sets an empty LevelEnterText to URL.Map
	// ("Lev_Tut1.unr"); HPConsole.doLevelSave names the save slot (and its thumbnail) after it.
	void LevelInfoLoaded(ULevelInfo* levelInfo, const std::string& urlMap);
	// Engine::LoadMap / LoginPlayer and OnFrameRendered: how long each part of a level change took, one log line per change
	// (src/knowwonder/KWTravel.cpp). A mark names the part that has just ended.
	void TravelTimeStart(const std::string& map);
	void TravelTimeMark(const char* name);
	void TravelTimeLoaded();
	// Engine::LoginPlayer, at the end: the level is loaded and its player in place
	void MapLoaded();
	void TravelTimeFrame();

	// UActor::UpdateBspInfo: world space render box of a skeletal mesh actor (culling, BSP placement).
	BBox GetRenderBoundingBox(UActor* actor, USkeletalMesh* mesh);
	// Actor.GetWorldCollisionBox for a skeletal mesh: the mesh's bounding box through GetMeshCoords (src/knowwonder/Anim).
	BBox GetSkeletalCollisionBox(UActor* actor, USkeletalMesh* mesh);

	// LightmapBuilder (BSP light maps, src/knowwonder/KWLightmap.cpp). SetAmbientLight: the zone ambient a light map starts with.
	vec3 LightmapAmbient(UZoneInfo* zone);
	// The spell cursor's world Trace hit something short of its end: logged (src/knowwonder/KWDebug.cpp).
	void LogCursorTrace(UActor* self, const vec3& start, const vec3& end, const CollisionHit& hit);
	// AddStaticLights/AddDynamicLights, instead of LightEffect::Run: a light's reach per lumel (0..1, shadow included)
	// with LightSource and LightRadiusInner. Returns false for the light effects left to SurrealEngine.
	bool LightmapIllumination(UActor* light, int size, const vec3* locations, const vec3& base, const vec3& normal, const float* shadowmap, float* result);
	// AddLightContribution: adds (bDarkLight: subtracts) the light's colour, clamped like HP1's 7-bit light maps.
	void AddLightmapLight(UActor* light, const float* illumination, vec3* lightcolors, int size);
	// GetMoverLightmap for a bDynamicLightMover: the lights a surface (world space point and normal) is lit by, the
	// lights permeating the mover's BSP leaf in front of the surface. Appends to `lights`.
	void DynamicMoverLights(UActor* mover, const vec3& point, const vec3& normal, std::vector<UActor*>& lights);

	// Engine::Tick, after PlayerCalcView: the camera's horizontal FOV for the window's aspect ratio.
	float ViewFovAngle(float fovAngle, int width, int height);
	// Engine::CalcView: Settings > First person (Android) moves the camera into Harry's head while he walks about
	void FirstPersonView(UActor*& cameraActor, vec3& location, Rotator& rotation);
	// Widescreen 2D (src/knowwonder/KWCanvas.cpp). RenderSubsystem::ResetCanvas: UI scale for the viewport height.
	float CanvasUIScale(int viewportHeight);
	// RenderSubsystem::ResetCanvas / PostRender: full-width canvas (HUD), or the centred 4:3 area (console/menus).
	void SetCanvasArea(SceneNode& frame, float uiscale, bool menuArea);
	// RenderSubsystem::DrawText: where a line of centred text (Canvas.bCenter) starts, OrgX left out (src/knowwonder/KWCanvas.cpp).
	float CenteredTextLineX(float curX, float lineWidth);
	// Engine::OnWindowMouseMove: OS mouse position (pixels) to menu canvas units, for HPConsole's WindowsMouseX/Y.
	void MenuMousePosition(float& x, float& y);
	void MenuToPixels(float& x, float& y); // the inverse: a point of the menu canvas to viewport pixels
	// Engine::ConsoleCommand "getres": common modes up to the desktop size, with the options page's 1024x768 cap lifted.
	std::string AvailableResolutions(GameWindow* window);
	// The modes behind it, smallest first, none under 640x480: the common ones that fit the desktop (screen size times
	// dpiScale), the desktop itself and currentX x currentY (skipped when 0). HP2's front end lists them too.
	std::vector<std::pair<int, int>> ResolutionModes(double dpiScale, int currentX, int currentY);
	// RenderSubsystem::DrawGame: the screen flash from HP1's FlashFog (its W replaces FlashScale).
	void ViewFlashParams(UPlayerPawn* player, vec3& flashScale, vec3& flashFog);
	// Engine::LoadMap / LoadFromSaveFile: HP1's loading screen. LoadMapFadeOut at the start (fade to black over
	// Console.FadeoutTime), LoadMapLevelInfo once the new LevelInfo is loaded (Console.DrawLevelInfo) (src/knowwonder/KWView.cpp).
	// With a hub map that seamless travel cuts over to, neither.
	void LoadMapFadeOut(const std::string& map = {});
	void LoadMapLevelInfo(ULevelInfo* levelInfo);
	// How many seconds ago LoadMapLevelInfo last drew the loading screen, once (then negative until the next one). For
	// the mods (src/hp1/mods/LoadingScreenHold.cpp).
	float TakeLoadingScreenAge();

	// USurrealAudioDevice::Update, in place of UpdateMusic (src/knowwonder/KWSound.cpp): Galaxy's music update (song
	// changes with fades, looping unless bDontLoopSong, bSongFinished). Returns the music volume (0-1) to set.
	float UpdateMusic(AudioDevice* device, UPlayerPawn* player, uint8_t musicVolume, uint8_t soundVolume, int latency);
	// HP1 (Galaxy): the gain the mixer gives a song on top of its music volume, from the ini's SoundVolume (KWSound.cpp)
	float MusicMixGain(uint8_t soundVolume);

	// Collision (src/knowwonder/KWCollision.cpp): actors with CollideType CT_Box are oriented boxes, not cylinders.
	bool IsBoxCollider(UActor* actor);
	// FCollisionHash::GetActorExtent: the world box of the actor's collision primitive (CollisionSystem::AddToCollision).
	BBox ActorWorldCollisionBox(UActor* actor);
	// UActor::TryMove: whether the moving actor is stopped by (and bumps) another one, or touches it.
	bool IsBlockedBy(UActor* self, UActor* other);
	// TraceTester::TraceActor: swept cylinder (height/radius 0 = ray) against the box; returns tmax on a miss.
	double BoxActorTrace(UActor* actor, const dvec3& origin, double tmin, const dvec3& dirNormalized, double tmax, double height, double radius, vec3& outNormal);
	// OverlapTester::CylinderActorOverlap / SphereActorOverlap / IsOverlapping.
	bool BoxActorOverlapCylinder(UActor* actor, const dvec3& center, double height, double radius);
	bool BoxActorOverlapSphere(UActor* actor, const dvec3& center, double radius);

	// UPawn::Tick: APawn::performPhysics' AvgPhysicsTime running average (src/knowwonder/KWPawn.cpp).
	void PawnPhysicsTime(UPawn* pawn, float elapsed);
	// UPawn::TickRotating / UPlayerPawn::TickRotating: APawn::physicsRotation.
	void PawnPhysicsRotation(UPawn* pawn, float elapsed);
	// UActor::Tick, first: the Tick overrides of HP1's native actor classes. AParticleFX::Tick ages the system and
	// destroys it when done (src/knowwonder/KWParticleFX.cpp); AWind::Tick moves the wind's fluctuation (src/knowwonder/KWWind.cpp).
	void TickNativeActor(UActor* actor, float elapsed);
	// UActor::Spawn, after the class defaults are copied: what the native class constructor sets (AParticleFX: Age 0).
	void ActorConstructed(UActor* actor);
	// UActor::Destroy: frees the particle list.
	void ParticleFXDestroyed(UActor* actor);
	// UActor::UpdateBspInfo for DrawType DT_Particles.
	BBox GetParticleBoundingBox(UActor* actor);
	// VisibleActor::DrawTranslucent for DrawType DT_Particles: URender::DrawParticleSystem (src/knowwonder/KWParticleRender.cpp).
	void DrawParticleSystem(VisibleFrame* frame, UActor* actor);
	// VisibleFrame::Process, before the BSP walk: Shadow.Update for every drawn actor whose shadow area is on screen
	// (URender::SetupDynamics, src/knowwonder/KWActorRender.cpp).
	void UpdateActorShadows(VisibleFrame* frame);
	// VisibleFrame::DrawCoronas (VisibleActor::Process no longer collects them): HP1's coronas, from the lights
	// permeating the camera's BSP leaf, faded in and out (src/knowwonder/KWActorRender.cpp).
	void DrawCoronas(VisibleFrame* frame);
	// Mesh drawing (VisibleMesh, KW::DrawSkeletalMesh): Actor.Opacity < 1 alpha blends the mesh. MeshOpacity once per
	// actor, ApplyOpacityFlags on each face's flags before the translucent-pass test, ApplyOpacityVertices before drawing.
	float MeshOpacity(UActor* actor);
	void ApplyOpacityFlags(float opacity, uint32_t& polyFlags);
	void ApplyOpacityVertices(float opacity, GouraudVertex* vertices, int count);

	// UPawn::TickMoveTo: APawn::moveToward. Returns true when the latent move is done.
	bool PawnMoveToward(UPawn* pawn, const vec3& dest);
	// UPawn::Tick latent polls: MoveToward / StrafeFacing (with AlterDestination), WaitForLanding (LongFall).
	// True when the latent action is done.
	bool PawnPollMoveToward(UPawn* pawn);
	bool PawnPollStrafeFacing(UPawn* pawn);
	// UPawn::TickRotateTo: APawn::rotateToward (DesiredRotation; true when facing the focal point).
	bool PawnRotateToward(UPawn* pawn, const vec3& focalPoint);
	// UPawn::TurnTo / TurnToward and their latent polls: one step of the turn (flying acceleration + rotateToward).
	bool PawnTurnStep(UPawn* pawn, const vec3& focus);
	void PawnStartTurnTo(UPawn* pawn);
	// UPawn::MoveTo / MoveToward / StrafeTo / StrafeFacing: the first step when the latent move starts.
	void PawnStartMove(UPawn* pawn);
	bool PawnPollWaitForLanding(UPawn* pawn, float elapsed);
	// UActor::TickWalking / TickFalling on a wall hit: APawn::Mount (ledge grab). True if Pawn.Mount was raised.
	bool PawnMount(UPawn* pawn, const vec3& delta, const CollisionHit& hit);
	// UActor::PreparePawnMovementTick / TickRolling: whether this physics mode fires FellOutOfWorld in zone 0.
	bool PhysicsChecksLeftWorld(UActor* actor);
	// UActor::TickWalking / TickRolling losing the floor: the Falling event, then PHYS_Falling unless the script
	// changed the physics itself. True if the actor is now falling.
	bool StartFalling(UActor* actor);
	// UActor::ShouldAbortJumping (no floor ahead): MayFall, stop at the ledge or start falling. True = stopped.
	bool PawnWalkOffLedge(UPawn* pawn);

	// UActor::TickPhysics for PHYS_Interpolating: an InterpolationManager runs its native performPhysics (moves its
	// Owner along the InterpolationPoint path) instead of upstream's TickInterpolating (src/knowwonder/KWInterpolation.cpp).
	bool IsInterpolationManager(UActor* actor);
	void InterpolationManagerPhysics(UActor* manager, float elapsed);

	// FCoords::OrthoRotation (Core.dll): the rotator of an orthonormal frame (src/knowwonder/KWInterpolation.cpp).
	Rotator OrthoRotation(const vec3& x, const vec3& y, const vec3& z);

	// Bones (src/knowwonder/Anim/KWSkeletal.cpp, src/knowwonder/KWAttach.cpp).
	// USkeletalMesh::GetBoneCoords: world origin and axes of a bone of the actor's current pose.
	bool GetBoneCoords(UActor* actor, USkeletalMesh* mesh, int bone, vec3& origin, vec3& x, vec3& y, vec3& z);
	// The weapon frame (WeaponBoneIndex + WeaponAdjust) of a skeletal mesh, in world space.
	bool SkeletalWeaponFrame(UActor* actor, USkeletalMesh* mesh, vec3& origin, vec3& x, vec3& y, vec3& z);
	// VisibleMesh::DrawMesh, after drawing a pawn: HP1's weapon placement. Sets Pawn.WeaponLoc/WeaponRot and returns
	// the weapon frame -> world matrix if the pawn's mesh has a weapon bone (the weapon's third person mesh goes there).
	bool PawnWeaponFrame(UPawn* pawn, mat4& frameToWorld);
	// Around drawing that weapon: a skeletal weapon mesh (Harry's WandMesh) is placed in the frame instead of at its
	// own Location/Rotation, with this DrawScale (ThirdPersonScale).
	void BeginWeaponDraw(UActor* weapon, const mat4& frameToWorld, float drawScale);
	void EndWeaponDraw();
	// UActor::TickTrailer: AActor::physTrailer (follows the owner, or the owner's bone AnimBone-1).
	void PhysTrailer(UActor* actor);

	// UIceTexture::UpdateFrame: Fire.dll's IceTexture (refraction of SourceTexture through GlassTexture, panning).
	void UpdateIceTexture(UIceTexture* ice, float frameTime);

	// The folder entry whose name matches `name` ignoring case (the games' folder and file names vary in case),
	// empty if there is none (src/knowwonder/KWIcon.cpp)
	std::filesystem::path FindIgnoringCase(const std::filesystem::path& folder, const std::string& name);
}
