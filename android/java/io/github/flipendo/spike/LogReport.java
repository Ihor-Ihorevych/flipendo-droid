package io.github.flipendo.spike;

import android.app.Activity;
import android.app.ActivityManager;
import android.app.ApplicationExitInfo;
import android.content.Context;
import android.content.Intent;
import android.content.pm.FeatureInfo;
import android.os.Build;
import android.os.Environment;
import android.util.DisplayMetrics;

import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * Builds flipendo-report.zip: the engine logs, the crash backtrace, this app's logcat, why earlier runs ended, and
 * what the phone is (model, Android, GPU/Vulkan features). A user sends that one file to the developer.
 */
final class LogReport {
    static final String REPORT_NAME = "flipendo-report.zip";

    private LogReport() {
    }

    static File reportFile(Context context) {
        File dir = context.getExternalCacheDir();
        if (dir == null) {
            dir = context.getCacheDir();
        }
        return new File(dir, REPORT_NAME);
    }

    /** What the last build() put in the zip, in one line: shown to the player so an empty report is noticed before it is sent. */
    static volatile String lastSummary = "";
    /** Whether the last build() found the engine's own log of the game asked for (without it the report says little about the game). */
    static volatile boolean lastHadEngineLog;

    /** Builds the report (off the UI thread) and opens the share sheet; the game is the one picked in the launcher. */
    static void share(final Activity activity) {
        share(activity, null);
    }

    /** The same for a game that is known ("hp1", "hp2", "hp3"; null: the one picked in the launcher). */
    static void share(final Activity activity, final String game) {
        new Thread(new Runnable() {
            public void run() {
                try {
                    final File report = build(activity, game);
                    activity.runOnUiThread(new Runnable() {
                        public void run() {
                            android.widget.Toast.makeText(activity, lastSummary, android.widget.Toast.LENGTH_LONG).show();
                            Intent send = new Intent(Intent.ACTION_SEND);
                            send.setType("application/zip");
                            send.putExtra(Intent.EXTRA_STREAM, ReportProvider.uriFor(report.getName()));
                            send.putExtra(Intent.EXTRA_SUBJECT, "Flipendo report");
                            send.putExtra(Intent.EXTRA_TEXT, "Flipendo log report (" + Build.MANUFACTURER + " " + Build.MODEL + ")");
                            send.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                            activity.startActivity(Intent.createChooser(send, "Send the Flipendo report"));
                        }
                    });
                } catch (final IOException e) {
                    activity.runOnUiThread(new Runnable() {
                        public void run() {
                            android.widget.Toast.makeText(activity, "Could not build the report: " + e, android.widget.Toast.LENGTH_LONG).show();
                        }
                    });
                }
            }
        }).start();
    }

    /** What goes in the zip, for report-contents.txt: a log that was looked for and is not there says so. */
    private static final class Contents {
        final StringBuilder text = new StringBuilder();
        int missing;

        void add(String name, long bytes) {
            text.append("ok       ").append(name).append("  ").append(bytes).append(" bytes\n");
        }

        void file(String name, File f) {
            if (f.isFile()) {
                text.append("ok       ").append(name).append("  ").append(f.length()).append(" bytes, written ").append(new java.util.Date(f.lastModified())).append('\n');
            } else {
                text.append("MISSING  ").append(name).append("  (").append(f).append(")\n");
                missing++;
            }
        }
    }

    static File build(Context context) throws IOException {
        return build(context, null);
    }

