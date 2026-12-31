<p align="center">
  <picture>
    <source media="(prefers-color-scheme: dark)" srcset="images/branding/flipendo-logo-dark.png">
    <source media="(prefers-color-scheme: light)" srcset="images/branding/flipendo-logo.png">
    <img src="images/branding/flipendo-logo.png" alt="Flipendo" width="560">
  </picture>
</p>

<p align="center">
  <b>Flipendo Droid: Harry Potter and the Sorcerer's Stone (2001), the Chamber of Secrets (2002) and the Prisoner of Azkaban (2004) on your Android phone.</b><br>
  <sub>The original PC games, played with touch controls or a gamepad. Based on <a href="https://github.com/kroplabeskidu/flipendo">Flipendo</a>.</sub>
</p>

<p align="center">
  <a href="#what-you-need">What you need</a> ·
  <a href="#install">Install</a> ·
  <a href="#controls">Controls</a> ·
  <a href="#settings">Settings</a> ·
  <a href="#tips">Tips</a> ·
  <a href="#status">Status</a> ·
  <a href="#news-help-and-bug-reports">Help</a> ·
  <a href="https://t.me/flipendodroid">Telegram</a>
</p>

<p align="center">
  <a href="https://youtu.be/yxB7sArq9gw"><img src="images/screenshots/trailer.jpg" alt="Watch the Flipendo 1.0 trailer on YouTube" width="100%"></a><br>
  <a href="https://youtu.be/yxB7sArq9gw"><b>▶ Watch the Flipendo 1.0 trailer</b></a>
</p>

<p align="center">
  <img src="images/screenshots/grand-staircase.jpg" alt="The grand staircase in the first level" width="100%">
</p>

Play the **2001, 2002 and 2004 PC games** *Harry Potter and the Philosopher's / Sorcerer's Stone*, *Harry Potter and the
Chamber of Secrets* and *Harry Potter and the Prisoner of Azkaban* on a phone: the same levels, voices, music and
cutscenes. Nothing is remade; your own copy of a game runs on a modern open-source engine, with controls made for a touch
screen and support for gamepads. One app plays them all: pick the game on the start screen.

