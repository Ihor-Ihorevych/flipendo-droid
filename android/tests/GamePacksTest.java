package io.github.flipendo.spike;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/** Desktop tests of GamePacks (no Android): android/tests/run.sh compiles and runs them. */
public final class GamePacksTest {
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
        return new String(Files.readAllBytes(f.toPath()), StandardCharsets.ISO_8859_1);
    }

    public static void main(String[] args) throws Exception {
        File base = Files.createTempDirectory("gamepacks").toFile();
        File files = new File(base, "files");
        // a game folder as an install has it: lower-case folder names, the texts and sounds in English
        File game = new File(base, "HP2");
        write(new File(game, "sounds/AllDialog.uax"), "english dialogue");
        write(new File(game, "sounds/Same.uax"), "same");
        write(new File(game, "system/HpMenu.int"), "english menu");
        write(new File(game, "system/HpDialog.int"), "english dialog");
        write(new File(game, "system/Default.ini"), "[Engine.Engine]\nLanguage=int\n");
        write(new File(game, "system/HP2.exe"), "exe");

        // ---- sound from a folder ----
        File dub = new File(base, "dub");
        write(new File(dub, "Sounds/ALLDIALOG.UAX"), "russian dialogue");
        write(new File(dub, "Sounds/Same.uax"), "same");
        write(new File(dub, "Sounds/Unknown.uax"), "not in the game");
        write(new File(dub, "Sounds/readme.txt"), "text");
        GamePacks.Imported sound = GamePacks.importFolder(files, "hp2", GamePacks.SOUND, dub, game, "Russian dub");
        check(sound.pack != null && sound.error == null, "sound pack imported from a folder with a Sounds folder");
        check(sound.pack != null && sound.pack.id.equals("russian-dub") && sound.pack.label.equals("Russian dub"), "pack id is a slug, the label is kept");
        List<GamePacks.Pack> listed = GamePacks.list(files, "hp2", GamePacks.SOUND);
        check(listed.size() == 1 && listed.get(0).id.equals("russian-dub"), "the pack is listed");
        File kept = new File(files, "packs/hp2/sound/russian-dub/files/Sounds/ALLDIALOG.UAX");
        check(kept.isFile() && !new File(files, "packs/hp2/sound/russian-dub/files/Sounds/Same.uax").exists()
                && !new File(files, "packs/hp2/sound/russian-dub/files/Sounds/Unknown.uax").exists(), "only the differing sound the game has is kept");

        // a second import under the same name gets its own id
        GamePacks.Imported again = GamePacks.importFolder(files, "hp2", GamePacks.SOUND, dub, game, "Russian dub");
        check(again.pack != null && again.pack.id.equals("russian-dub-2"), "the same label twice gets a free id");

        // ---- localized sound (HP3's alldialog.rus_uax is a new file next to alldialog.uax) ----
        File loc = new File(base, "loc");
        write(new File(loc, "alldialog.rus_uax"), "russian");
        GamePacks.Imported localized = GamePacks.importFolder(files, "hp2", GamePacks.SOUND, loc, game, "RU voices");
        check(localized.pack != null && localized.pack.lang.equals("rus"), "a localized *_uax is taken though the game lacks it, its language read");

        // ---- apply, no-op, switch, restore ----
        GamePacks.apply(game, files, "hp2", GamePacks.SOUND, sound.pack, null);
        check(read(new File(game, "sounds/AllDialog.uax")).equals("russian dialogue"), "the dub replaces the game's file (case of the game kept)");
        check("russian-dub".equals(GamePacks.installedId(game, GamePacks.SOUND)), "the marker names the pack");
        check(read(new File(game, ".pack-sound-backup/Sounds/ALLDIALOG.UAX")).equals("english dialogue"), "the original is backed up");
        check(GamePacks.isCurrent(game, files, "hp2", GamePacks.SOUND, sound.pack), "the pack is current");
        long stamp = new File(game, "sounds/AllDialog.uax").lastModified();
        Thread.sleep(20);
        GamePacks.apply(game, files, "hp2", GamePacks.SOUND, sound.pack, null);
        check(new File(game, "sounds/AllDialog.uax").lastModified() == stamp, "applying the current pack again changes nothing");
        GamePacks.apply(game, files, "hp2", GamePacks.SOUND, localized.pack, null);
        check(read(new File(game, "sounds/AllDialog.uax")).equals("english dialogue") && new File(game, "sounds/alldialog.rus_uax").isFile(),
                "switching puts the first pack's originals back, then installs the next");
        GamePacks.apply(game, files, "hp2", GamePacks.SOUND, null, null);
        check(!new File(game, "sounds/alldialog.rus_uax").exists() && read(new File(game, "sounds/AllDialog.uax")).equals("english dialogue"),
                "Original removes added files and keeps the game's own");
        check(GamePacks.installedId(game, GamePacks.SOUND) == null && !new File(game, ".pack-sound-backup").exists(), "no marker or backup is left");

        // a game folder copied over again loses the files: the pack is current no more and goes in again
        GamePacks.apply(game, files, "hp2", GamePacks.SOUND, sound.pack, null);
        write(new File(game, "sounds/AllDialog.uax"), "english dialogue, copied over again"); // the check is by size, as the launcher's others
        check(!GamePacks.isCurrent(game, files, "hp2", GamePacks.SOUND, sound.pack), "a replaced file means the pack is not current");
        GamePacks.apply(game, files, "hp2", GamePacks.SOUND, sound.pack, null);
        check(read(new File(game, "sounds/AllDialog.uax")).equals("russian dialogue"), "the pack goes in again");
        GamePacks.apply(game, files, "hp2", GamePacks.SOUND, null, null);

        // ---- text from a folder ----
        File text = new File(base, "text");
        write(new File(text, "HpMenu.rus"), "russian menu");
        write(new File(text, "HPDIALOG.RUS"), "russian dialog");
        write(new File(text, "Default.ini"), "Language=rus");
        write(new File(text, "SAPFont.rus"), "font");
        write(new File(text, "Unrelated.rus"), "no such text in the game");
        write(new File(text, "D3D.dll"), "dll");
        GamePacks.Imported ru = GamePacks.importFolder(files, "hp2", GamePacks.TEXT, text, game, "Russian text");
        check(ru.pack != null && ru.pack.lang.equals("rus"), "text pack imported, language rus");
        File payload = new File(files, "packs/hp2/text/russian-text/files/System");
        String[] names = payload.list();
        check(names != null && names.length == 2, "only the game's texts are kept (not Default.ini, SAPFont, DLLs, unknown texts)");
        GamePacks.apply(game, files, "hp2", GamePacks.TEXT, ru.pack, null);
        check(read(new File(game, "system/HpMenu.rus")).equals("russian menu") && read(new File(game, "system/HpMenu.int")).equals("english menu"),
                "text files are added next to the English ones");
        check(GamePacks.installedId(game, GamePacks.SOUND) == null && "russian-text".equals(GamePacks.installedId(game, GamePacks.TEXT)),
                "text and sound are separate");
        GamePacks.apply(game, files, "hp2", GamePacks.TEXT, null, null);
        check(!new File(game, "system/HpMenu.rus").exists(), "Original takes the added texts out");

        // ---- a replacement .int pack ----
        File ints = new File(base, "ints");
        write(new File(ints, "HpMenu.int"), "better english menu");
        GamePacks.Imported better = GamePacks.importFolder(files, "hp2", GamePacks.TEXT, ints, game, "Edited");
        GamePacks.apply(game, files, "hp2", GamePacks.TEXT, better.pack, null);
        check(read(new File(game, "system/HpMenu.int")).equals("better english menu") && better.pack.lang.equals("int"), "a changed .int is put over the original");
        GamePacks.apply(game, files, "hp2", GamePacks.TEXT, null, null);
        check(read(new File(game, "system/HpMenu.int")).equals("english menu"), "and the original comes back");

        // ---- errors ----
        File empty = new File(base, "empty");
        write(new File(empty, "notes.txt"), "x");
        GamePacks.Imported none = GamePacks.importFolder(files, "hp2", GamePacks.SOUND, empty, game, "Nothing");
        check(none.pack == null && none.error != null, "a folder without the game's sounds is turned down");
        File same = new File(base, "same");
        write(new File(same, "Same.uax"), "same");
        GamePacks.Imported nothingNew = GamePacks.importFolder(files, "hp2", GamePacks.SOUND, same, game, "Same");
        check(nothingNew.pack == null && nothingNew.error != null, "files equal to the game's are turned down");
        check(GamePacks.find(files, "hp2", GamePacks.SOUND, "../x") == null && GamePacks.find(files, "hp2", GamePacks.SOUND, "missing") == null, "find refuses odd ids");

        // ---- zip ----
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        ZipOutputStream zip = new ZipOutputStream(bytes);
        zip.putNextEntry(new ZipEntry("Dub/Sounds/AllDialog.uax"));
        zip.write("zipped dialogue".getBytes(StandardCharsets.ISO_8859_1));
        zip.closeEntry();
        zip.putNextEntry(new ZipEntry("../evil.uax"));
        zip.write("x".getBytes(StandardCharsets.ISO_8859_1));
        zip.closeEntry();
        zip.close();
        GamePacks.Imported zipped = GamePacks.importZip(files, "hp1", GamePacks.SOUND,
                new java.io.ByteArrayInputStream(bytes.toByteArray()), game, "From zip");
        check(zipped.pack != null && read(new File(files, "packs/hp1/sound/from-zip/files/Sounds/AllDialog.uax")).equals("zipped dialogue"),
                "a zip with the Sounds folder inside a folder is read");
        check(!new File(files, "packs/hp1/sound/evil.uax").exists() && !new File(files, "packs/hp1/evil.uax").exists() && !new File(base, "evil.uax").exists(), "no zip entry leaves the folder");
        check(!new File(files, "packs/hp1/sound/.unzip.part").exists(), "the unpacking folder is gone");

        check(GamePacks.delete(files, "hp1", GamePacks.SOUND, "from-zip") && GamePacks.list(files, "hp1", GamePacks.SOUND).isEmpty(), "a pack can be deleted");

        System.out.println(failures == 0 ? "ALL PASSED" : failures + " FAILED");
        if (failures != 0) System.exit(1);
    }
}
