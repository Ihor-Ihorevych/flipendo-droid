package io.github.flipendo.spike;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** Desktop tests of HdPack (no Android): android/tests/run.sh compiles and runs them. */
public final class HdPackTest {
    private static int failures = 0;

    private static void check(boolean ok, String name) {
        System.out.println((ok ? "PASS " : "FAIL ") + name);
        if (!ok) failures++;
    }

    private static HdPack.Asset asset(String name) {
        HdPack.Asset a = new HdPack.Asset();
        a.name = name;
        return a;
    }

    public static void main(String[] args) {
        check(HdPack.menuArtName("ru").equals("hp1-hd-menuart-ru.zip"), "ru gets the Russian menu art");
        check(HdPack.menuArtName("ru-RU").equals("hp1-hd-menuart-ru.zip"), "ru-RU gets the Russian menu art");
        check(HdPack.menuArtName("de").equals("hp1-hd-menuart-en.zip"), "another language gets the English menu art");
        check(HdPack.menuArtName(null).equals("hp1-hd-menuart-en.zip"), "no language gets the English menu art");

        check(HdPack.wantedNames("ru").equals(Arrays.asList(HdPack.MAIN, "hp1-hd-menuart-ru.zip")), "the wanted packs are the main one and the menu art");

        check(HdPack.notInstalled(HdPack.wantedNames("en"), null).size() == 2, "with no marker both packs are missing");
        check(HdPack.notInstalled(HdPack.wantedNames("en"), "hp1-hd-textures.zip aa\nhp1-hd-menuart-en.zip bb\n").isEmpty(), "with both marker lines nothing is missing");
        check(HdPack.notInstalled(HdPack.wantedNames("en"), "hp1-hd-textures.zip aa\n").equals(Arrays.asList("hp1-hd-menuart-en.zip")), "with only the main line the menu art is missing");

        String switched = HdPack.withInstalled("hp1-hd-textures.zip aa\nhp1-hd-menuart-ru.zip bb\n", "hp1-hd-menuart-en.zip", "cc");
        check(switched.equals("hp1-hd-textures.zip aa\nhp1-hd-menuart-en.zip cc\n"), "installing English menu art drops the Russian line");
        check(HdPack.notInstalled(HdPack.wantedNames("ru"), switched).equals(Arrays.asList("hp1-hd-menuart-ru.zip")), "after the switch the Russian menu art is missing again");

        check(HdPack.withInstalled("hp1-hd-textures.zip aa\n", HdPack.MAIN, "zz").equals("hp1-hd-textures.zip zz\n"), "reinstalling a pack replaces its line");
        check(HdPack.withInstalled(null, HdPack.MAIN, "aa").equals("hp1-hd-textures.zip aa\n"), "a first install makes the marker");

        check(HdPack.enoughSpace(3_000_000_000L, 1_000_000_000L), "three times the download is enough");
        check(!HdPack.enoughSpace(2_999_999_999L, 1_000_000_000L), "less than three times is not enough");
        check(HdPack.enoughSpace(0, 0), "nothing to download needs nothing");

        List<HdPack.Asset> assets = new ArrayList<>();
        assets.add(asset("other.zip"));
        assets.add(asset(HdPack.MAIN));
        check(HdPack.find(assets, HdPack.MAIN) == assets.get(1), "finds the main asset");
        check(HdPack.find(assets, "nope.zip") == null, "an unknown name is not found");

        // a retried download: 206 means the server sends the rest, 200 means it sends everything again
        check(HdPack.resumeFrom(206, 1000) == 1000, "206 carries on from what is there");
        check(HdPack.resumeFrom(200, 1000) == 0, "200 starts the download over");
        check(HdPack.resumeFrom(206, 0) == 0, "nothing downloaded yet starts at zero");
        check(HdPack.resumeFrom(200, 0) == 0, "a first answer starts at zero");

        check(HdPack.totalFrom(500, 1000, 7) == 1500, "the rest of the file plus what is there is the whole size");
        check(HdPack.totalFrom(1500, 0, 7) == 1500, "a download that starts over names the whole size");
        check(HdPack.totalFrom(-1, 1000, 7) == 7, "a server that names no length leaves the size the release gave");
        check(HdPack.totalFrom(0, 1000, 0) == 0, "no length and no release size: the size stays unknown");

        System.out.println(failures == 0 ? "all hd pack tests pass" : failures + " failed");
        if (failures != 0) System.exit(1);
    }
}
