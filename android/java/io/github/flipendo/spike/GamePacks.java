package io.github.flipendo.spike;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * Text and sound packs of a game (HP1, HP2 or HP3), picked separately: a pack is the files of a translation or a dubbing that
 * differ from the game's own, kept in the app's private files, and put over the game folder when chosen, with what they replace
 * kept for "Original". Plain java.io, so the desktop tests (android/tests) run it.
 *
 * <pre>
 * &lt;files&gt;/packs/&lt;game&gt;/&lt;text|sound&gt;/&lt;id&gt;/pack.txt     label=..., lang=... (the files' language extension; may be empty)
 *                                              files/Sounds/..., files/System/...   (paths relative to the game folder)
 * &lt;game folder&gt;/.pack-&lt;kind&gt;          the id that is in the game folder now
 * &lt;game folder&gt;/.pack-&lt;kind&gt;.files    the paths it put there (one per line)
 * &lt;game folder&gt;/.pack-&lt;kind&gt;-backup/  the game's own files it replaced
 * </pre>
 */
final class GamePacks {
    static final String TEXT = "text", SOUND = "sound";

    private GamePacks() {
    }

    /** A pack kept in the app's files. */
    static final class Pack {
        final String id, label, lang;

        Pack(String id, String label, String lang) {
            this.id = id;
            this.label = label;
            this.lang = lang;
        }
    }

    /** The outcome of an import: the pack, or what is wrong (for the player). */
    static final class Imported {
        final Pack pack;
        final String error;

        Imported(Pack pack, String error) {
            this.pack = pack;
            this.error = error;
        }
    }

    /** Called while a pack is put in or taken out. */
    interface Progress {
        void step(String relative, int done, int total);
    }

    // ---- the store ----

    static File kindDir(File filesDir, String game, String kind) {
        return new File(new File(new File(filesDir, "packs"), game), kind);
    }

    static List<Pack> list(File filesDir, String game, String kind) {
        List<Pack> out = new ArrayList<Pack>();
        File[] dirs = kindDir(filesDir, game, kind).listFiles();
        if (dirs == null) {
            return out;
        }
        java.util.Arrays.sort(dirs);
        for (File d : dirs) {
            Pack p = d.isDirectory() && !d.getName().endsWith(".part") ? read(d) : null;
            if (p != null) {
                out.add(p);
            }
        }
        return out;
    }

    static Pack find(File filesDir, String game, String kind, String id) {
        if (id == null || id.isEmpty() || id.indexOf('/') >= 0 || id.indexOf('\\') >= 0 || id.startsWith(".")) {
            return null;
        }
        File d = new File(kindDir(filesDir, game, kind), id);
        return d.isDirectory() ? read(d) : null;
    }

    private static Pack read(File dir) {
        File meta = new File(dir, "pack.txt");
        if (!meta.isFile() || !new File(dir, "files").isDirectory()) {
            return null;
        }
        String label = dir.getName(), lang = "";
        for (String line : readText(meta).split("\r?\n")) {
            if (line.startsWith("label=") && line.length() > 6) {
                label = line.substring(6).trim();
            } else if (line.startsWith("lang=")) {
                lang = line.substring(5).trim();
            }
        }
        return new Pack(dir.getName(), label, lang);
    }

    static boolean delete(File filesDir, String game, String kind, String id) {
        Pack p = find(filesDir, game, kind, id);
        if (p == null) {
            return false;
        }
        deleteTree(new File(kindDir(filesDir, game, kind), p.id));
        return true;
    }

    // ---- importing ----

    /** Imports a pack from a folder the player picked. */
    static Imported importFolder(File filesDir, String game, String kind, File source, File gameDir, String label) {
        if (gameDir == null || !gameDir.isDirectory()) {
            return fail("The game folder was not found");
        }
        boolean sound = SOUND.equals(kind);
        source = packRoot(source, sound ? "Sounds" : "System");
        File base = sound ? findIgnoringCase(gameDir, "Sounds") : findIgnoringCase(gameDir, "System");
        if (!base.isDirectory() && sound) {
            return fail("The game folder has no Sounds folder");
        }
        String prefix = sound ? "Sounds/" : "System/";
        List<String> files = new ArrayList<String>();
        listFiles(source, "", files);
        File temp = new File(kindDir(filesDir, game, kind), ".import.part");
        deleteTree(temp);
        File payload = new File(temp, "files");
        Map<String, Integer> exts = new HashMap<String, Integer>();
        int known = 0, kept = 0;
        byte[] buffer = new byte[1 << 16];
        try {
            for (String relative : files) {
                String name = relative.substring(relative.lastIndexOf('/') + 1);
                String ext = extension(name);
                File original = resolve(base, relative);
                if (sound) {
                    boolean localized = ext.length() == 7 && ext.charAt(3) == '_' && ext.endsWith("_uax");
                    if (!ext.equals("uax") && !ext.equals("wav") && !localized) {
                        continue;
                    }
                    if (!original.isFile() && !localized) {
                        continue; // a sound the game doesn't have would never be loaded
                    }
                    known++;
                    if (original.isFile() && same(new File(source, relative), original, buffer)) {
                        continue;
                    }
                    if (localized) {
                        count(exts, ext.substring(0, 3));
                    }
                } else {
                    if (relative.indexOf('/') >= 0 || !isTextName(name) || !hasTextSibling(base, name)) {
                        continue; // texts sit directly in System; Default.ini, DLLs, SAPFont.* and the rest are not texts
                    }
                    known++;
                    if (original.isFile() && same(new File(source, relative), original, buffer)) {
                        continue;
                    }
                    count(exts, ext);
                }
                copyFile(new File(source, relative), new File(payload, prefix + relative), buffer);
                kept++;
            }
            if (known == 0) {
                return fail(sound ? "No sound files of the game in this folder: choose the Sounds folder (AllDialog.uax and the others)"
                        : "No text files of the game in this folder: choose the folder with HpMenu, HpDialog... in the game's language");
            }
            if (kept == 0) {
                return fail("These files are the same as the game's: nothing to change");
            }
            String lang = mostCommon(exts);
            String id = freeId(kindDir(filesDir, game, kind), slug(label));
            writeText(new File(temp, "pack.txt"), "label=" + label + "\nlang=" + lang + "\n");
            File target = new File(kindDir(filesDir, game, kind), id);
            if (!temp.renameTo(target)) {
                return fail("Could not keep the pack in the app's files");
            }
            return new Imported(new Pack(id, label, lang), null);
        } catch (IOException e) {
            return fail("Could not read the folder: " + e.getMessage());
        } finally {
            deleteTree(temp);
        }
    }

    /** The folder with the pack's files: the named one (Sounds, System) in the picked folder or one level down (a zip's wrapper), else the folder. */
    private static File packRoot(File source, String name) {
        File direct = findIgnoringCase(source, name);
        if (direct.isDirectory()) {
            return direct;
        }
        File[] children = source.listFiles();
        if (children != null) {
            java.util.Arrays.sort(children);
            for (File c : children) {
                File inner = c.isDirectory() ? findIgnoringCase(c, name) : null;
                if (inner != null && inner.isDirectory()) {
                    return inner;
                }
            }
        }
        return source;
    }

    /** Imports a pack from a zip archive: it is unpacked (the files only, no path leaves the folder) and then read like a folder. */
    static Imported importZip(File filesDir, String game, String kind, InputStream zip, File gameDir, String label) {
        File temp = new File(kindDir(filesDir, game, kind), ".unzip.part");
        deleteTree(temp);
        temp.mkdirs();
        try {
            ZipInputStream in = new ZipInputStream(zip);
            byte[] buffer = new byte[1 << 16];
            ZipEntry entry;
            String root = temp.getCanonicalPath() + File.separator;
            while ((entry = in.getNextEntry()) != null) {
                if (entry.isDirectory()) {
                    continue;
                }
                File out = new File(temp, entry.getName().replace('\\', '/'));
                if (!out.getCanonicalPath().startsWith(root)) {
                    continue; // ../ in a name
                }
                out.getParentFile().mkdirs();
                OutputStream os = new FileOutputStream(out);
                try {
                    int n;
                    while ((n = in.read(buffer)) > 0) {
                        os.write(buffer, 0, n);
                    }
                } finally {
                    os.close();
                }
            }
            return importFolder(filesDir, game, kind, temp, gameDir, label);
        } catch (IOException e) {
            return fail("Could not read the zip: " + e.getMessage());
        } finally {
            deleteTree(temp);
        }
    }

    private static Imported fail(String error) {
        return new Imported(null, error);
    }

    /** A text file's name: letters, then an extension of three letters (rus, usa, int...); not an ini, DLL or font. */
    private static boolean isTextName(String name) {
        String ext = extension(name);
        String stem = name.substring(0, Math.max(name.length() - ext.length() - 1, 0));
        return ext.length() == 3 && ext.matches("[a-z]{3}") && !stem.isEmpty() && !ext.equals("ini") && !ext.equals("dll")
                && !ext.equals("exe") && !ext.equals("ttf") && !ext.equals("otf") && !stem.equalsIgnoreCase("SAPFont");
    }

    /** Whether the game's System folder has a text of that name in some language (HpMenu.int for HpMenu.rus). */
    private static boolean hasTextSibling(File system, String name) {
        String stem = name.substring(0, name.lastIndexOf('.'));
        File[] children = system.listFiles();
        if (children != null) {
            for (File c : children) {
                String n = c.getName();
                int dot = n.lastIndexOf('.');
                if (c.isFile() && dot > 0 && n.substring(0, dot).equalsIgnoreCase(stem) && isTextName(n)) {
                    return true;
                }
            }
        }
        return false;
    }

    // ---- what is in a game folder ----

    /** The id of the pack in the game folder, or null. */
    static String installedId(File gameDir, String kind) {
        String id = readSmall(new File(gameDir, ".pack-" + kind));
        return id == null || id.isEmpty() ? null : id;
    }

    /** Whether every file of the pack is in the game folder as the pack has it. */
    static boolean isCurrent(File gameDir, File filesDir, String game, String kind, Pack pack) {
        return pack.id.equals(installedId(gameDir, kind)) && missing(gameDir, payloadDir(filesDir, game, kind, pack)).isEmpty();
    }

    private static File payloadDir(File filesDir, String game, String kind, Pack pack) {
        return new File(new File(kindDir(filesDir, game, kind), pack.id), "files");
    }

    private static List<String> missing(File gameDir, File payload) {
        List<String> files = new ArrayList<String>();
        listFiles(payload, "", files);
        List<String> out = new ArrayList<String>();
        for (String relative : files) {
            if (resolve(gameDir, relative).length() != new File(payload, relative).length()) {
                out.add(relative);
            }
        }
        return out;
    }

    /**
     * Puts a pack into the game folder (null: the game's own files back). What is there from another pack is taken out first,
     * the files this one replaces are kept in .pack-&lt;kind&gt;-backup. Nothing happens when the pack is in already.
     */
    static void apply(File gameDir, File filesDir, String game, String kind, Pack pack, Progress progress) throws IOException {
        File marker = new File(gameDir, ".pack-" + kind);
        File list = new File(gameDir, ".pack-" + kind + ".files");
        File backup = new File(gameDir, ".pack-" + kind + "-backup");
        String installed = installedId(gameDir, kind);
        if (pack != null && isCurrent(gameDir, filesDir, game, kind, pack)) {
            return;
        }
        byte[] buffer = new byte[1 << 20];
        if (installed != null) {
            // take the installed pack out: the files it added go, the originals come back
            for (String relative : lines(list)) {
                File target = resolve(gameDir, relative);
                File saved = new File(backup, relative);
                if (saved.isFile()) {
                    copyFile(saved, target, buffer);
                } else {
                    target.delete();
                }
            }
            deleteTree(backup);
            list.delete();
            marker.delete();
        }
        if (pack == null) {
            return;
        }
        File payload = payloadDir(filesDir, game, kind, pack);
        List<String> files = new ArrayList<String>();
        listFiles(payload, "", files);
        Collections.sort(files);
        StringBuilder done = new StringBuilder();
        int n = 0;
        for (String relative : files) {
            if (progress != null) {
                progress.step(relative, n, files.size());
            }
            File target = resolve(gameDir, relative);
            File saved = new File(backup, relative);
            if (target.isFile() && !saved.exists()) {
                copyFile(target, saved, buffer);
            }
            File part = new File(target.getPath() + ".part");
            copyFile(new File(payload, relative), part, buffer);
            target.delete();
            if (!part.renameTo(target)) {
                throw new IOException("could not write " + target);
            }
            done.append(relative).append('\n');
            n++;
        }
        // the list and marker last: a failed install is then tried again, and its files are taken out by the next one
        writeText(list, done.toString());
        writeText(marker, pack.id);
    }

    // ---- small helpers ----

    static File findIgnoringCase(File dir, String name) {
        File[] children = dir.listFiles();
        if (children != null) {
            for (File child : children) {
                if (child.getName().equalsIgnoreCase(name)) {
                    return child;
                }
            }
        }
        return new File(dir, name);
    }

    /** The file for a path relative to a folder, each part's case as the folder has it (missing parts keep the given case). */
    static File resolve(File base, String relative) {
        File f = base;
        for (String part : relative.split("/")) {
            if (!part.isEmpty()) {
                f = findIgnoringCase(f, part);
            }
        }
        return f;
    }

    private static String extension(String name) {
        int dot = name.lastIndexOf('.');
        return dot < 0 ? "" : name.substring(dot + 1).toLowerCase(Locale.ROOT);
    }

    private static void count(Map<String, Integer> map, String key) {
        Integer n = map.get(key);
        map.put(key, n == null ? 1 : n + 1);
    }

    private static String mostCommon(Map<String, Integer> map) {
        String best = "";
        int most = 0;
        for (Map.Entry<String, Integer> e : map.entrySet()) {
            if (e.getValue() > most || (e.getValue() == most && e.getKey().compareTo(best) < 0)) {
                best = e.getKey();
                most = e.getValue();
            }
        }
        return best;
    }

    static String slug(String label) {
        String s = label.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]+", "-").replaceAll("^-+|-+$", "");
        return s.isEmpty() ? "pack" : s.length() > 40 ? s.substring(0, 40) : s;
    }

    private static String freeId(File dir, String slug) {
        String id = slug;
        for (int i = 2; new File(dir, id).exists(); i++) {
            id = slug + "-" + i;
        }
        return id;
    }

    private static void listFiles(File dir, String prefix, List<String> out) {
        File[] children = dir.listFiles();
        if (children == null) {
            return;
        }
        for (File child : children) {
            if (child.isDirectory()) {
                listFiles(child, prefix + child.getName() + "/", out);
            } else {
                out.add(prefix + child.getName());
            }
        }
    }

    private static boolean same(File a, File b, byte[] buffer) throws IOException {
        if (a.length() != b.length()) {
            return false;
        }
        byte[] other = new byte[buffer.length];
        InputStream ia = new FileInputStream(a), ib = new FileInputStream(b);
        try {
            while (true) {
                int na = readFully(ia, buffer);
                int nb = readFully(ib, other, na);
                if (na <= 0) {
                    return nb <= 0;
                }
                if (na != nb) {
                    return false;
                }
                for (int i = 0; i < na; i++) {
                    if (buffer[i] != other[i]) {
                        return false;
                    }
                }
            }
        } finally {
            ia.close();
            ib.close();
        }
    }

    private static int readFully(InputStream in, byte[] buffer) throws IOException {
        return readFully(in, buffer, buffer.length);
    }

    private static int readFully(InputStream in, byte[] buffer, int want) throws IOException {
        int got = 0;
        while (got < want) {
            int n = in.read(buffer, got, want - got);
            if (n <= 0) {
                break;
            }
            got += n;
        }
        return got;
    }

    static void copyFile(File from, File to, byte[] buffer) throws IOException {
        to.getParentFile().mkdirs();
        InputStream in = new FileInputStream(from);
        try {
            OutputStream os = new FileOutputStream(to);
            try {
                int n;
                while ((n = in.read(buffer)) > 0) {
                    os.write(buffer, 0, n);
                }
            } finally {
                os.close();
            }
        } finally {
            in.close();
        }
    }

    static void deleteTree(File f) {
        File[] children = f.listFiles();
        if (children != null) {
            for (File child : children) {
                deleteTree(child);
            }
        }
        f.delete();
    }

    static String readSmall(File file) {
        return file.isFile() ? readText(file).trim() : null;
    }

    static String readText(File file) {
        try {
            InputStream in = new FileInputStream(file);
            try {
                java.io.ByteArrayOutputStream bytes = new java.io.ByteArrayOutputStream();
                byte[] buffer = new byte[4096];
                int n;
                while ((n = in.read(buffer)) > 0) {
                    bytes.write(buffer, 0, n);
                }
                return bytes.toString("UTF-8");
            } finally {
                in.close();
            }
        } catch (IOException e) {
            return "";
        }
    }

    static void writeText(File file, String text) throws IOException {
        file.getParentFile().mkdirs();
        OutputStream os = new FileOutputStream(file);
        try {
            os.write(text.getBytes("UTF-8"));
        } finally {
            os.close();
        }
    }

    private static List<String> lines(File file) {
        List<String> out = new ArrayList<String>();
        if (file.isFile()) {
            for (String line : readText(file).split("\r?\n")) {
                if (!line.isEmpty()) {
                    out.add(line);
                }
            }
        }
        return out;
    }
}
