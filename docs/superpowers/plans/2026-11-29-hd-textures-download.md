# HD Textures Download Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** The Android launcher downloads the HD texture pack (HP1 only) from GitHub when the player ticks "HD textures", installs it on Play, and never asks again.

**Architecture:** A pure `HdPack` class holds names, the marker format and the space rule (desktop-tested). `Updater` gains a release-asset lookup and a generic checksum-verified `fetch`. `SetupActivity` gets a download dialog on tick, a Play-time install of the downloaded zips (reusing the zip unpacker), and the HP1-only box.

**Tech Stack:** Java 8 source level, Android SDK 35 (`android.jar`), `org.json`, `HttpURLConnection`; desktop tests via `android/tests/run.sh`.

**Spec:** `docs/superpowers/specs/2026-11-29-hd-textures-download-design.md`

## Global Constraints

- Release: `Ihor-Ihorevych/flipendo-droid`, tag `hd-textures-hp1`; assets `hp1-hd-textures.zip`, `hp1-hd-menuart-en.zip`, `hp1-hd-menuart-ru.zip`.
- Checksums come from the release API's `digest` field (`sha256:<hex>`); a mismatch deletes the file and fails.
- Marker file `.flipendo-hd.list` in the game folder; downloaded zips in `<filesDir>/hdpack/` with `<name>.sha256` sidecars.
- The HD box is visible for HP1 only; texture packs are only ever applied in the `hp1` branch of the launch code.
- Source level 8 (no `var`, no text blocks); UI strings go through `tr("English")` and are added to `Tr.java`.
- The working tree already has unrelated uncommitted edits in `SetupActivity.java`, `Tr.java`, `FlipendoActivity.java`, `docs/android.md`, `android/tests/run.sh`: **make no commits**; leave staging to the owner.

## Review Focus

- Network drops or the phone goes offline mid-download: partial file removed, box unticks, message shown, Play still starts the game without HD (manual check, Task 4).
- Not enough free space: refused before any bytes are fetched, box unticks (`enoughSpace` test, Task 2; manual check).
- Language switched ru→en or en→ru after install: only the menu art changes and no stale file of the other language remains (`withInstalled` test, Task 2; both zips are complete sets, Task 1).
- Checksum mismatch: file deleted, nothing installed, box unticks (Task 3 `fetch`; manual check with a wrong digest).
- HP2 or HP3 selected while HD is ticked for HP1: box hidden, nothing installed into their folders (Task 4 manual check).

---

### Task 1: Make the English menu-art zip a complete set

The ESRGAN pack carries `moontitle1-6.dds` and `Logo1/2.dds`; the Russian zip overrides all 8, the English one only 2. Without the 6 files, switching ru→en would leave Russian moon titles.

**Files:**
- Build in: `C:\Users\Ihor\AppData\Local\Temp\claude\40c779010206f49b\be78a1db-5f6b-4ae5-a4a9-7b542242806a\scratchpad\hd-out\` (the scratch folder; `mkzip.py` is next to it)
- Replace release asset: `hp1-hd-menuart-en.zip` on `hd-textures-hp1`

**Interfaces:**
- Produces: `hp1-hd-menuart-en.zip` with exactly `Textures/MenuArt/{Logo1,Logo2,moontitle1..6}.dds`.

- [ ] **Step 1: Build the zip** from `texture-packs/esrgan/Textures/MenuArt` overlaid by `texture-packs/menu-art/Harry Potter and the Philosopher's Stone/Textures/MenuArt`: stage both into one scratch `Textures/MenuArt/` folder (the second copied over the first) and run `python -I mkzip.py hp1-hd-menuart-en.zip <stage>` (the script's last argument wins on name clashes).
- [ ] **Step 2: Verify** the zip lists 8 entries and the two logos are byte-identical to the menu-art pack's: `python -I -c "import zipfile,sys;print(sorted(zipfile.ZipFile(sys.argv[1]).namelist()))" hp1-hd-menuart-en.zip` prints 8 `Textures/MenuArt/...` names.
- [ ] **Step 3: Replace the asset** (same release the owner approved): `gh release upload hd-textures-hp1 hp1-hd-menuart-en.zip --clobber -R Ihor-Ihorevych/flipendo-droid`, then update the release notes' SHA-256 line for it (`gh release edit ... --notes-file`), and confirm `gh release view hd-textures-hp1 --json assets` shows the new digest.

