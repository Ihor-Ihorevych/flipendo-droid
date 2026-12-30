#include "Precomp.h"
#include "Test.h"
#include "GameFolder.h"
#include "UE1GameDatabase.h"
#include <filesystem>
#include <fstream>

// GameFolderSelection::GameRootFromPath: what a player gives (the install folder, its System folder, or the exe
// dragged onto SurrealEngine.exe, issue #37) becomes the install folder.

namespace
{
	struct FakeInstall
	{
		std::filesystem::path root;
		FakeInstall()
		{
			root = std::filesystem::temp_directory_path() / "flipendo_test_gamefolder" / "Harry Potter TM";
			std::filesystem::remove_all(root.parent_path());
			std::filesystem::create_directories(root / "System");
			std::ofstream(root / "System" / "HP.exe") << "x";
		}
		~FakeInstall()
		{
			std::error_code ec;
			std::filesystem::remove_all(root.parent_path(), ec);
		}
	};
}

TEST(GameRootFromPath_InstallFolderStays)
{
	FakeInstall game;
	CHECK(GameFolderSelection::GameRootFromPath(game.root.string()) == game.root.string());
}

TEST(GameRootFromPath_TrailingSeparatorAndQuotes)
{
	FakeInstall game;
	CHECK(GameFolderSelection::GameRootFromPath(game.root.string() + "/") == game.root.string());
	CHECK(GameFolderSelection::GameRootFromPath("\"" + game.root.string() + "\"") == game.root.string());
}

TEST(GameRootFromPath_ExeGoesToInstallFolder)
{
	FakeInstall game;
	CHECK(GameFolderSelection::GameRootFromPath((game.root / "System" / "HP.exe").string()) == game.root.string());
}

TEST(GameRootFromPath_SystemFolderGoesUp)
{
	FakeInstall game;
	CHECK(GameFolderSelection::GameRootFromPath((game.root / "System").string()) == game.root.string());
}

namespace
{
	void AddPackages(const FakeInstall& game, std::initializer_list<const char*> names)
	{
		for (const char* name : names)
			std::ofstream(game.root / "System" / name) << "x";
	}
}

TEST(FindGame_UnknownExecutableAlone)
{
	FakeInstall game; // its HP.exe is no known release and there are no packages
	std::string problem;
	CHECK(FindUE1GameInPath(game.root.string(), &problem).first == KnownUE1Games::UE1_GAME_NOT_FOUND);
	CHECK(problem.find("not a recognised version") != std::string::npos);
}

TEST(FindGame_HP1ByItsPackages)
{
	FakeInstall game;
	AddPackages(game, { "HarryPotter.u", "HPBase.u", "HPModels.u" });
	CHECK(FindUE1GameInPath(game.root.string()) == std::make_pair(KnownUE1Games::HARRYPOTTER1_433, std::string("HP.exe")));
	std::filesystem::remove(game.root / "System" / "HP.exe");
	CHECK(FindUE1GameInPath(game.root.string()) == std::make_pair(KnownUE1Games::HARRYPOTTER1_433, std::string("HP.exe")));
}

TEST(FindGame_HP2ByItsPackages)
{
	FakeInstall game;
	std::filesystem::remove(game.root / "System" / "HP.exe");
	AddPackages(game, { "hgame.u", "HPModels.u" });
	CHECK(FindUE1GameInPath(game.root.string()) == std::make_pair(KnownUE1Games::HARRYPOTTER2_433, std::string("Game.exe")));
	AddPackages(game, { "Game.exe" });
	CHECK(FindUE1GameInPath(game.root.string()) == std::make_pair(KnownUE1Games::HARRYPOTTER2_433, std::string("Game.exe")));
}

TEST(FindGame_HP3IsNotHP2)
{
	FakeInstall game;
	std::filesystem::remove(game.root / "System" / "HP.exe");
	AddPackages(game, { "HGame.u", "kwGame.u", "Core.u" });
	CHECK(FindUE1GameInPath(game.root.string()).first == KnownUE1Games::UE1_GAME_NOT_FOUND);
}

TEST(GameRootFromPath_MissingFolderUnchanged)
{
	CHECK(GameFolderSelection::GameRootFromPath("/no/such/folder") == std::string("/no/such/folder"));
	CHECK(GameFolderSelection::GameRootFromPath("") == std::string());
}