- **Harry Potter 1**: all levels are playable.
- **Harry Potter 2**: the whole story plays through, with saves, duels and shops (a few rough spots, see
  [Status](#status)).
- **Harry Potter 3** (*Prisoner of Azkaban*, 2004): all 34 levels run on [R3paro](https://github.com/Ihor-Ihorevych/r3paro),
  an open-source engine written in Rust that plays the game's own scripts, with the same touch controls and settings
  panel as the other two games (plus a debug menu with cheats and level select). It has its own game folder,
  **FlipendoHP3** (`System/Core.u` inside). It is new and still rough in places (see [Status](#status)).
- **PlayStation 1 versions of Harry Potter 1 and 2**: the launcher's **PS1** tab plays your own disc images (BIN/CUE,
  CHD, ISO, or Alcohol MDF/MDS) in the built-in open-source [SwanStation](https://github.com/libretro/swanstation)
  emulator, with an open BIOS included, so no Sony BIOS is needed. Pick the folder or the image file in the tab; there is an
  on-screen PS1 pad and gamepad support. New: in-game memory-card saves are not checked yet (save states work).
- **PlayStation 2 version of Harry Potter 2**: the **PS2** tab plays your own disc (ISO, BIN/CUE, or the unpacked files)
  without an emulator: the first time, the phone translates the game's code for itself, which takes some minutes, once.
  It needs the European disc (**SLES-51192**). It is new, see [Status](#status).

## What you need

- **Your own copy of the game(s)** (PC), installed on a computer: the folder with `System`, `Maps`, `Textures`, `Sounds`
  and `Music` in it. HP1 is `System/HP.exe`, HP2 is `System/Game.exe`, HP3 is `System/Core.u` and its `Maps`. The app contains no game data. The US and UK
  releases work, and other language editions usually do; if yours is not recognised, tell us in the
  [Telegram group](https://t.me/flipendodroid).
- **For the console versions**, an image of your own disc: Harry Potter 1 or 2 for PlayStation 1, or the European Harry
  Potter 2 (SLES-51192) for PlayStation 2.
- **An Android phone or tablet**: Android 10 or newer, 64-bit (almost every phone from the last few years).

## Install

1. **Download the app**: `flipendo-droid.apk` from the newest release at the top of the
   [Releases](https://github.com/Ihor-Ihorevych/flipendo-droid/releases) page (open the link on the phone, or
   download it on a computer and copy it over).
2. **Install it.** Open the APK on the phone and allow installing apps from that source when Android asks.
3. **Copy the game to the phone.** Start Flipendo once, so that its folder exists. Then connect the phone to the computer
   (file transfer mode) and copy the game folder into `Android/data/io.github.flipendo.spike/files`, under the name the app
   looks for; it finds the game there by itself and needs no storage permission:

   | Game | Folder |
   |---|---|
   | Harry Potter 1, 2, 3 (PC) | `FlipendoHP`, `FlipendoHP2`, `FlipendoHP3`, each with its own `System`, `Maps` and so on |
   | Harry Potter 1, 2 (PS1) | `FlipendoPS1/HP1`, `FlipendoPS1/HP2` |
   | Harry Potter 2 (PS2) | `FlipendoPS2/HP2` |

   Copy from a computer: on Android 11 and newer the phone's own file managers can't open that folder. **Uninstalling the app
   deletes it, with your saves**; updating keeps it.
4. **Start Flipendo** and pick the game on the start screen (the console versions are in the **PS1** and **PS2** tabs). Is the
   game somewhere else on the phone or on an SD card? Tap **Choose folder**, allow **All files access** when Android asks, and
   pick the folder you copied (or the folder it is in). Each game remembers its own folder.
5. **Pick what to play** (HP2): *New game*, or one of six save slots with the picture of the level you were in. Then
   *Play*.

If the folder you picked has no game in it, the app tells you and lets you pick another one.

## Controls

The first-time help is in the game: Settings, then **? How to play**.

### Touch

| | |
|---|---|
| **Move** | a floating stick: touch the left half of the screen and drag. Or four arrow buttons (Settings), and you can slide your finger between them |
| **Look around** | drag on the right half of the screen |
| **Flying (HP3)** | the broom, the dragon and Buckbeak steer from both halves: the stick on the left, a drag on the right |
| **Wand** | the big wand button (hold to aim, release to cast) |
| **Jump** | the jump button. In a duel (HP2, HP3) it also switches the spell |
| **Duel (HP3)** | the stick steps left and right, hold the wand button to charge and let go to cast, the character-switch button (top right) raises the shield |
| **Menus, shops** | tap what you want, your finger is the mouse |
| **Top right** | settings, save anywhere, menu (Esc) |
| **Cutscenes** | the controls hide; tap SKIP (top right) to skip (on a gamepad hold Y) |
| **Potion (HP2)** | tap the screen with two fingers at once: drinks a Wiggenweld potion |

You can move and resize the buttons: Settings, **Control layout**.

### Gamepad (Xbox layout)

Just connect it (Bluetooth or USB). While you play with it, everything on the screen hides, the buttons in the top right corner included; touch the screen to get it back.

| Button | In the game | In menus | In a spell lesson |
|---|---|---|---|
| Left stick / d-pad | walk | move between items | |
| Right stick | camera | free cursor | moves the wand |
| A | jump, skip a cutscene | select | |
| LB / LT | jump | | |
| X / RB / RT (hold) | wand | | draw |
| Y | save anywhere | | |
| B / Start (tap) | menu | back | |
| Stick click (HP2) | drink the Wiggenweld potion | | |
| View | settings | settings | settings |
| Start (hold, HP2 and HP3) | map | | |

In the settings panel the d-pad moves between options, A changes them, left / right moves a slider, B closes it.

## Settings

Open them with the gear (top right) or the View button on a gamepad. Everything is remembered.

| Setting | What it does |
|---|---|
| **? How to play** | a card with what every control does |
| **Render scale** | how sharp the picture is. Lower is faster and saves battery; higher is sharper |
| **Subtitles and HUD size** | bigger or smaller subtitles and on-screen game info |
| **Field of view** | see more of the scene around Harry (HP3 starts 20 degrees wider than the game lays the view out) |
| **FPS counter** | shows frames per second next to the buttons |
| **Movement** | floating stick or arrow buttons |
| **Auto jump** | Harry jumps across gaps by himself (on by default) |
| **Invert wand** | flips the up/down aim of the wand button while the spell is held |
| **First person** | the camera in Harry's head while he walks about (cutscenes, lessons, duels and shops keep the normal camera) |
| **Control layout** | drag the wand, jump, arrow pad and toolbar where you want them and resize them (60-180%); Reset puts them back |
| **Debug mode / Debug menu** | HP1: adds Level Select to the main menu. HP2: a menu to go to any level, set the story state or get all spells. HP3: level select and cheats |
| **Renderer** | OpenGL ES (the default for HP1 and HP2) or Vulkan (the default for HP3), also on the start screen before the game loads; each game keeps its own choice. Try the other one if the game is slow or looks wrong; from Vulkan it switches to OpenGL ES by itself if Vulkan does not start |
| **FPS limit** | 25 to 60 frames a second: lower saves battery and keeps the phone cooler |
| **Language** | HP3: follows the launcher's language. Menus and loading tips come in English, Russian, Ukrainian, Belarusian, Georgian, Latvian, Slovenian, German, French, Spanish, Portuguese and Simplified Chinese; voices and subtitles are English or Russian, as the game folder has them. HP1: English or Russian text; *Добавить озвучку из папки…* adds a dubbing from its Sounds folder (such as the Russian voices) |
| **Movement mod** | HP1: AdamJD's mod for better movement, camera and climbing: tap *Choose file* and pick its zip (download it from the mod's page), then switch it on or off here |
| **Play HP1 / Play HP2** | in the header: restarts straight into the other game (tap twice; unsaved progress is lost) |
| **Telegram** | opens the group |

## Tips

- **Save anywhere** with the book button (or Y on a gamepad). The save goes into your current slot and shows on the start
  screen (HP2: in the slot list).
- **Spell lessons**: trace the glowing symbol with your finger (or the right stick while holding RT). The drawing is judged
  more gently than on the PC: what counts is that you went over the whole symbol, not how neat the line is.
- **Slow phone?** Lower the render scale in Settings, 40-50% runs smoothly on most phones.
- **Leaving the app** and coming back keeps your game running. If Android closes it in the background, you continue from
  your last save.

## Status

**Harry Potter 1**: every level can be played through, with menus, cutscenes, saving and loading, spell lessons, music and
voices.

**Harry Potter 2**: the whole story plays through, start to end, with saves (six slots), shops, duels, Russian text, subtitles and
gamepad support. Known rough spots: the light of Lumos is not exactly on the wand's tip, some translucent walls look red,
and things the game spawns (jelly beans) do not always follow Harry to the next level. Report what you find.

**Harry Potter 3**: every level loads and plays, with its spells, puzzles, creatures, cutscenes (a skip button hides
them) and music. Rough spots: there is no video, some menus lack widgets, and a few creatures and puzzles still need
polishing. While you steer a rabbit or a dragon, an exit button ends it (the game's Enter key). It runs at 60 fps or more on a POCO F6. Report what you find.

**New in 1.0.5**: Simplified Chinese (简体中文), for the launcher and all three games (our own translation; tell us where it reads wrong).

**New in 1.0.4**: walking between the Entrance Hall, the Grand Staircase and the Grounds in Harry Potter 2 has no fade and hardly any wait, because the next place loads while you walk up to its door; tapping the screen no longer casts by accident, only the wand button does; in Harry Potter 3 the broom, the dragon and Buckbeak steer with the left stick too.

**New in 1.0.3**: PS1 discs are checked before they start (an `.mdf` works without its `.mds`, a `.cue` finds a renamed `.bin`, and a copy that cannot work says why); Harry Potter 2 is found without its `Game.exe`; the PS2 game falls back to OpenGL ES and says that it is starting; the Play button is no longer stuck on "Add game files".

**New in 1.0.2**: French, for the launcher and all three games (our own translation; tell us where it reads wrong).

**New in 1.0.1 (Harry Potter 3)**

- **A duelling club in the castle grounds.** A rival waits by the wall of the courtyard (the Grounds hub): walk up and tap
  **TALK**. It is the wizard duel of Harry Potter 2, with HP3's spells: Rictusempra hurts, Glacius freezes, Depulso is the
  shield that sends a spell back. Five rivals on a ladder, from Neville to the champion, each first win pays jelly beans,
  cauldron cakes and pumpkin pasties, and your rank is kept with your saves. Or take on **two or three at once** for beans.
- Characters stand on the floor (their shoes were in it).
- Fades to black are black (they went through green).
- Arriving in the grounds for the first time, Neville runs ahead as he should and Harry is walked in.
- The main menu has no Quidditch button any more (it is still in the game's own menus).
- With a gamepad the whole touch overlay hides, the buttons in the top right corner too.

Not yet: the controls page of the game's own Options shows empty rows (the keys can't be changed on a phone anyway).

**Harry Potter 2 (PlayStation 2)**: new, so expect rough spots. It ran at its full speed, 50 fps, in our test on a POCO X6 Pro;
slower phones may not keep up. Lower the resolution in the PS2 settings if yours doesn't. Tell us how it runs on your phone.

### Tested phones

| Phone | |
|---|---|
| Xiaomi POCO X6 Pro | runs at about 60 fps |
| Redmi Note 13 Pro | works |
| Redmi 13C | works |
| Samsung Galaxy S23, S25 | works |

Tried it on another phone? Tell us in the [Telegram group](https://t.me/flipendodroid), whether it works or not.

## News, help and bug reports

New versions are on the [Releases](https://github.com/Ihor-Ihorevych/flipendo-droid/releases) page; news and help are in the
**Telegram group: [t.me/flipendodroid](https://t.me/flipendodroid)**. The app looks for new versions by itself: when one is out,
the **Updates** chip at the top of the start screen turns gold, and a tap downloads and installs it (switch the automatic look off
there if you like). Or install the new APK over the old one by hand: your saves and settings stay.

**Something broke?** Hold the menu button (top right) for a second and a half: the app makes a report and lets you send it
with any app (Telegram, mail...). If the game crashed, the report is offered by itself the next time you start it. Post it
in the group with a few words about what happened.

## Build it yourself

Players don't need this: the [Releases](https://github.com/Ihor-Ihorevych/flipendo-droid/releases) page has the APK.
For developers: on Windows with Git Bash, JDK 21 and the Android SDK (platform 35, build-tools 35.0.0, NDK 27.2.12479018,
CMake 3.22.1). Harry Potter 3's engine, [R3paro](https://github.com/Ihor-Ihorevych/r3paro), is built with cargo (rustup
target `aarch64-linux-android`) from a checkout next to this one (`../hp3-engine`, or `--hp3-rust <folder>`) and packed into
the APK as `libhp3app.so`; without it the APK has no HP3 and the launcher hides its cover.

```sh
git clone --recursive https://github.com/Ihor-Ihorevych/flipendo-droid
git clone https://github.com/Ihor-Ihorevych/r3paro hp3-engine   # Harry Potter 3's engine, next to it
rustup target add aarch64-linux-android
cd flipendo-droid
android/build-apk.sh                # android/dist/flipendo-droid.apk
adb install -r android/dist/flipendo-droid.apk   # or: android/build-apk.sh --install
```

The version is the one line in `android/VERSION`. A release is a pushed tag `android-v<version>`: GitHub Actions then builds
the APK from both repositories (R3paro's default branch) and publishes it, and the app offers it as an update
(**Updates** on the start screen). `adb install -r` over an installed copy keeps the saves and the game folders.

How the port works, what it changes and every build option: [docs/android.md](docs/android.md); the options are also
listed at the top of `android/build-apk.sh`.

## About

This is the Android port of [Flipendo](https://github.com/kroplabeskidu/flipendo), which plays the games on a PC (widescreen,
modern renderers, mods) on top of [SurrealEngine](https://github.com/dpjudas/SurrealEngine), an open-source
reimplementation of Unreal Engine 1. Improvements to the games themselves come from Flipendo and are merged in regularly.
Harry Potter 3 runs on [R3paro](https://github.com/Ihor-Ihorevych/r3paro), a separate engine written in Rust, and the PS1
versions on the [SwanStation](https://github.com/libretro/swanstation) emulator. The PS2 version is translated for the phone by
[ps2-native-recomp](https://github.com/exoteric33/ps2-native-recomp). Flipendo itself (HP1 and HP2 on a PC) builds like this:

```sh
git clone --recursive https://github.com/kroplabeskidu/flipendo
cd flipendo
bash tools/apply_patches.sh
cmake -S src/engine -B build-linux -G Ninja -DCMAKE_BUILD_TYPE=Release
cmake --build build-linux --target SurrealEngine
build-linux/SurrealEngine ~/Games/HarryPotter
```

### Launch options

| Option | What it does |
|---|---|
| `--skip-splash` | skip the logo screens (already the default; this one works with `--vanilla` too, like `--mod=splash-skip`) |
| `--skip-intro` | New Game goes straight to the first level (same as `--mod=intro-skip`) |
| `--vanilla` | turn off every extra the original doesn't have |
| `--no-mod=<id,...>`, `--mod=<id,...>` | turn single extras off or on, e.g. `--no-mod=improved-movement` or `--vanilla --mod=fast-forward` |
| `--list-mods` | list the extras with their ids and whether they are on |
| `--logfile=flipendo.log` | write a log file (attach it to bug reports) |

## Donate

Flipendo is free and always will be. If you'd like to support the work, crypto donations are welcome:

| Coin | Address |
|---|---|
| BTC (SegWit) | `bc1qke3zv2s8enm70qy4vws33zm6vldux4c3jc3k3r` |
| XMR | `41mdy9DgDSTVZ6idttunmRCv5pggWMMzbYY4dDCP2YHVAswRPeWQXsLRanoXwoiUUfC5Zm8svzRZi8hrwww7y3q9K9cWB1d` |
| LTC | `ltc1q2pzx25jmlx33zlrsznsnsqq50l2alf4xjhgtc3` |

## Extras and mods

Most are for Philosopher's Stone (HP1); the Games column says which also work in Chamber of Secrets (HP2), whose own
cutscene skip (Enter) is part of the original game. The faithful port and the additions are kept apart: an extra never
changes how the game plays unless it is switched on, and `--vanilla` switches all of them off. `--no-mod=<id>` switches
one off, `--mod=<id>` one on (ids below, or `--list-mods`).

| Extra | Id | Games | Default | What it does |
|---|---|---|---|---|
| Cutscene skip | `cutscene-skip` | HP1 | on | "Press Space to skip" during cutscenes |
| Storybook skip | `storybook-skip` | HP1 | on | "Press Space to skip" in storybooks (New Game intro, chapter interludes) |
| Fast forward | `fast-forward` | HP1, HP2 | on | hold Shift to play 2.5x as fast |
| Discord status | `discord` | HP1 | on | friends on Discord see which level you're in and Gryffindor's house points |
| 60 FPS cap | `frame-limit` | HP1, HP2 | on | the game runs at most 60 frames a second, as the original was played (some of its movement goes wrong at high frame rates); `--fps=<n>` for another limit, `--fps=0` for none |
| Improved movement | `improved-movement` | HP1 | on | HP2's controls: Left / Right strafe and the mouse turns (in the air too), Harry keeps moving while you hold a spell (the mouse aims it; he can jump with it or start one in the air, and climbs again once it is cast), the mouse looks up and down while you move, a ledge caught mid-jump is climbed at once, and AdamJD's smaller tweaks (even diagonal air control, softer blends, spells that hit a creature at once from up close). Saves work with it on or off |
| Map fixes | `path-fixes` | HP1 | on | fixes broken paths in the original maps (Peeves now flies off after the Lev_Tut3b duel instead of drifting through the walls) |
| Texture packs | `texture-overrides` | HP1, HP2 | on | `.dds` files in `Textures/<package>/<group>/<name>.dds` replace the game's textures: the layout of the DirectX 11 renderer's texture packs, such as the ESRGAN Upscale Pack (unpack it into the game folder) |
| Splash skip | `splash-skip` | HP1, HP2 | on | no logo screens at start: HP1 opens on the main menu, HP2 on its start menu |
| Intro skip | `intro-skip` | HP1 | off | New Game goes straight to the first level |

More is coming (an in-game page to switch these, more extras): see the [roadmap](ROADMAP.md#extras-for-hp1-srchp1mods),
and [docs/modding.md](docs/modding.md) to write a mod today.

## Community

- **Bugs and ideas**: open an issue. Include your game version, what you did, and the log (`--logfile=...`).
- **Help out**: playtesting, modding, C++. Most of it needs no programming:
  [CONTRIBUTING.md](CONTRIBUTING.md). Reverse engineering isn't open to outside help.

## Legal

Flipendo's own code is open source under the [GNU General Public License, version 3](LICENSE); SurrealEngine is under the
zlib licence. This is an independent fan project, **not affiliated with or endorsed by SurrealEngine, EA, Warner Bros. or
KnowWonder**; please report problems here, not to SurrealEngine. It contains no Epic, EA or KnowWonder code or data.

Harry Potter is a trademark of Warner Bros. Entertainment. The game data is copyright EA / KnowWonder and is not included:
you need your own copy of the games.
