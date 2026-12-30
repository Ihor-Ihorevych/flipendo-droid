package io.github.flipendo.spike;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.io.RandomAccessFile;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Looks into a PS1 disc image before the emulator gets it (plain Java: android/tests/Ps1DiscCheckTest). SwanStation starts its BIOS
 * without a disc when it cannot open an image, and OpenBIOS then shows a turning cube forever, so what cannot work is refused here with
 * a reason, and what can be put right (96 subchannel bytes per sector, a sheet with an old file name) is. See docs/ps1.md.
 */
public final class Ps1DiscCheck {
    private Ps1DiscCheck() {}

    /** Why a disc cannot be played: the message is one of the texts below, which Tr translates. */
    public static final class Problem extends IOException {
        Problem(String text) {
            super(text);
        }
    }

    static final String DAMAGED = "this is not a PlayStation disc image, or the copy is damaged";
    static final String NO_BIN = "the .bin that belongs to this .cue is missing: copy it into the same folder";
    static final String PS2_DISC = "this is a PlayStation 2 disc: play it on the PS2 tab";
    static final String COOKED = "this kind of .iso leaves out the game's music and videos: use a BIN/CUE or CHD copy of the disc";

    private static final int RAW = Ps1DiscConverter.DATA_BYTES, RAW_SUB = RAW + 96, COOKED_SIZE = 2048;

    enum Kind { PS1, PS2, UNKNOWN }

    /** The image to give to the emulator for this disc: the disc itself, or what it was turned into in outDir. */
    public static File prepare(File disc, File outDir) throws IOException {
        String name = disc.getName().toLowerCase(Locale.ROOT);
        if (name.endsWith(".chd")) return disc; // compressed: the emulator looks into it
        if (name.endsWith(".cue")) return prepareCue(disc, outDir);
        int size = sectorSize(disc);
        if (size == 0) {
            if (name.endsWith(".mdf") && Ps1DiscConverter.mdsOf(disc) != null) return Ps1DiscConverter.convertMdf(disc, outDir);
            throw new Problem(DAMAGED);
        }
        Kind kind = identify(disc, size);
        if (kind == Kind.PS2) throw new Problem(PS2_DISC);
        if (kind == Kind.UNKNOWN) throw new Problem(DAMAGED);
        if (size == COOKED_SIZE) throw new Problem(COOKED);
        return size == RAW_SUB || name.endsWith(".mdf") ? Ps1DiscConverter.convert(disc, size, outDir) : disc;
    }

    private static final Pattern CUE_FILE = Pattern.compile("(?im)^(\\s*FILE\\s+)(?:\"([^\"]+)\"|(\\S+))");

    private static File prepareCue(File cue, File outDir) throws IOException {
        String text = new String(Files.readAllBytes(cue.toPath()), StandardCharsets.UTF_8);
        List<String> names = new ArrayList<>();
        Matcher m = CUE_FILE.matcher(text);
        while (m.find()) names.add(m.group(2) != null ? m.group(2) : m.group(3));
        if (names.isEmpty()) throw new Problem(DAMAGED);

        File image = named(cue, names.get(0));
        boolean rewrite = false;
        if (image == null) {
            // the emulator itself falls back to the .bin with the sheet's name; any other single image beside it is named in a new sheet
            File sameName = new File(cue.getParentFile(), Ps1DiscConverter.baseName(cue) + ".bin");
            image = sameName.isFile() ? sameName : names.size() == 1 ? Ps2Setup.cueImage(cue) : null;
            rewrite = image != null && !sameName.isFile();
        }
        if (image == null) throw new Problem(NO_BIN);
        for (int i = 1; i < names.size(); i++) {
            if (named(cue, names.get(i)) == null) throw new Problem(NO_BIN);
        }

        // a sheet may start the disc somewhere inside its file, so only what is sure is refused here
        int size = sectorSize(image);
        if (size != 0 && identify(image, size) == Kind.PS2) throw new Problem(PS2_DISC);
        if (size == COOKED_SIZE) throw new Problem(COOKED);
        if (size == RAW_SUB && names.size() == 1) return Ps1DiscConverter.convert(image, size, outDir);
        if (!rewrite) return cue;

        if (!outDir.isDirectory() && !outDir.mkdirs()) throw new IOException("cannot create " + outDir);
        File fixed = new File(outDir, Ps1DiscConverter.baseName(cue) + "-fixed.cue");
        String sheet = CUE_FILE.matcher(text).replaceFirst("$1" + Matcher.quoteReplacement("\"" + image.getAbsolutePath() + "\""));
        try (OutputStream out = new FileOutputStream(fixed)) {
            out.write(sheet.getBytes(StandardCharsets.UTF_8));
        }
        return fixed;
    }

