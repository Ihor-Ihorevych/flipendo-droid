// Entry point of the browser build: the game files are in /game (the page unpacks the player's zip there), the renderer is
// the engine's OpenGL ES 3.0 device (WebGL2).
#include "Utils/Array.h"
#include "GameApp.h"
#include <fstream>
#include <iostream>
#include <emscripten.h>
#include "Engine.h"
#include "GameWindow.h"

namespace HP1::Mods { void SetFrameLimit(int fps); } // src/hp1/mods/FrameLimit.cpp

// Mouse movement while the page holds the pointer lock (see SDL3DisplayWindow::OnMouseMotion)
extern "C" EMSCRIPTEN_KEEPALIVE void flipendo_raw_mouse(int dx, int dy)
{
	if (engine)
		engine->OnWindowRawMouseMove(dx, dy);
}

// The page's choice of picture size, in pixels (the shape of the screen: widescreen on a phone). The engine's viewport follows the window
// (Engine.cpp, SetViewportRect with the window's pixel size) and the render device resizes at the next frame.
extern "C" EMSCRIPTEN_KEEPALIVE void flipendo_set_resolution(int w, int h)
{
	if (engine && engine->window && w >= 320 && h >= 200 && w <= 4096 && h <= 4096)
		engine->window->SetFrameGeometry(Rect::xywh(0.0, 0.0, w, h));
}

// The page's Max FPS setting while the game runs (the first value goes in as --fps=<n> on the command line)
extern "C" EMSCRIPTEN_KEEPALIVE void flipendo_set_fps_limit(int fps)
{
	HP1::Mods::SetFrameLimit(fps);
}

int main(int argc, char** argv)
{
	try
	{
		Array<std::string> args;
		args.push_back("--autolaunch");
		args.push_back("--skip-splash");
		args.push_back("--logfile=/game/flipendo.log");
		args.push_back("/game");
		args.push_back("--renderer=opengl");
		// the page's Max FPS at boot (Emscripten reads Module.arguments only when the script loads, before the page knows the setting)
		{
			std::ifstream file("/fps.txt");
			int fps = 0;
			if (file >> fps && fps > 0)
				args.push_back("--fps=" + std::to_string(fps));
		}
		for (int i = 1; i < argc; i++)
			args.push_back(argv[i]);
		GameApp app;
		return app.main(std::move(args));
	}
	catch (const std::exception& e)
	{
		std::cout << e.what() << std::endl;
		return 1;
	}
}
