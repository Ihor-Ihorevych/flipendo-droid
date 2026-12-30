package io.github.flipendo.spike;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.List;

/** Desktop tests of GameFiles (no Android): android/tests/run.sh compiles and runs them. */
public final class GameFilesTest {
    private static int failures = 0;

    private static void check(boolean ok, String name) {
        System.out.println((ok ? "PASS " : "FAIL ") + name);
        if (!ok) failures++;
    }

    private static void write(File f, String text) throws IOException {
        f.getParentFile().mkdirs();
        Files.write(f.toPath(), text.getBytes(StandardCharsets.ISO_8859_1));
    }

    private static String read(File f) throws IOException {
        return f.isFile() ? new String(Files.readAllBytes(f.toPath()), StandardCharsets.ISO_8859_1) : null;
    }

    private static File game() throws IOException {
        File dir = Files.createTempDirectory("gamefiles").toFile();
        for (String f : new String[] { "Core.u", "Engine.u", "IpDrv.u", "HP.exe" }) write(new File(dir, "System/" + f), f);
        new File(dir, "Maps").mkdirs();
        new File(dir, "Textures").mkdirs();
        return dir;
    }

    private static File install(String system, String... files) throws IOException {
        File dir = Files.createTempDirectory("gamefind").toFile();
        for (String f : files) write(new File(dir, system + "/" + f), f);
        return dir;
    }

    private static void finding() throws IOException {
        File hp2 = install("system", "Core.u", "Engine.u", "hgame.u", "HPModels.u", "Game.exe");
        check(GameFiles.isGame(true, hp2) && !GameFiles.isGame(false, hp2), "HP2 by its program");
        File renamed = install("system", "Core.u", "Engine.u", "HGame.u", "HPModels.u", "Harry Potter II.exe");
        check(GameFiles.isGame(true, renamed) && !GameFiles.isGame(false, renamed), "HP2 with a renamed program, by its packages");
        File shouting = install("SYSTEM", "GAME.EXE");
        check(GameFiles.isGame(true, shouting), "HP2 whose names are in capitals");
        File hp1 = install("System", "Core.u", "HarryPotter.u", "HPBase.u", "HPModels.u");
        check(GameFiles.isGame(false, hp1) && !GameFiles.isGame(true, hp1), "HP1 without HP.exe, by its packages");
        File hp3 = install("system", "Core.u", "Engine.u", "HGame.u", "kwGame.u", "hp3.exe");
        check(!GameFiles.isGame(true, hp3) && !GameFiles.isGame(false, hp3), "HP3 (which has an HGame.u too) is neither");
        check(hp2.equals(GameFiles.find(true, new File(hp2, "system"), 0)), "the System folder itself stands for the game");
        check(GameFiles.find(true, hp2.getParentFile().getParentFile(), 0) == null, "depth 0 does not look inside");
        File outer = Files.createTempDirectory("gamefind").toFile();
        write(new File(outer, "EA Games/HP2/system/hgame.u"), "x");
        write(new File(outer, "EA Games/HP2/system/HPModels.u"), "x");
        check(new File(outer, "EA Games/HP2").equals(GameFiles.find(true, outer, 2)), "two folders deeper is found");
        check(GameFiles.find(true, outer, 1) == null, "but not past the depth");
        check(GameFiles.find(true, new File(outer, "nope"), 2) == null, "a missing folder has no game");
    }

    public static void main(String[] args) throws Exception {
        finding();
        File dir = game();
        write(new File(dir, "System/Default.ini"), "def");
        write(new File(dir, "System/DefUser.ini"), "user");
        write(new File(dir, "System/1/Default.ini"), "other");
        check(GameFiles.prepare(dir, false).isEmpty(), "a complete game is missing nothing");
        check("def".equals(read(new File(dir, "System/Default.ini"))), "and its Default.ini stays");

        // a multi-language installer's copy: the inis and texts are in System/<language number> until setup moves them up
        dir = game();
        write(new File(dir, "System/2/Default.ini"), "spanish");
        write(new File(dir, "System/1/Default.ini"), "english");
        write(new File(dir, "System/1/DefUser.ini"), "english user");
        write(new File(dir, "System/1/HPMenu.int"), "texts");
        write(new File(dir, "System/1/Core.u"), "must not replace");
        check(GameFiles.prepare(dir, false).isEmpty(), "the files of System/1 complete the game");
        check("english".equals(read(new File(dir, "System/Default.ini"))), "the lowest-numbered language is taken");
        check("english user".equals(read(new File(dir, "System/DefUser.ini"))), "with its DefUser.ini");
        check("texts".equals(read(new File(dir, "System/HPMenu.int"))), "and its texts");
        check("Core.u".equals(read(new File(dir, "System/Core.u"))), "a file System already has is not replaced");

        // no Default.ini anywhere, but the game has run on the PC
        dir = game();
        write(new File(dir, "System/HP.ini"), "ran");
        write(new File(dir, "System/User.ini"), "ran user");
        check(GameFiles.prepare(dir, false).isEmpty(), "HP.ini and User.ini stand in for the defaults");
        check("ran".equals(read(new File(dir, "System/Default.ini"))), "Default.ini from HP.ini");
        check("ran user".equals(read(new File(dir, "System/DefUser.ini"))), "DefUser.ini from User.ini");

        dir = game();
        write(new File(dir, "system2/Game.ini"), "x");
        List<String> missing = GameFiles.prepare(dir, false);
        check(missing.contains("System/Default.ini") && missing.contains("System/DefUser.ini"), "no ini at all is reported: " + missing);

        // a half-copied game
        dir = game();
        write(new File(dir, "System/Default.ini"), "def");
        write(new File(dir, "System/DefUser.ini"), "user");
        new File(dir, "Textures").delete();
        new File(dir, "System/IpDrv.u").delete();
        missing = GameFiles.prepare(dir, false);
        check(missing.size() == 2 && missing.contains("System/IpDrv.u") && missing.contains("Textures"), "no Textures and no IpDrv.u: " + missing);
        missing = GameFiles.prepare(dir, true);
        check(missing.size() == 1 && missing.contains("Textures"), "HP2 ships without IpDrv: " + missing);

        // names in another case
        dir = Files.createTempDirectory("gamefiles").toFile();
        for (String f : new String[] { "core.u", "ENGINE.U", "ipdrv.u", "default.ini", "defuser.ini" }) write(new File(dir, "system/" + f), f);
        new File(dir, "maps").mkdirs();
        new File(dir, "textures").mkdirs();
        check(GameFiles.prepare(dir, false).isEmpty(), "the case of the names does not matter");

        if (failures > 0) System.exit(1);
    }
}
