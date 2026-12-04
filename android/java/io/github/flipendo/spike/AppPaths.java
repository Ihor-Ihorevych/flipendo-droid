package io.github.flipendo.spike;

import android.content.Context;

import java.io.File;

/**
 * Where the app keeps the game folders and its settings files. The default is the app's own folder on shared storage
 * (getExternalFilesDir, /sdcard/Android/data/io.github.flipendo.spike/files/), which needs no storage permission. Earlier versions
 * used folders at the storage root (/sdcard/FlipendoHP, FlipendoHP2, FlipendoHP3, FlipendoPS1, FlipendoPS2); one of those is still
 * used when it already holds the game and "All files access" is granted, so nothing breaks for a phone that has it set up.
 *
 * The settings and log files (renderer choice, language, flipendo.log, crash.txt...) always live in config(): they are small and the
 * C++ side finds them through the FLIPENDO_ROOT environment variable (FlipendoActivity.onCreate).
 */
public final class AppPaths {
    private AppPaths() {}

    static final String LEGACY_HP1 = "/sdcard/FlipendoHP";
    static final String LEGACY_HP2 = "/sdcard/FlipendoHP2";
    static final String LEGACY_HP3 = "/sdcard/FlipendoHP3";
    static final String LEGACY_PS1 = "/sdcard/FlipendoPS1";
    static final String LEGACY_PS2 = "/sdcard/FlipendoPS2";

    private static volatile Context app;
    private static volatile File base;
    private static volatile String hp1 = LEGACY_HP1, hp2 = LEGACY_HP2, hp3 = LEGACY_HP3;

    /** Sets the paths up (once per process, from App.onCreate); later calls only refresh them. */
    public static synchronized void init(Context context) {
        if (app == null) {
            Context c = context.getApplicationContext();
            app = c != null ? c : context;
            File dir = app.getExternalFilesDir(null);
            if (dir == null) {
                dir = app.getFilesDir();
            }
            base = dir;
        }
        refresh();
    }

    /** The app's own folder: /sdcard/Android/data/io.github.flipendo.spike/files (getFilesDir when there is no shared storage). */
    public static File base() {
        return base != null ? base : new File("/sdcard/Android/data/io.github.flipendo.spike/files");
    }

    /**
     * Picks again between the app's folders and the old ones at the storage root; call it when the permission may have changed.
     * An old game folder wins only while it is readable and holds the game, so a phone without the permission falls back to the new place.
     */
    public static synchronized void refresh() {
        File b = base();
        hp1 = legacyOr("hp1", LEGACY_HP1, new File(b, "FlipendoHP").getPath());
        hp2 = legacyOr("hp2", LEGACY_HP2, new File(b, "FlipendoHP2").getPath());
        hp3 = legacyOr("hp3", LEGACY_HP3, new File(b, "FlipendoHP3").getPath());
        Ps1Setup.setRoot(legacyRootOr(LEGACY_PS1, new File(b, "FlipendoPS1").getPath()));
        Ps2Setup.setRoot(legacyRootOr(LEGACY_PS2, new File(b, "FlipendoPS2").getPath()));
        bringOldSettings();
    }

    /**
     * The choices an earlier version kept in /sdcard/FlipendoHP (renderer, language) are copied into config() once, so an update
     * that keeps playing from the old folders keeps them too. A choice already made in the new place is never overwritten.
     */
    private static void bringOldSettings() {
        if (!canReadLegacy()) {
            return;
        }
        for (String name : new String[] { FlipendoActivity.RENDERER_FILE, FlipendoActivity.RENDERER_FILE_HP3, SetupActivity.CHOSEN_LANG }) {
            File old = new File(LEGACY_HP1, name), now = configFile(name);
            if (now.exists() || !old.isFile()) {
                continue;
            }
            String value = SetupActivity.readSmallFile(old);
            if (value == null || value.isEmpty()) {
                continue;
            }
            try {
                now.getParentFile().mkdirs();
                SetupActivity.writeSmallFile(now, value);
            } catch (java.io.IOException e) {
                android.util.Log.w("flipendo", "could not bring " + name + " over: " + e);
            }
        }
    }

    private static boolean canReadLegacy() {
        return app != null && SetupActivity.hasStorageAccess(app);
    }

    private static String legacyOr(String game, String legacy, String fresh) {
        if (canReadLegacy() && SetupActivity.findGameFor(game, new File(legacy), 2) != null) {
            return legacy;
        }
        return fresh;
    }

    private static String legacyRootOr(String legacy, String fresh) {
        if (canReadLegacy()) {
            String[] names = new File(legacy).list();
            if (names != null && names.length > 0) {
                return legacy;
            }
        }
        return fresh;
    }

    /** The folder of the settings and log files (the same folder as HP1's default game folder). */
    public static String config() {
        return new File(base(), "FlipendoHP").getPath();
    }

    public static File configFile(String name) {
        return new File(config(), name);
    }

    /** A game's default folder: "hp1", "hp2" or "hp3" (a self pack unpacks there, the player copies the game there). */
    public static String gameDir(String game) {
        return "hp2".equals(game) ? hp2 : "hp3".equals(game) ? hp3 : hp1;
    }

    /** A game's folder under the app's own folder, whatever an old folder holds: what to tell the player to copy the game to. */
    public static String freshGameDir(String game) {
        return new File(base(), "hp2".equals(game) ? "FlipendoHP2" : "hp3".equals(game) ? "FlipendoHP3" : "FlipendoHP").getPath();
    }

    /** A game's old folder at the storage root. */
    public static String legacyGameDir(String game) {
        return "hp2".equals(game) ? LEGACY_HP2 : "hp3".equals(game) ? LEGACY_HP3 : LEGACY_HP1;
    }

    /**
     * True when a game's old folder at the storage root seems to exist but cannot be read for lack of "All files access": the player
     * has to allow it (or copy the game into the app's folder) for the game to be found.
     */
    public static boolean legacyNeedsAccess(String game) {
        return app != null && !SetupActivity.hasStorageAccess(app) && new File(legacyGameDir(game)).exists();
    }
}
