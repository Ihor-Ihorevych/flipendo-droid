// What the page's touch controls read from the engine and ask of it, the browser's counterpart of the Android build's JNI bridge
// (android/jni/android_main.cpp): the overlay there shows SKIP only in a cutscene, hides the gameplay buttons in a menu, lets a finger
// draw in a spell lesson and saves on a button. The engines set these (HP1Touch.cpp, HP2Touch.cpp); the page polls flipendo_state().
#include <atomic>
#include <string>
#include <emscripten.h>

std::atomic<bool> g_lessonDrawing{false};  // HP1: a spell lesson is in its Draw state: a finger draws
std::atomic<bool> g_cutsceneActive{false}; // a cutscene holds Harry: SKIP shows, the gameplay controls hide
std::atomic<bool> g_onBroom{false};        // HP1: Harry flies a broom
std::atomic<bool> g_vendorActive{false};   // HP2: a vendor's offer is up: the finger is the mouse
std::atomic<bool> g_saveRequested{false};  // the SAVE button (HP1::TickSaveRequest / HP2::TickTouch take it)
std::atomic<bool> g_touchDown{false};      // a finger draws a lesson symbol (HP1::TickLessonTouch puts the wand under it)
std::atomic<float> g_touchX{0.5f}, g_touchY{0.5f}; // its place, 0..1 of the view
std::atomic<float> g_lessonTimeScale{1.0f}; // (Android: more drawing time with a gamepad) always 1 here
std::atomic<bool> g_touchPlay{false};      // the page's touch controls are in use: spell symbols are drawn bigger and scored gently (KWGesture.cpp)

void AndroidSetLevelName(const std::string&) {}

// HP1::TickSaveRequest saved to a slot: the page says so
void AndroidNotifySaved(int slot)
{
	EM_ASM({ if (window.flipendoOnSaved) window.flipendoOnSaved($0); }, slot);
}

extern "C"
{
	// bit 0 cutscene, 1 lesson drawing, 2 broom, 3 vendor offer
	EMSCRIPTEN_KEEPALIVE int flipendo_state()
	{
		return (g_cutsceneActive ? 1 : 0) | (g_lessonDrawing ? 2 : 0) | (g_onBroom ? 4 : 0) | (g_vendorActive ? 8 : 0);
	}

	EMSCRIPTEN_KEEPALIVE void flipendo_set_touch(float x, float y, int down)
	{
		g_touchX = x;
		g_touchY = y;
		g_touchDown = down != 0;
	}

	EMSCRIPTEN_KEEPALIVE void flipendo_request_save() { g_saveRequested = true; }

	EMSCRIPTEN_KEEPALIVE void flipendo_set_touch_play(int on) { g_touchPlay = on != 0; }
}