---

### Task 2: `HdPack` pure helpers

**Files:**
- Create: `android/java/io/github/flipendo/spike/HdPack.java`
- Create: `android/tests/HdPackTest.java`
- Modify: `android/tests/run.sh` (add `HdPack.java` and `HdPackTest.java` to the `javac` list and a `java -cp "$OUT" io.github.flipendo.spike.HdPackTest` line, same style as the others)

**Interfaces:**
- Produces (all `static`, package-private, no Android imports):
  - `String TAG = "hd-textures-hp1"`, `String MAIN = "hp1-hd-textures.zip"`
  - `final class Asset { String name = "", url = "", sha256 = ""; long size; }`
  - `String menuArtName(String language)` → `"hp1-hd-menuart-ru.zip"` when `language` starts with `ru`, else `"hp1-hd-menuart-en.zip"`; a null language gives English
  - `List<String> wantedNames(String language)` → `[MAIN, menuArtName(language)]`
  - `List<String> notInstalled(List<String> names, String marker)` → the names with no marker line starting `"<name> "`; `marker` may be null
  - `String withInstalled(String marker, String name, String sha256)` → marker text (lines `"<name> <sha>\n"`) with `name`'s line replaced or added; installing a menu-art name (`hp1-hd-menuart-` prefix) also drops the other menu-art line
  - `boolean enoughSpace(long freeBytes, long downloadBytes)` → `freeBytes >= 3 * downloadBytes` (zip + about twice its size unpacked)
  - `Asset find(List<Asset> assets, String name)` → the asset or null

- [ ] **Step 1: Write the failing test** `HdPackTest` (same `check(boolean, String)` harness as `UpdateRulesTest`) with these assertions:
  - `menuArtName("ru")`, `menuArtName("ru-RU")` equal `hp1-hd-menuart-ru.zip`; `menuArtName("de")`, `menuArtName(null)` equal `hp1-hd-menuart-en.zip`
  - `wantedNames("ru")` equals `[MAIN, "hp1-hd-menuart-ru.zip"]`
  - `notInstalled(wantedNames("en"), null)` has 2 names; with marker `"hp1-hd-textures.zip aa\nhp1-hd-menuart-en.zip bb\n"` it is empty; with only the first line it is `["hp1-hd-menuart-en.zip"]`
  - language switch: `withInstalled("hp1-hd-textures.zip aa\nhp1-hd-menuart-ru.zip bb\n", "hp1-hd-menuart-en.zip", "cc")` equals `"hp1-hd-textures.zip aa\nhp1-hd-menuart-en.zip cc\n"`; and `notInstalled(wantedNames("ru"), thatResult)` is `["hp1-hd-menuart-ru.zip"]`
  - same-name refresh: `withInstalled("hp1-hd-textures.zip aa\n", MAIN, "zz")` equals `"hp1-hd-textures.zip zz\n"`; `withInstalled(null, MAIN, "aa")` equals `"hp1-hd-textures.zip aa\n"`
  - `enoughSpace(3_000_000_000L, 1_000_000_000L)` true; `enoughSpace(2_999_999_999L, 1_000_000_000L)` false; `enoughSpace(0, 0)` true
  - `find` returns the asset named `MAIN` from a two-element list and null for an unknown name
- [ ] **Step 2: Run** `android/tests/run.sh` and confirm it fails to compile (`HdPack` missing).
- [ ] **Step 3: Implement `HdPack`** as described in Interfaces; marker handling is line-based (`split("\n")`, skip empty lines, rebuild with a trailing `"\n"`).
- [ ] **Step 4: Run** `android/tests/run.sh`; expect every test class, `HdPackTest` included, to print only `PASS` lines and the script to exit 0.

