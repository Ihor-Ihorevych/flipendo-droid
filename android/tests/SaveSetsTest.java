package io.github.flipendo.spike;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

/** Desktop tests of SaveSets (no Android): android/tests/run.sh compiles and runs them. */
public final class SaveSetsTest {
    private static int failures = 0;

    private static void check(boolean ok, String name) {
        System.out.println((ok ? "PASS " : "FAIL ") + name);
        if (!ok) failures++;
    }

    private static void write(File f, String text) throws IOException {
        f.getParentFile().mkdirs();
        Files.write(f.toPath(), text.getBytes(StandardCharsets.UTF_8));
    }

    private static String read(File f) throws IOException {
        return new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8);
    }

    public static void main(String[] args) throws Exception {
        File game = Files.createTempDirectory("savesets").toFile();
        File save = new File(game, "Save");
        // a game with the updated movement installed: two saves (made with the mod) and the thumbnails the game ships
        write(new File(save, "Save0.usa"), "mod slot 0");
        write(new File(save, "Save1.usa"), "mod slot 1");
        write(new File(save, "GameSaveInfo0"), "mod info 0");
        write(new File(save, "Slot0.txt"), "Lev1\n1");
        write(new File(save, "SGS Lev_tut1.bmp"), "thumbnail");
        File autoload = new File(game, "autoload.txt");

        // movement -> original: the mod's saves are put aside, the originals start empty, the thumbnails come along
        SaveSets.swap(game, "movement", "none", autoload);
        check(new File(game, "Save.movement/Save0.usa").isFile() && read(new File(game, "Save.movement/Save1.usa")).equals("mod slot 1"), "the mod's saves wait in Save.movement");
        check(!new File(save, "Save0.usa").exists() && !new File(save, "GameSaveInfo0").exists() && !new File(save, "Slot0.txt").exists(), "the original set starts with no saves");
        check(new File(save, "SGS Lev_tut1.bmp").isFile(), "the shipped thumbnails are in the new Save folder");

        // a save in the original set
        write(new File(save, "Save0.usa"), "original slot 0");

        // original -> movement: the mod's saves are back, the original ones wait in Save.original
        SaveSets.swap(game, "none", "movement", autoload);
        check(read(new File(save, "Save0.usa")).equals("mod slot 0") && read(new File(save, "Save1.usa")).equals("mod slot 1"), "the mod's saves are back");
        check(read(new File(game, "Save.original/Save0.usa")).equals("original slot 0"), "the original save waits in Save.original");
        check(!new File(game, "Save.movement").exists(), "no stale folder of the set in use");

        // the Devil's Snare switch: movement -> original with a slot to load: that slot goes over, what was there is kept
        write(autoload, "0\n");
        write(new File(save, "Save0.usa"), "mod slot 0 at the snare");
        SaveSets.swap(game, "movement", "none", autoload);
        check(read(new File(save, "Save0.usa")).equals("mod slot 0 at the snare"), "the slot to load is in the original set");
        check(read(new File(save, "Save0.usa.before-switch")).equals("original slot 0"), "what was in that slot is kept");
        check(!new File(save, "Save1.usa").exists(), "the other slots stay in their own set");
        check(read(new File(game, "Save.movement/Save1.usa")).equals("mod slot 1"), "the mod's other save is untouched");

        // lowercase save folder (a Windows copy)
        File game2 = Files.createTempDirectory("savesets2").toFile();
        write(new File(game2, "save/Save0.usa"), "x");
        SaveSets.swap(game2, "none", "movement", null);
        check(new File(game2, "save.original/Save0.usa").isFile() && new File(game2, "save").isDirectory(), "a lowercase save folder is kept lowercase");

        // a folder in the way is renamed, never deleted
        File game3 = Files.createTempDirectory("savesets3").toFile();
        write(new File(game3, "Save/Save0.usa"), "now");
        write(new File(game3, "Save.original/Save0.usa"), "stale");
        SaveSets.swap(game3, "none", "movement", null);
        int olds = 0;
        for (File f : game3.listFiles()) if (f.getName().startsWith("Save.original.old-")) olds++;
        check(olds == 1 && read(new File(game3, "Save.original/Save0.usa")).equals("now"), "a folder in the way is renamed, not deleted");

        System.out.println(failures == 0 ? "ALL PASSED" : failures + " FAILED");
        System.exit(failures == 0 ? 0 : 1);
    }
}
