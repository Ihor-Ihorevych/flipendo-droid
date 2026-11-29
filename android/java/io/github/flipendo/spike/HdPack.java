package io.github.flipendo.spike;

import java.util.ArrayList;
import java.util.List;

/**
 * Pure rules of the optional HD texture download for Harry Potter 1 (no Android, so desktop tests can run them): which
 * packs a language wants, which of them the marker file says are installed, and the free-space check.
 *
 * The marker is text, one line per installed pack: "<name> <sha256>\n".
 */
final class HdPack {
    /** The release tag the packs are published under. */
    static final String TAG = "hd-textures-hp1";
    /** The pack every language needs. */
    static final String MAIN = "hp1-hd-textures.zip";

    private static final String MENU_ART_PREFIX = "hp1-hd-menuart-";

    private HdPack() {}

    /** One file of the release: its name, download URL, SHA-256 (hex) and size in bytes. */
    static final class Asset {
        String name = "", url = "", sha256 = "";
        long size;
    }

    /** The menu art pack for a language: Russian for "ru", "ru-RU" and the like, English for everything else. */
    static String menuArtName(String language) {
        return language != null && language.startsWith("ru") ? "hp1-hd-menuart-ru.zip" : "hp1-hd-menuart-en.zip";
    }

    /** The packs a language needs: the main one and its menu art. */
    static List<String> wantedNames(String language) {
        List<String> names = new ArrayList<>();
        names.add(MAIN);
        names.add(menuArtName(language));
        return names;
    }

    /** The names with no line in the marker (null marker: nothing is installed). */
    static List<String> notInstalled(List<String> names, String marker) {
        List<String> missing = new ArrayList<>();
        for (String name : names) {
            boolean found = false;
            if (marker != null) {
                for (String line : marker.split("\n")) {
                    if (line.startsWith(name + " ")) {
                        found = true;
                        break;
                    }
                }
            }
            if (!found) missing.add(name);
        }
        return missing;
    }

    /**
     * The marker with name's line replaced or added. Installing a menu art pack also drops the other language's menu
     * art line: both would hold the same files, and the last one unpacked is the one in use.
     */
    static String withInstalled(String marker, String name, String sha256) {
        boolean menuArt = name.startsWith(MENU_ART_PREFIX);
        StringBuilder out = new StringBuilder();
        if (marker != null) {
            for (String line : marker.split("\n")) {
                if (line.isEmpty()) continue;
                if (line.startsWith(name + " ")) continue;
                if (menuArt && line.startsWith(MENU_ART_PREFIX)) continue;
                out.append(line).append('\n');
            }
        }
        out.append(name).append(' ').append(sha256).append('\n');
        return out.toString();
    }

    /** True when the free space holds the zip and about twice its size unpacked. */
    static boolean enoughSpace(long freeBytes, long downloadBytes) {
        return freeBytes >= 3 * downloadBytes;
    }

    /**
     * Where a retried download goes on from: a server that answers 206 sends exactly the bytes asked for, so the ones already
     * written stay; one that answers 200 ignored the Range header and sends the whole file again, so it starts from zero.
     */
    static long resumeFrom(int responseCode, long have) {
        return responseCode == 206 ? have : 0;
    }

    /** The whole file's size from a download answer: what the server names is only the rest of it when the download resumed. */
    static long totalFrom(long contentLength, long resumedAt, long fallback) {
        return contentLength > 0 ? resumedAt + contentLength : fallback;
    }

    /** The asset with that name, or null. */
    static Asset find(List<Asset> assets, String name) {
        for (Asset a : assets) {
            if (a.name.equals(name)) return a;
        }
        return null;
    }
}