    /**
     * The report for a game ("hp1", "hp2", "hp3"; null: the launcher's pick): the phone, why earlier runs ended, the app's logcat
     * (HP3's console output goes there), the preferences, the game folders and the engine logs. report-contents.txt lists what was
     * found and what was not; lastSummary and lastHadEngineLog say it in a line.
     */
    static File build(Context context, String which) throws IOException {
        File out = reportFile(context);
        File game = new File(AppPaths.gameDir("hp1"));
        if (which == null) {
            which = context.getSharedPreferences("setup", Context.MODE_PRIVATE).getString(SetupActivity.PREF_GAME, "hp1");
        }
        boolean hp3 = "hp3".equals(which);
        Contents contents = new Contents();
        contents.text.append("game: ").append(which).append("\nbuilt: ").append(new java.util.Date()).append("\n\n");
        boolean engineLog;
        try (ZipOutputStream zip = new ZipOutputStream(new FileOutputStream(out))) {
            String info = deviceInfo(context);
            addText(zip, "device-info.txt", info);
            contents.add("device-info.txt", info.length());
            String exits = exitInfo(context, zip);
            addText(zip, "exit-info.txt", exits);
            contents.add("exit-info.txt", exits.length());
            String log = logcat();
            addText(zip, "logcat.txt", log);
            contents.add("logcat.txt", log.length());
            String prefs = preferences(context);
            addText(zip, "preferences.txt", prefs);
            contents.add("preferences.txt", prefs.length());
            String picked = context.getSharedPreferences("setup", Context.MODE_PRIVATE).getString(SetupActivity.PREF_GAME_DIR, null);
            String folder = gameFolder(game)
                    + (picked != null ? "\n\npicked folder: " + picked + "\n" + gameFolder(new File(picked)) : "\n\npicked folder: none\n");
            if (!hp3) folder += "\n\n" + otherFolders(context);
            addText(zip, "game-folder.txt", folder);
            contents.add("game-folder.txt", folder.length());
            // HP1 and HP2 (the C++ engine) write in the app's config folder (AppPaths.config); a crash file only exists after a crash, the previous log after a second run
            for (String name : new String[] { "flipendo.log", "flipendo.prev.log", "crash.txt", "crash.prev.txt" }) {
                File f = new File(AppPaths.config(), name);
                if (f.isFile()) {
                    addFile(zip, name, f);
                }
                if (!hp3 && name.equals("flipendo.log")) {
                    contents.file(name, f);
                } else if (f.isFile()) {
                    contents.file(name, f);
                }
            }
            if (hp3) {
                engineLog = addHp3(zip, context, contents);
            } else {
                engineLog = AppPaths.configFile("flipendo.log").isFile();
                addHp3(zip, context, null); // whatever HP3 left, for the developer
            }
            addPs2(zip, context, contents);
            addText(zip, "report-contents.txt", contents.text.toString());
        }
        // read it back: a zip that cannot be opened is worse than none
        int entries;
        try (java.util.zip.ZipFile check = new java.util.zip.ZipFile(out)) {
            entries = check.size();
        } catch (IOException e) {
            throw new IOException("the report zip is broken: " + e);
        }
        lastHadEngineLog = engineLog;
        lastSummary = "Report: " + entries + " files"
                + (engineLog ? "" : ". There is no " + (hp3 ? "HP3" : "game") + " log yet: play a while, then send it again")
                + (contents.missing > 0 && engineLog ? " (" + contents.missing + " not found: see report-contents.txt)" : "");
        // a copy where the user can find it without a share target
        try {
            File download = new File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), REPORT_NAME);
            try (InputStream in = new FileInputStream(out); OutputStream os = new FileOutputStream(download)) {
                copy(in, os);
            }
        } catch (IOException ignored) {
        }
        return out;
    }

    /**
     * Harry Potter 3 (the Rust engine) keeps its logs in its own folder, not in FlipendoHP: logs/game.log (what the scripts
     * logged and, once a second, what the player controls) and logs/audio.log, each rewritten when a run starts. Its other
     * output goes to logcat. The folder is the picked one, else the default HP3 folder. True when game.log was found.
     */
    private static boolean addHp3(ZipOutputStream zip, Context context, Contents contents) throws IOException {
        String picked = context.getSharedPreferences("setup", Context.MODE_PRIVATE).getString(SetupActivity.PREF_GAME_DIR_HP3, null);
        File dir = new File(picked != null && !picked.isEmpty() ? picked : AppPaths.gameDir("hp3"));
        if (!dir.isDirectory()) {
            if (contents != null) {
                contents.text.append("MISSING  HP3 folder  (").append(dir).append(")\n");
                contents.missing++;
            }
            return false;
        }
        addText(zip, "hp3-folder.txt", gameFolder(dir)
                + "\nlogs/: " + java.util.Arrays.toString(new File(dir, "logs").list()) + '\n');
        boolean found = false;
        for (String name : new String[] { "game.log", "audio.log", "marks.log" }) {
            File f = new File(dir, "logs/" + name);
            if (f.isFile()) {
                addFile(zip, "hp3-" + name, f);
                if (name.equals("game.log")) found = true;
            }
            if (contents != null && (f.isFile() || !name.equals("marks.log"))) contents.file("hp3-" + name, f);
        }
        return found;
    }

    /** The two preference files that steer the game (the launcher's choices, the in-game settings): plain values, nothing private. */
    private static String preferences(Context context) {
        StringBuilder s = new StringBuilder();
        for (String file : new String[] { "setup", "flipendo" }) {
            s.append("== ").append(file).append(" ==\n");
            java.util.Map<String, ?> all = context.getSharedPreferences(file, Context.MODE_MULTI_PROCESS).getAll();
            java.util.TreeMap<String, Object> sorted = new java.util.TreeMap<String, Object>(all);
            for (java.util.Map.Entry<String, Object> e : sorted.entrySet()) {
                String v = String.valueOf(e.getValue());
                s.append(e.getKey()).append(" = ").append(v.length() > 300 ? v.substring(0, 300) + "..." : v).append('\n');
            }
        }
        return s.toString();
    }

    private static void addText(ZipOutputStream zip, String name, String text) throws IOException {
        zip.putNextEntry(new ZipEntry(name));
        zip.write(text.getBytes("UTF-8"));
        zip.closeEntry();
    }

    static final long CRASH_LIMIT = 256 * 1024, LOG_LIMIT = 8 * 1024 * 1024;

    /** A file into the report, at most so big: a crash file keeps its start (the first crash), a log its end (the last run's last lines). */
    private static void addFile(ZipOutputStream zip, String name, File file) throws IOException {
        boolean crash = name.startsWith("crash");
        long limit = crash ? CRASH_LIMIT : LOG_LIMIT, size = file.length();
        zip.putNextEntry(new ZipEntry(name));
        try (java.io.RandomAccessFile in = new java.io.RandomAccessFile(file, "r")) {
            if (size > limit && !crash) {
                in.seek(size - limit);
            }
            byte[] buffer = new byte[1 << 16];
            long left = Math.min(size, limit);
            int n;
            while (left > 0 && (n = in.read(buffer, 0, (int) Math.min(buffer.length, left))) > 0) {
                zip.write(buffer, 0, n);
                left -= n;
            }
        }
        if (size > limit) {
            zip.write(("\n[cut: the file has " + size + " bytes, " + (crash ? "its first " : "its last ") + limit + " are here]\n").getBytes("UTF-8"));
        }
        zip.closeEntry();
    }

    private static void copy(InputStream in, OutputStream out) throws IOException {
        byte[] buffer = new byte[1 << 16];
        int n;
        while ((n = in.read(buffer)) > 0) {
            out.write(buffer, 0, n);
        }
    }

    /** The app's version (android/VERSION, set by build-apk.sh): "0.2.0", or "0.2.0-dev+<commit>" between releases. */
    static String version(Context context) {
        try {
            String name = context.getPackageManager().getPackageInfo(context.getPackageName(), 0).versionName;
            return name != null ? name : "unknown";
        } catch (android.content.pm.PackageManager.NameNotFoundException e) {
            return "unknown";
        }
    }

    private static String deviceInfo(Context context) {
        StringBuilder s = new StringBuilder();
        s.append("version: ").append(version(context)).append('\n');
        String renderer = SetupActivity.readSmallFile(AppPaths.configFile(FlipendoActivity.RENDERER_FILE));
        s.append("renderer: ").append(renderer != null && !renderer.isEmpty() ? renderer : "opengl (default)").append(" (the GPU and driver are in flipendo.log)\n");
        String hp3 = SetupActivity.readSmallFile(AppPaths.configFile(FlipendoActivity.RENDERER_FILE_HP3));
        s.append("HP3 renderer: ").append(hp3 != null && !hp3.isEmpty() ? hp3 : "auto (Vulkan, else OpenGL ES)").append(" (the GPU line of the hp3 log)\n");
        s.append("manufacturer: ").append(Build.MANUFACTURER).append('\n');
        s.append("brand: ").append(Build.BRAND).append('\n');
        s.append("model: ").append(Build.MODEL).append('\n');
        s.append("device: ").append(Build.DEVICE).append('\n');
        s.append("hardware: ").append(Build.HARDWARE).append('\n');
        s.append("controls layout: ").append(context.getSharedPreferences("flipendo", Context.MODE_MULTI_PROCESS)
                .getString("layoutInfo", "unknown")).append('\n');
        s.append("board: ").append(Build.BOARD).append('\n');
        if (Build.VERSION.SDK_INT >= 31) {
            s.append("soc: ").append(Build.SOC_MANUFACTURER).append(' ').append(Build.SOC_MODEL).append('\n');
        }
        s.append("android: ").append(Build.VERSION.RELEASE).append(" (sdk ").append(Build.VERSION.SDK_INT).append(")\n");
        s.append("security patch: ").append(Build.VERSION.SECURITY_PATCH).append('\n');
        s.append("fingerprint: ").append(Build.FINGERPRINT).append('\n');
        s.append("abis: ").append(java.util.Arrays.toString(Build.SUPPORTED_ABIS)).append('\n');

        ActivityManager am = (ActivityManager) context.getSystemService(Context.ACTIVITY_SERVICE);
        ActivityManager.MemoryInfo mem = new ActivityManager.MemoryInfo();
        am.getMemoryInfo(mem);
        s.append("ram: ").append(mem.totalMem >> 20).append(" MB total, ").append(mem.availMem >> 20).append(" MB free, low=").append(mem.lowMemory).append('\n');

        DisplayMetrics dm = context.getResources().getDisplayMetrics();
        s.append("screen: ").append(dm.widthPixels).append('x').append(dm.heightPixels).append(" @ ").append(dm.densityDpi).append(" dpi\n");
        // the game view and its render surface: the touch and pad cursor positions are only right when they have one shape
        s.append("game view: ").append(FlipendoActivity.viewSizeText.isEmpty() ? "-" : FlipendoActivity.viewSizeText)
                .append(", surface ").append(FlipendoActivity.surfaceWidth).append('x').append(FlipendoActivity.surfaceHeight).append('\n');
        FeatureInfo[] features = context.getPackageManager().getSystemAvailableFeatures();
        if (features != null) {
            for (FeatureInfo f : features) {
                if (f.name != null && (f.name.contains("vulkan") || f.name.contains("opengles"))) {
                    s.append("feature: ").append(f.name).append(" version=0x").append(Integer.toHexString(f.version)).append('\n');
                }
            }
            for (FeatureInfo f : features) {
                if (f.name == null && f.reqGlEsVersion != 0) {
                    s.append("opengl es: 0x").append(Integer.toHexString(f.reqGlEsVersion)).append('\n');
                }
            }
        }
        s.append("all files access: ").append(SetupActivity.hasStorageAccess(context)).append('\n');
        try {
            s.append("build: ").append(readAsset(context, "build-info.txt")).append('\n');
            s.append("self pack: ").append(readAsset(context, "gamedata/.stamp") != null).append('\n');
        } catch (RuntimeException ignored) {
        }
        s.append("(the GPU name and Vulkan version are in flipendo.log: lines starting 'Vulkan')\n");
        return s.toString();
    }

    private static String readAsset(Context context, String name) {
        try (InputStream in = context.getAssets().open(name)) {
            ByteArrayOutputStream b = new ByteArrayOutputStream();
            copy(in, b);
            return b.toString("UTF-8").trim();
        } catch (IOException e) {
            return null;
        }
    }

    private static String gameFolder(File game) {
        StringBuilder s = new StringBuilder();
        s.append(game).append(" exists=").append(game.isDirectory()).append('\n');
        String[] names = game.list();
        if (names != null) {
            java.util.Arrays.sort(names);
            for (String n : names) {
                File f = new File(game, n);
                s.append(f.isDirectory() ? "[dir]  " : "[file] ").append(n);
                if (f.isFile()) {
                    s.append("  ").append(f.length());
                } else {
                    String[] inner = f.list();
                    s.append("  (").append(inner == null ? 0 : inner.length).append(" entries)");
                }
                s.append('\n');
            }
        }
        for (String check : new String[] { "System/HP.exe", "system/HP.exe", "System/Game.exe", "system/Game.exe", "System/Engine.u", "system/Engine.u", "Maps/Startup.unr", "maps/Startup.unr" }) {
            File f = new File(game, check);
            s.append(check).append(": ").append(f.isFile() ? f.length() + " bytes" : "missing").append('\n');
        }
        return s.toString();
    }

    /** HP2's folders with what is in System (how the game is recognised), and what lies in the PS1 and PS2 disc folders. */
    private static String otherFolders(Context context) {
        android.content.SharedPreferences p = context.getSharedPreferences("setup", Context.MODE_PRIVATE);
        StringBuilder s = new StringBuilder();
        java.util.Set<String> dirs = new java.util.LinkedHashSet<>();
        dirs.add(AppPaths.gameDir("hp2"));
        String picked = p.getString(SetupActivity.PREF_GAME_DIR_HP2, null);
        if (picked != null) dirs.add(picked);
        for (String dir : dirs) {
            File found = GameFiles.find(true, new File(dir), 2);
            s.append("HP2 folder: ").append(gameFolder(new File(dir))).append("recognised as HP2: ").append(found).append('\n');
            File system = IniRepair.child(found != null ? found : new File(dir), "System");
            s.append("in System: ").append(system == null ? "no such folder" : java.util.Arrays.toString(system.list())).append("\n\n");
        }
        for (String game : new String[] { "hp1", "hp2" }) {
            File disc = Ps1Setup.resolveDisc(p.getString(Ps1Setup.PREF_DISC + game, null), p.getString(Ps1Setup.PREF_FOLDER + game, null), Ps1Setup.defaultDir(game));
            s.append("PS1 ").append(game).append(" disc: ").append(disc);
            File[] beside = disc == null ? Ps1Setup.defaultDir(game).listFiles() : disc.getParentFile().listFiles();
            for (int i = 0; beside != null && i < Math.min(beside.length, 60); i++) {
                s.append("\n    ").append(beside[i].getName()).append("  ").append(beside[i].length());
            }
            s.append("\n");
        }
        File ps2 = Ps2Setup.resolveDisc(p.getString(Ps2Setup.PREF_DISC + "hp2", null), p.getString(Ps2Setup.PREF_FOLDER + "hp2", null), Ps2Setup.defaultDir("hp2"));
        s.append("PS2 hp2 disc: ").append(ps2).append(ps2 != null && ps2.isFile() ? "  " + ps2.length() : "").append('\n');
        return s.toString();
    }

    /** The PS2 runner's newest logs (its graphics start-up is said there and nowhere else). */
    private static void addPs2(ZipOutputStream zip, Context context, Contents contents) throws IOException {
        List<File> logs = new java.util.ArrayList<>();
        for (File dir : new File[] { new File(Ps2Setup.defaultDir("hp2"), "saves/logs"), new File(context.getFilesDir(), "ps2/" + Ps2Setup.GAMES[0][1] + "/game/logs") }) {
            File[] files = dir.listFiles();
            for (int i = 0; files != null && i < files.length; i++) if (files[i].isFile()) logs.add(files[i]);
        }
        java.util.Collections.sort(logs, new java.util.Comparator<File>() {
            public int compare(File a, File b) { return Long.compare(b.lastModified(), a.lastModified()); }
        });
        for (int i = 0; i < Math.min(3, logs.size()); i++) {
            addFile(zip, "ps2-" + (i + 1) + "-" + logs.get(i).getName(), logs.get(i));
            contents.file("ps2-" + (i + 1) + "-" + logs.get(i).getName(), logs.get(i));
        }
    }

    static String exitReason(int reason) {
        switch (reason) {
            case ApplicationExitInfo.REASON_ANR: return "ANR";
            case ApplicationExitInfo.REASON_CRASH: return "CRASH (java)";
            case ApplicationExitInfo.REASON_CRASH_NATIVE: return "CRASH_NATIVE";
            case ApplicationExitInfo.REASON_EXIT_SELF: return "EXIT_SELF";
            case ApplicationExitInfo.REASON_INITIALIZATION_FAILURE: return "INITIALIZATION_FAILURE";
            case ApplicationExitInfo.REASON_LOW_MEMORY: return "LOW_MEMORY";
            case ApplicationExitInfo.REASON_SIGNALED: return "SIGNALED";
            case ApplicationExitInfo.REASON_USER_REQUESTED: return "USER_REQUESTED";
            case ApplicationExitInfo.REASON_USER_STOPPED: return "USER_STOPPED";
            case ApplicationExitInfo.REASON_PERMISSION_CHANGE: return "PERMISSION_CHANGE";
            case ApplicationExitInfo.REASON_EXCESSIVE_RESOURCE_USAGE: return "EXCESSIVE_RESOURCE_USAGE";
            case ApplicationExitInfo.REASON_DEPENDENCY_DIED: return "DEPENDENCY_DIED";
            case ApplicationExitInfo.REASON_OTHER: return "OTHER";
            default: return "reason " + reason;
        }
    }

    /** Why the last few runs of the app ended (Android 11+); a native crash comes with Android's own tombstone. */
    private static String exitInfo(Context context, ZipOutputStream zip) {
        if (Build.VERSION.SDK_INT < 30) {
            return "needs Android 11\n";
        }
        StringBuilder s = new StringBuilder();
        ActivityManager am = (ActivityManager) context.getSystemService(Context.ACTIVITY_SERVICE);
        List<ApplicationExitInfo> list = am.getHistoricalProcessExitReasons(context.getPackageName(), 0, 8);
        boolean tombstone = false;
        for (ApplicationExitInfo info : list) {
            s.append(new java.util.Date(info.getTimestamp())).append("  ").append(exitReason(info.getReason()))
                    .append("  status=").append(info.getStatus())
                    .append("  pss=").append(info.getPss() >> 10).append("MB rss=").append(info.getRss() >> 10).append("MB")
                    .append("  ").append(info.getDescription()).append('\n');
            if (!tombstone && info.getReason() == ApplicationExitInfo.REASON_CRASH_NATIVE) {
                try (InputStream in = info.getTraceInputStream()) {
                    if (in != null) {
                        tombstone = true;
                        zip.putNextEntry(new ZipEntry("tombstone-" + info.getTimestamp() + ".pb"));
                        copy(in, zip);
                        zip.closeEntry();
                    }
                } catch (IOException ignored) {
                }
            }
        }
        if (list.isEmpty()) {
            s.append("no earlier runs recorded\n");
        }
        return s.toString();
    }

    private static String logcat() {
        StringBuilder s = new StringBuilder();
        try {
            Process p = new ProcessBuilder("logcat", "-b", "all", "-d", "-v", "threadtime", "-t", "20000").redirectErrorStream(true).start();
            try (BufferedReader r = new BufferedReader(new InputStreamReader(p.getInputStream(), "UTF-8"))) {
                String line;
                while ((line = r.readLine()) != null) {
                    s.append(line).append('\n');
                }
            }
        } catch (IOException e) {
            s.append("logcat failed: ").append(e).append('\n');
        }
        return s.toString();
    }

    /** The FATAL line the engine wrote last, for the "game stopped" screen. */
    static String lastFatal() {
        File log = AppPaths.configFile("flipendo.log");
        if (!log.isFile()) {
            return null;
        }
        String found = null;
        try (BufferedReader r = new BufferedReader(new InputStreamReader(new FileInputStream(log), "UTF-8"))) {
            String line;
            while ((line = r.readLine()) != null) {
                if (line.startsWith("FATAL")) {
                    found = line;
                }
            }
        } catch (IOException ignored) {
        }
        return found;
    }
}
