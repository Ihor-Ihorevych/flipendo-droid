package io.github.flipendo.spike;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Arrays;

/** Desktop tests of Ps1DiscCheck (no Android): android/tests/run.sh compiles and runs them. With image files as arguments it says what each one is. */
public final class Ps1DiscCheckTest {
    private static int failures = 0;

    private static void check(boolean ok, String name) {
        System.out.println((ok ? "PASS " : "FAIL ") + name);
        if (!ok) failures++;
    }

    private static File dir() throws IOException {
        return Files.createTempDirectory("ps1check").toFile();
    }

    private static File write(File dir, String name, byte[] data) throws IOException {
        File f = new File(dir, name);
        Files.write(f.toPath(), data);
        return f;
    }

    private static File write(File dir, String name, String text) throws IOException {
        return write(dir, name, text.getBytes(StandardCharsets.UTF_8));
    }

    private static void put(byte[] b, int at, String s) {
        byte[] t = s.getBytes(StandardCharsets.US_ASCII);
        System.arraycopy(t, 0, b, at, t.length);
    }

    private static void putInt(byte[] b, int o, int v) {
        for (int i = 0; i < 4; i++) b[o + i] = (byte) (v >> (8 * i));
    }

    /** A tiny disc of 24 sectors: volume descriptor in 16, root folder in 20, SYSTEM.CNF with the given text in 21. */
    static byte[] disc(int sectorSize, String cnf) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        for (int s = 0; s < 24; s++) {
            byte[] data = new byte[2048];
            if (s == 16) {
                data[0] = 1;
                put(data, 1, "CD001");
                putInt(data, 158, 20);
                putInt(data, 166, 2048);
            } else if (s == 20) {
                data[0] = 46;
                putInt(data, 2, 21);
                putInt(data, 10, cnf.length());
                data[32] = 12;
                put(data, 33, "SYSTEM.CNF;1");
            } else if (s == 21) {
                put(data, 0, cnf);
            }
            if (sectorSize == 2048) {
                out.write(data, 0, 2048);
                continue;
            }
            byte[] raw = new byte[sectorSize];
            Arrays.fill(raw, 1, 11, (byte) 0xFF);
            raw[15] = 2;
            System.arraycopy(data, 0, raw, 24, 2048);
            for (int i = 2352; i < sectorSize; i++) raw[i] = 0x55;
            out.write(raw, 0, sectorSize);
        }
        return out.toByteArray();
    }

    private static final String PS1 = "BOOT = cdrom:\\SLUS_014.15;1\r\n", PS2 = "BOOT2 = cdrom0:\\SLES_511.92;1\r\n";

    private static String problem(File disc) {
        try {
            Ps1DiscCheck.prepare(disc, dir());
            return "none";
        } catch (IOException e) {
            return e.getMessage();
        }
    }

    public static void main(String[] args) throws Exception {
        if (args.length > 0) {
            for (String a : args) {
                File f = new File(a);
                int size = Ps1DiscCheck.sectorSize(f);
                System.out.println(a + ": sectors of " + size + ", " + (size == 0 ? "?" : Ps1DiscCheck.identify(f, size)));
            }
            return;
        }
        File d = dir(), out = dir();
        File bin = write(d, "raw.bin", disc(2352, PS1));
        check(Ps1DiscCheck.prepare(bin, out).equals(bin), "a raw image is played as it is");

        File mdf = write(d, "alone.mdf", disc(2448, PS1));
        File cue = Ps1DiscCheck.prepare(mdf, out);
        check(cue.getName().equals("alone.cue") && Arrays.equals(Files.readAllBytes(new File(out, "alone.bin").toPath()), disc(2352, PS1)),
                "an .mdf without its .mds is converted");
        write(d, "odd.mds", "something else");
        check(Ps1DiscCheck.prepare(write(d, "odd.mdf", disc(2448, PS1)), out).getName().equals("odd.cue"), "an .mds of another program does not matter");
        check(Ps1DiscCheck.prepare(write(d, "plain.mdf", disc(2352, PS1)), out).getName().equals("plain.cue"), "an .mdf of 2352-byte sectors becomes a BIN/CUE");
        File sub = write(d, "sub.img", disc(2448, PS1));
        check(Ps1DiscCheck.prepare(sub, out).getName().equals("sub.cue") && Ps1DiscCheck.needsConversion(sub) && !Ps1DiscCheck.needsConversion(bin),
                "subchannel bytes are taken out of any image");
        File same = dir();
        File inPlace = write(same, "x.bin", disc(2448, PS1));
        Ps1DiscCheck.prepare(inPlace, same);
        check(inPlace.length() == 24 * 2448, "an image in the output folder is not overwritten");

        check(problem(write(d, "small.iso", disc(2048, PS1))).equals(Ps1DiscCheck.COOKED), "a 2048-byte .iso is refused");
        check(problem(write(d, "ps2.iso", disc(2048, PS2))).equals(Ps1DiscCheck.PS2_DISC), "a PS2 .iso belongs to the other tab");
        check(problem(write(d, "ps2.bin", disc(2352, PS2))).equals(Ps1DiscCheck.PS2_DISC), "and so does a raw PS2 image");
        check(problem(write(d, "zero.iso", new byte[100000])).equals(Ps1DiscCheck.DAMAGED), "a file of zeros is refused");
        check(problem(write(d, "empty.bin", new byte[0])).equals(Ps1DiscCheck.DAMAGED), "an empty file is refused");
        check(problem(write(d, "noboot.bin", disc(2352, "nothing"))).equals(Ps1DiscCheck.DAMAGED), "a disc that starts nothing is refused");
        check(problem(write(d, "zero.mdf", new byte[100000])).equals(Ps1DiscCheck.DAMAGED), "an .mdf that is no disc is refused");

        String sheet = "FILE \"%s\" BINARY\r\n  TRACK 01 MODE2/2352\r\n    INDEX 01 00:00:00\r\n";
        File good = write(d, "good.cue", String.format(sheet, "raw.bin"));
        check(Ps1DiscCheck.prepare(good, out).equals(good), "a sheet whose file is there is played as it is");
        File one = dir();
        File lost = write(one, "game.cue", String.format(sheet, "old name.bin"));
        check(problem(lost).equals(Ps1DiscCheck.NO_BIN), "a sheet without its .bin is refused");
        File other = write(one, "new $1 name.bin", disc(2352, PS1));
        File fixed = Ps1DiscCheck.prepare(lost, out);
        String text = new String(Files.readAllBytes(fixed.toPath()), StandardCharsets.UTF_8);
        check(!fixed.equals(lost) && text.equals(String.format(sheet, other.getAbsolutePath())), "a renamed .bin is named in a new sheet");
        File two = dir();
        File byName = write(two, "game.cue", String.format(sheet, "old.bin"));
        write(two, "game.bin", disc(2352, PS1));
        write(two, "other.bin", disc(2352, PS1));
        check(Ps1DiscCheck.prepare(byName, out).equals(byName), "a .bin with the sheet's name is found by the emulator");
        write(two, "tracks.cue", String.format(sheet, "game.bin") + "FILE \"music.bin\" BINARY\r\n  TRACK 02 AUDIO\r\n    INDEX 01 00:00:00\r\n");
        check(problem(new File(two, "tracks.cue")).equals(Ps1DiscCheck.NO_BIN), "every file of a sheet has to be there");
        write(two, "ps2.bin", disc(2352, PS2));
        check(problem(write(two, "ps2.cue", String.format(sheet, "ps2.bin"))).equals(Ps1DiscCheck.PS2_DISC), "a sheet of a PS2 disc is refused");
        check(problem(write(two, "text.cue", "hello")).equals(Ps1DiscCheck.DAMAGED), "a sheet without a file is refused");

        System.out.println(failures == 0 ? "ALL PASS" : failures + " FAILED");
        System.exit(failures == 0 ? 0 : 1);
    }
}