    private static File named(File cue, String name) {
        File f = new File(name).isAbsolute() ? new File(name) : new File(cue.getParentFile(), name);
        return f.isFile() ? f : null;
    }

    /** True when the image has to be written anew for the emulator (which takes a while). */
    public static boolean needsConversion(File disc) {
        String name = disc.getName().toLowerCase(Locale.ROOT);
        try {
            return name.endsWith(".mdf") || (!name.endsWith(".cue") && !name.endsWith(".chd") && sectorSize(disc) == RAW_SUB);
        } catch (IOException e) {
            return false; // said by prepare
        }
    }

    /** Bytes per sector as the image itself shows them: 2352 or 2448 (sync patterns that far apart), 2048 (a file system without them), 0 unknown. */
    static int sectorSize(File image) throws IOException {
        try (RandomAccessFile f = new RandomAccessFile(image, "r")) {
            if (isSync(f, 0)) {
                if (isSync(f, RAW)) return RAW;
                if (isSync(f, RAW_SUB)) return RAW_SUB;
                return 0;
            }
            byte[] id = read(f, 16L * COOKED_SIZE + 1, 5);
            return id != null && ascii(id, 0, 5).equals("CD001") ? COOKED_SIZE : 0;
        }
    }

    private static boolean isSync(RandomAccessFile f, long at) throws IOException {
        byte[] b = read(f, at, 12);
        if (b == null || b[0] != 0 || b[11] != 0) return false;
        for (int i = 1; i < 11; i++) if (b[i] != (byte) 0xFF) return false;
        return true;
    }

    /** What the disc's own file system says it is: SYSTEM.CNF with BOOT (or PSX.EXE) is a PS1 disc, with BOOT2 a PS2 one. */
    static Kind identify(File image, int sectorSize) throws IOException {
        try (RandomAccessFile f = new RandomAccessFile(image, "r")) {
            byte[] volume = sector(f, 16, sectorSize);
            if (volume == null || !ascii(volume, 1, 5).equals("CD001")) return Kind.UNKNOWN;
            long root = intAt(volume, 158), length = intAt(volume, 166);
            for (long s = 0; s < Math.min(32, (length + 2047) / 2048); s++) {
                byte[] dir = sector(f, root + s, sectorSize);
                if (dir == null) return Kind.UNKNOWN;
                for (int o = 0; o + 34 <= dir.length && dir[o] != 0; o += dir[o] & 0xFF) {
                    int n = dir[o + 32] & 0xFF;
                    if (o + 33 + n > dir.length) break;
                    String name = ascii(dir, o + 33, n).toUpperCase(Locale.ROOT);
                    if (name.startsWith("PSX.EXE")) return Kind.PS1;
                    if (!name.startsWith("SYSTEM.CNF")) continue;
                    byte[] cnf = sector(f, intAt(dir, o + 2), sectorSize);
                    if (cnf == null) return Kind.UNKNOWN;
                    String text = ascii(cnf, 0, (int) Math.min(cnf.length, intAt(dir, o + 10))).toUpperCase(Locale.ROOT);
                    return text.contains("BOOT2") ? Kind.PS2 : text.contains("BOOT") ? Kind.PS1 : Kind.UNKNOWN;
                }
            }
            return Kind.UNKNOWN;
        }
    }

    /** The 2048 data bytes of a sector (mode 2 has them after a subheader); null past the end. */
    private static byte[] sector(RandomAccessFile f, long number, int sectorSize) throws IOException {
        long at = number * sectorSize;
        if (sectorSize != COOKED_SIZE) {
            byte[] mode = read(f, at + 15, 1);
            if (mode == null) return null;
            at += mode[0] == 2 ? 24 : 16;
        }
        return read(f, at, COOKED_SIZE);
    }

    private static byte[] read(RandomAccessFile f, long at, int length) throws IOException {
        if (at < 0 || at + length > f.length()) return null;
        byte[] b = new byte[length];
        f.seek(at);
        f.readFully(b);
        return b;
    }

    private static String ascii(byte[] b, int at, int length) {
        return new String(b, at, length, StandardCharsets.ISO_8859_1);
    }

    private static long intAt(byte[] b, int o) {
        return (b[o] & 0xFFL) | ((b[o + 1] & 0xFFL) << 8) | ((b[o + 2] & 0xFFL) << 16) | ((b[o + 3] & 0xFFL) << 24);
    }
}