---

### Task 3: `Updater`: release asset lookup and checksum-verified fetch

**Files:**
- Modify: `android/java/io/github/flipendo/spike/Updater.java`

**Interfaces:**
- Consumes: `HdPack.Asset`, `HdPack.TAG`, existing `Updater.open`, `httpGet`, `hex`, `Progress`, `REPO`.
- Produces:
  - `static List<HdPack.Asset> hdAssets() throws IOException`: GET `https://api.github.com/repos/<REPO>/releases/tags/<HdPack.TAG>`, one `Asset` per entry of `assets` (`name`, `browser_download_url`, `size`, `digest` with the `sha256:` prefix stripped and lower-cased); a non-JSON answer is an `IOException("GitHub answered something else than a release")`
  - `static File fetch(String url, File target, long size, String sha256, Progress progress) throws IOException`: downloads to `<target>.part` (parent dirs created), returns `target` after the size check and the SHA-256 check (skipped only when `sha256` is empty), returns null when `progress` cancels (the `.part` file removed); any failure removes the `.part` file

- [ ] **Step 1: Extract** the body of `download` between `HttpURLConnection c = open(release.apkUrl)` and the `renameTo` into `fetch` (same checks and messages, `release.size`/`release.sha256` become parameters); `download` keeps `deleteOld`, calls `fetch(release.apkUrl, target, release.size, release.sha256, progress)`, then keeps the `sameSigner` check. The update path's behaviour must not change.
- [ ] **Step 2: Add `hdAssets`** next to `parseReleases`, parsing with `org.json` like it does.
- [ ] **Step 3: Compile check** (the desktop tests cannot see `org.json`/Android): from the repo root,
  `AJ="$LOCALAPPDATA/Android/Sdk/platforms/android-35/android.jar"; javac -Xlint:-options -source 8 -target 8 -cp "$AJ" -d "$(mktemp -d)" android/deps/SDL/android-project/app/src/main/java/org/libsdl/app/*.java android/java/io/github/flipendo/spike/*.java`
  Expected: no errors.
- [ ] **Step 4: Check the live answer has what `hdAssets` reads:** `curl -s https://api.github.com/repos/Ihor-Ihorevych/flipendo-droid/releases/tags/hd-textures-hp1` shows three assets, each with `browser_download_url`, `size` and `digest` starting `sha256:`.

---

### Task 4: `SetupActivity`: download on tick, install on Play, HP1-only

