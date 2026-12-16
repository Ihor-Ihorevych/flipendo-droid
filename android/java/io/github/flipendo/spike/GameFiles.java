package io.github.flipendo.spike;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.List;

/**
 * What Harry Potter 1's or 2's folder needs before the engine can start at all, checked before every start: without any of these
 * the engine stops with a fatal error on a black screen. Plain Java (no Android), so the desktop tests (android/tests/run.sh) run it.
 */
final class GameFiles {
    private GameFiles() {
    }

    /**
     * Completes what can be completed from the folder itself, then returns what the game still lacks (empty when it can start):
     * a multi-language installer keeps the inis and texts in System/&lt;language number&gt; until setup moves them up, and a game
     * that has run on a PC has its own inis even when the shipped defaults were not copied.
     */
    static List<String> prepare(File gameDir, boolean hp2) {
        File system = IniRepair.child(gameDir, "System");
        if (system != null && IniRepair.child(system, "Default.ini") == null) {
            takeLanguageFolder(system);
            standIn(system, hp2 ? "Game.ini" : "HP.ini", "Default.ini");
        }
        if (system != null && IniRepair.child(system, "DefUser.ini") == null) {
            standIn(system, "User.ini", "DefUser.ini");
        }
        List<String> missing = new ArrayList<>();
        String[] files = hp2 ? new String[] { "Core.u", "Engine.u", "Default.ini", "DefUser.ini" }
                : new String[] { "Core.u", "Engine.u", "IpDrv.u", "Default.ini", "DefUser.ini" };
        for (String name : files) {
            File f = IniRepair.child(system, name);
            if (f == null || !f.isFile()) missing.add("System/" + name);
        }
        for (String name : new String[] { "Maps", "Textures" }) {
            File f = IniRepair.child(gameDir, name);
            if (f == null || !f.isDirectory()) missing.add(name);
        }
        return missing;
    }

    /** The files of the lowest-numbered System/&lt;n&gt; that has a Default.ini, into System; what System already has stays. */
    private static void takeLanguageFolder(File system) {
        File[] children = system.listFiles();
        File best = null;
        for (int i = 0; children != null && i < children.length; i++) {
            File c = children[i];
            if (!c.isDirectory() || !c.getName().matches("\\d{1,6}") || IniRepair.child(c, "Default.ini") == null) continue;
            if (best == null || Integer.parseInt(c.getName()) < Integer.parseInt(best.getName())) best = c;
        }
        File[] files = best == null ? null : best.listFiles();
        for (int i = 0; files != null && i < files.length; i++) {
            if (files[i].isFile() && IniRepair.child(system, files[i].getName()) == null) {
                copy(files[i], new File(system, files[i].getName()));
            }
        }
    }

    private static void standIn(File system, String from, String to) {
        if (IniRepair.child(system, to) != null) return;
        File source = IniRepair.child(system, from);
        if (source != null && source.isFile()) copy(source, new File(system, to));
    }

    /** Through a temporary name: a copy cut short must not look like the file next time. */
    private static void copy(File from, File to) {
        File part = new File(to.getPath() + ".flipendo-part");
        try {
            InputStream in = new FileInputStream(from);
            try {
                OutputStream out = new FileOutputStream(part);
                try {
                    byte[] buf = new byte[1 << 16];
                    for (int n; (n = in.read(buf)) > 0; ) out.write(buf, 0, n);
                } finally {
                    out.close();
                }
            } finally {
                in.close();
            }
            if (!part.renameTo(to)) part.delete();
        } catch (IOException e) {
            part.delete(); // the file stays missing and is reported
        }
    }
}
