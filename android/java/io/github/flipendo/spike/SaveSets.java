package io.github.flipendo.spike;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.Locale;

/**
 * HP1's two script sets, the original controls and the updated movement (the movement mod's packages), cannot read each other's
 * saved games. So each set has its own Save folder: Save is the one of the set that is installed, the other's waits beside it as
 * Save.original or Save.<mod>. The launcher swaps them when it changes the installed set (SetupActivity.applyMod). Plain Java,
 * tested on the desktop (android/tests/SaveSetsTest.java).
 */
final class SaveSets {
    private SaveSets() {
    }

    /** The folder the saves are in: Save (the ini's SavePath ../Save) or save (a Windows copy), whichever exists. */
    static File saveFolder(File game) {
        File upper = new File(game, "Save");
        File lower = new File(game, "save");
        return upper.isDirectory() ? upper : (lower.isDirectory() ? lower : upper);
    }

    /** The folder name suffix of a set ("none" is the originals). */
    static String tag(String mod) {
        return "none".equals(mod) ? "original" : mod;
    }

    /** A file of one slot (Save2.usa, GameSaveInfo2, Slot2.txt): what the Devil's Snare switch carries over. */
    static boolean isSlotFile(String name, String slot) {
        String n = name.toLowerCase(Locale.ROOT);
        return n.startsWith("save" + slot + ".") || n.equals("gamesaveinfo" + slot) || n.startsWith("gamesaveinfo" + slot + ".") || n.startsWith("slot" + slot + ".");
    }

    /** A save of some slot, as opposed to the files that belong to the game (the slot thumbnails it ships). */
    static boolean isSaveData(String name) {
        return name.toLowerCase(Locale.ROOT).matches("(save\\d|gamesaveinfo|slot\\d).*");
    }

    private static void copy(File from, File to) throws IOException {
        Files.copy(from.toPath(), to.toPath(), StandardCopyOption.REPLACE_EXISTING);
    }

    /**
     * Makes the Save folder of `to` the one in use: the one in use now (the saves of `from`) goes to Save.<from>, Save.<to> comes
     * back (or an empty folder starts, holding the files that are not saves). Nothing is ever deleted: a folder in the way is renamed.
     * `autoload` is the file that asks the game to load a slot once it is back up (the Devil's Snare switch writes it): that slot is
     * copied to the set that comes in, so the load works; what was in the slot there is kept as <file>.before-switch.
     */
    static void swap(File gameDir, String from, String to, File autoload) throws IOException {
        File save = saveFolder(gameDir);
        String name = save.getName();
        File stashFrom = new File(gameDir, name + "." + tag(from));
        File stashTo = new File(gameDir, name + "." + tag(to));
        if (stashFrom.exists() && !stashFrom.renameTo(new File(gameDir, stashFrom.getName() + ".old-" + System.currentTimeMillis()))) {
            throw new IOException("could not move " + stashFrom + " out of the way");
        }
        if (save.isDirectory() && !save.renameTo(stashFrom)) {
            throw new IOException("could not set the saved games aside");
        }
        if (stashTo.isDirectory()) {
            if (!stashTo.renameTo(save)) {
                stashFrom.renameTo(save); // put them back
                throw new IOException("could not bring back the saved games of " + tag(to));
            }
        } else {
            if (!save.mkdirs() && !save.isDirectory()) {
                stashFrom.renameTo(save);
                throw new IOException("could not make " + save);
            }
            File[] shared = stashFrom.listFiles();
            for (File f : shared != null ? shared : new File[0]) {
                if (f.isFile() && !isSaveData(f.getName())) {
                    copy(f, new File(save, f.getName()));
                }
            }
        }
        String slot = "";
        if (autoload != null && autoload.isFile()) {
            slot = new String(Files.readAllBytes(autoload.toPath()), StandardCharsets.UTF_8).trim();
        }
        if (slot.matches("\\d+")) {
            File[] files = stashFrom.listFiles();
            for (File f : files != null ? files : new File[0]) {
                if (f.isFile() && isSlotFile(f.getName(), slot)) {
                    File target = new File(save, f.getName());
                    if (target.exists()) {
                        target.renameTo(new File(save, f.getName() + ".before-switch"));
                    }
                    copy(f, target);
                }
            }
        }
    }
}