**Files:**
- Modify: `android/java/io/github/flipendo/spike/SetupActivity.java` (box built around the `// HD textures:` block; `showGame()`; `applyTexturePacks`; `importTextureZip`; the Play thread's texture call)

**Interfaces:**
- Consumes: `HdPack.*` (Task 2), `Updater.hdAssets/fetch` (Task 3), existing `say`, `readSmallFile`, `writeSmallFile`, `displayName`, `findIgnoringCase`, `chosenLanguage`, `pickHdZip`, `ui`, `dp`, `PREF_HD`, `PREF_HD_ZIP`.
- Produces (private, in `SetupActivity`):
  - `static final String HD_MARKER = ".flipendo-hd.list"`, `HD_DIR = "hdpack"`
  - `private File hdDir()` → `new File(getFilesDir(), HD_DIR)`
  - `private boolean hdReady(String language)`: true when every `HdPack.wantedNames(language)` name is either in `GAME_DIR/HD_MARKER` or has a zip plus `.sha256` sidecar in `hdDir()`
  - `private void downloadHd(CompoundButton box)`: confirmation dialog (size from `HdPack` assets' sum, "Wi-Fi recommended"), then a cancellable progress dialog like `showUpdateDialog`'s, on a worker thread; on success a toast, on failure/cancel/no space `box.setChecked(false)` and a toast with the reason
  - `private void fetchHdZips(String language, Updater.Progress p) throws IOException`: for each wanted name that is not installed and has no local zip: take its `Asset` from `Updater.hdAssets()`, check `HdPack.enoughSpace(hdDir().getUsableSpace(), missing total size)`, `Updater.fetch` into `hdDir()/<name>`, write the `.sha256` sidecar
  - `private void installHdZips(File gameDir, File manifest, String language) throws IOException`: for each name in `HdPack.notInstalled(wantedNames(language), marker)` that has a local zip, unpack it with the shared unpacker, record it with `HdPack.withInstalled`, delete the zip and its sidecar

- [ ] **Step 1: Share the unpacker.** Split `importTextureZip` so its zip loop becomes `private int unpackTextureZip(InputStream in, File textures, StringBuilder installed)` (behaviour unchanged: only `.dds` below a `Textures` folder, no `..`, `say(...)` progress, returns the count); `importTextureZip` calls it with the picker stream and keeps its marker/manifest writes and the "no Textures folder" error.
- [ ] **Step 2: Add `hdReady`, `fetchHdZips`, `installHdZips`, `downloadHd`** as specified above. A zip whose installation throws is kept (so the next Play retries); `installHdZips` throws the `IOException` after leaving the marker at the last successful asset.
- [ ] **Step 3: Wire the box.** In the `hd` checkbox listener, the `!carriesTexturePacks()` branch becomes: when ticked and `PREF_HD_ZIP == null` and `!hdReady(chosenLanguage(this))`, call `downloadHd(b)`; the picker is no longer opened by ticking. Add a small muted "Choose a zip instead" `TextView` (visible with the hint, only when `!carriesTexturePacks()`, added to `hdOptions`) that calls `pickHdZip(hd)`. Replace the hint text for the non-carrying case with the download wording (English text is the `Tr` key; mention about 680 MB, one-time, from GitHub, 1.3 GB on the phone, untick to remove).
- [ ] **Step 4: Install on Play.** In `applyTexturePacks`, the `!carried && enabled` branch becomes: when `PREF_HD_ZIP != null` keep `importTextureZip(...)`; otherwise `fetchHdZips(set language, progress via say)` for anything missing (this covers a switched language or cleared zips; a failure is caught by the existing caller's `IOException` handler and shown) then `installHdZips(...)`. The `!enabled` branch also deletes `HD_MARKER` and empties `hdDir()`.
- [ ] **Step 5: HP1 only.** In `showGame()` hide `hdOptions` unless `"hp1".equals(game)` (today it hides only for hp3). Update the comments at the two places that say "HP1, HP2".
- [ ] **Step 6: Compile check** (Task 3 Step 3 command); expect no errors.
- [ ] **Step 7: Phone check** (the owner's phone, light APK: `android/build-apk.sh --install`): untick-by-default box; tick → confirmation → progress → toast; kill the app, reopen: box still ticked, no dialog; Play installs textures (progress shows "Installing textures"); relaunch: no download, no unpack. Then: untick + Play removes them; switch the launcher language ru↔en and Play: menu art follows with no re-download of the main zip; enable airplane mode and tick: the box unticks with a message; select HP2: the box is hidden.

---

### Task 5: Translations and docs

**Files:**
- Modify: `android/java/io/github/flipendo/spike/Tr.java`
- Modify: `docs/android.md`

**Interfaces:**
- Consumes: the English strings added in Task 4 (every new `tr("...")` literal).

- [ ] **Step 1: Add each new string** to the `T` table (rows `{ English, Russian, Ukrainian, Belarusian }`) and to `T3` (`{ English, German, Spanish }`), next to the existing "HD textures" rows; the Georgian/Latvian table `T2` too. Rows missing from a language fall back to English, so a gap shows English rather than failing.
- [ ] **Step 2: Docs.** In `docs/android.md` update the HD textures bullets and the 0.4.x-style changelog section the file keeps at its top (new entry: HD textures download from the app, HP1 only, stays on after the first time); note the release `hd-textures-hp1` and how to publish a new pack there (names, complete menu-art sets).
- [ ] **Step 3: Final check:** `android/tests/run.sh` exits 0; the Task 3 compile command has no errors.
