# Browser build (WebAssembly + WebGL2)

Status 2026-11-28: **first-frame spike for HP2, passed**: the engine boots in a browser, creates a WebGL2 (ES 3.0) context, runs HP2's
scripts, starts a new game (the opening in Harry's room, Dobby's cutscene) and opens the in-game menu on Escape (verified by screenshots in
headless Edge; keyboard works, the mouse look has not been tried with a real mouse). It is a spike, not a product: no sound, no zip loading, no
touch controls, and it is wasm64 only (Chrome 133+, Firefox 134+; no Safari yet). Plan: the "Browser build" stages (Stage 4+, M0-M8) of the
Sound/Text and web plan.

## The launcher page (`web/index.html`)

A launcher for the three games: a list of games on the left, a full-bleed scene on the right that changes with the selection (a candlelit
castle for the Philosopher's Stone, a pillared chamber and serpent for the Chamber of Secrets, a clock tower under the moon for the
Prisoner of Azkaban; the page takes the light of the selected one), and Play, Choose game folder, Options and Controls.

- **Game folders and zips:** Choose game folder uses the File System Access API where the browser has it (Chrome and Edge on a computer): the
  folder is remembered in IndexedDB and the browser asks permission once per visit. Choose a zip file works everywhere (a phone has no folder
  picker): the zip's table of contents is read from its end and each file is read and inflated (the browser's `DecompressionStream`) only as it
  is written into the engine's in-memory filesystem, so a 300 MB zip is never held whole; stored and deflated entries, zip64, a wrapper folder
  inside the zip are handled. The page tells the game from the contents (`System/Game.exe` is the Chamber of Secrets, `System/HP.exe` the
  Philosopher's Stone); the Prisoner of Azkaban by its script packages (`System/Core.u`, `Engine.u`, `HGame.u`) together with its `Animations`/`StaticMeshes` folders and takes the parent of a game folder too. Nothing is uploaded. `Support`, `Help` and `Save` folders are skipped. The engines look for `System/HP.exe`, `System/Game.exe`, `Maps` and the other folders by exact name (the in-memory file system is case sensitive) while installs come in any case, so the page writes those well-known names the way the engines spell them (`canonicalPath` in `web/index.html`); a fully lowercase install of each game was tried. Files the engines never read are left out so they do not use up memory: nested zips, APKs, `.7z`/`.rar`, batch files, logs, and anything in a hidden (dot) folder (a 1.9 GB zip of an HP1 folder that also held a texture pack and APKs loads 389 MB). A zip entry this page cannot read (password, Deflate64/LZMA) only fails if the game needs that file, and the message names it. When a folder is not recognised, the message lists what the top of the file list holds.
- **Games:** the Chamber of Secrets plays (new game, cutscenes, in-game menu); the Philosopher's Stone plays too (title menu, slot page, the storybook
  intro were seen, the first click on the title screen only wakes the menu: HP1 switches the window from 640x480 to 800x600 on the first input);
  the Prisoner of Azkaban plays too, on its own Rust engine (r3paro, a separate repository; see below): menus, new game, the intro, walking the
  Hogwarts Express with the touch controls were seen, with sound, at about 80 fps on a desktop GPU (not tried yet: Quidditch, later levels, a real phone).
- **Dev server:** with `web/serve.py --data hp1=<folder> --data hp2=<folder> --data hp3=<folder>` a Use dev server files button starts that game's
  folder without a picker (`?autoplay=1&game=hp2` starts it at once; `?noreload=1` keeps the page and `/game/flipendo.log` after an exit).
- **In the game:** F9 or the gear opens the options (idling the game meanwhile); Back to launcher reloads the page. The game's own Exit, a
  failure or an engine abort also reload it, with a message. The canvas fits the window at 4:3.
- **Touch controls (phones):** the Android app's overlay, ported (`FlipendoActivity.Overlay`; the page's `touch` controller in `web/index.html`). Shown when the main pointer is
  coarse (or touch with no mouse; Options > Touch controls: automatic, always, off), over the game, in every state: in a menu only the toolbar (⚙ Menu) shows and the
  finger is the mouse (SDL turns touches into mouse events); in a cutscene the toolbar with SKIP; in play the whole set. Layout: the same formulas as Android
  (`u = min(width, height)`, margin 0.05u, toolbar of ⚙ / Save-or-Skip / Menu at the top right, CAST bottom right with JUMP beside it, safe areas through `env()`).
  - Buttons: CAST (left mouse, held; also the wand stick: the finger's offset from where CAST was touched turns the camera, 24 counts per 16 ms at full tilt, dead zone 0.12,
    HP2 flipped, off the broom CAST holds the button, on it nothing), JUMP (right mouse, held; on a broom a toggle; HP3 creature: also Enter), MENU (Esc), ⚙ (this page's
    Options), SAVE (HP1/HP2: the game's save call, `flipendo_request_save`; HP3: C, the character switch), SKIP (**Space in HP1/HP2, Enter in HP3**: only in a
    cutscene, in SAVE's place), EXIT (Enter, HP3 while steering a creature), TALK (E, HP3 next to the Quidditch captain), CARPE (HP3 while Ron: `cheat spellswitch`).
  - Movement: a floating stick on the left half, digital 8-way (dead zone 0.04u, starts after 0.03u of travel), W A S D (HP3: the arrow keys while it flies, and how far it is pushed, `flipendo_set_stick`); or arrow
    buttons (Options > Touch movement). Look: a drag on the right half, 1.5 x camera sensitivity per physical pixel. A tap on the game casts
    nothing (only CAST does); in HP2 a two-finger tap drinks the potion (Q). In HP1's spell lessons a finger draws the symbol (`flipendo_set_touch`: the engine puts the wand under it; bigger
    template and gentle scoring while touch is on, `flipendo_set_touch_play`).
  - What the engines tell the page (Android: JNI getters): `flipendo_state()` polled every 150 ms: C++ (`web/touch_state.cpp`, set by `HP1::TickLessonTouch`, `HP2::TickTouch`)
    bits cutscene, lesson drawing, broom, vendor offer; Rust (`hp3app::web_state`) bits menu, cutscene, creature, flying, Buckbeak, broom (a Quidditch match), captain near,
    Ron, Carpe selected; `flipendo_command` runs a game command (Carpe). The page's pointer lock flag still says "menu or play".
  - Menus: the finger is the mouse, as on Android: the page moves the cursor to the finger, presses 60 ms later and lets go 40-140 ms after the lift (the games read the
    cursor once a frame; a tap that moves and presses at once is missed by HP1's menus).
  - Three bugs behind "touch does nothing in HP1": (1) the games' ini says `StartupFullscreen=True`: SDL then resizes the canvas to the whole screen, which on a phone left the
    picture squeezed and the taps off; the page now writes `StartupFullscreen=False` at start (the browser's own fullscreen is separate and still used); (2) the canvas box
    is sized from the engine's own picture shape (`fitCanvas`), not a fixed 4:3; (3) `SDL3DisplayWindow::GetMousePos` divided SDL's mouse position by the display scale, which
    the engine then multiplies by the same scale: on a screen with pixel density 2 or 3 every click landed at 1/density of its place (web/engine-web.patch).
  - Options (Options panel): touch movement (stick / arrows), camera and wand sensitivity, invert the wand stick, no cutscene skip button.
  - Not ported: the layout editor (moving and scaling the groups), the on-overlay settings card, the gamepad, holding MENU for logs.
  - Tested with Chrome's touch emulation (HP2 and HP3: Skip, stick, Cast, Jump, look) and Firefox 161 with touch input (Skip, Jump, look); not on a real phone
    and not the HP1 lessons, broom or vendor offers.
- **Hosting:** `web/package.sh` assembles a static site (`dist-web/`: the page, `flipendo.js`/`.wasm`, resources, one font; no game data). The build
  has no threads and needs no special response headers, so any static host works. `.github/workflows/web.yml` builds it and publishes it to GitHub
  Pages on a pushed `web-*` tag or a manual run (set Settings > Pages > Source to GitHub Actions once); `dist-web/_headers` serves Cloudflare Pages
  or Netlify (both free); a plain `python -m http.server` in `dist-web/` works locally.
- **The Prisoner of Azkaban (r3paro, the Rust engine).** Built from the r3paro repository (`apps/hp3-web/build.sh --release` there; the Emscripten SDK, rustup's
  `wasm32-unknown-emscripten` target, CMake and Ninja; SDL3 is built from the source in the cargo registry, nothing is downloaded) into `hp3web.js` and
  `hp3web.wasm` (9 MB), which `web/package.sh` adds to the site when it finds them (`HP3_WEB=<build folder>`); a site without them keeps that game
  switched off. Same page, same file loading (folder, zip, dev server), same touch overlay. What differs from the C++ games:
  - one thread: the frame presenter runs inline, the audio decoder decodes one sound or song a frame, the baked ambient occlusion is off (as on Android)
    and the world waits for the browser with `emscripten_sleep` (JSPI), which also paces the frame limit (whole milliseconds, so 100 fps measures ~90);
  - wgpu draws through its GL backend on WebGL2; the surface has no sRGB format, so the frames are rendered sRGB and the presenter's last pass encodes them;
  - the page owns the pointer lock (the game sets `window.flipendoWantLock` and gets the movement back as `flipendo_raw_mouse`), the frame limit
    slider calls the exported `flipendo_set_fps_limit`, the game's environment variables come from `/hp3.env` (the page writes it; `?env=A=1,B=2` adds some);
  - no system fonts: the page gives the engine Noto Sans (`/fonts/NotoSans-Regular.ttf`) for the Cyrillic and other native-font languages;
  - memory: the game folder (about 800 MB) lives in the engine's in-memory filesystem next to a 768 MB wasm heap, so it wants a computer with a few GB free; a phone
    will probably not manage. Saves and settings are kept like the other games' (below).
  - the build links through `apps/hp3-web/emcc-link` (it skips the Android cdylib, which cannot link here) and `.cargo/config.toml` holds the link flags.
- **Saves:** the engines write saves, settings and caches into their in-memory game folder. After the game files are loaded the page records the folder; every 5 seconds
  and when the page is hidden it copies whatever is new or changed (not logs) to IndexedDB (`flipendo-saves`, one entry per file under `<game>/<path>`), and at the next
  start puts those files back over the game's own (`saveSync`, `restoreSaves`, `persistSaves`). Tested: a file written in one visit is back in the next. Saves live in
  this browser only; clearing the site's data or a private window loses them.
- **Lazy game files (2026-12-15, phone memory):** the page no longer copies the whole game folder into the in-memory file system. Files over 64 KB (not settings/text) are created as
  names and sizes only (`node.lazy`); the engine's `open()` (`__syscall_openat`, replaced in `instantiateWasm` by a `WebAssembly.Suspending` wrapper: `lazyWrap`) first reads the
  file from the folder, zip or dev server (`lazyLoad`) while the engine waits (JSPI), and files nobody has open are let go again, least recently opened first, when the held
  bytes pass a budget (`lazyEvict`; 160 MB on a touch device, 768 MB otherwise; `?lazymb=N`; `?lazy=0` is the old copy-everything start; `?lazydebug=1` logs each open and read).
  Effects (headless Edge, desktop GPU): HP3 starts in 3 s instead of copying 806 MB for a minute, reaches the Hogwarts Express level at 81 fps with the 160 MB budget; the first scene
  reads 344 MB of 806 (HP2 236 of 472, HP1 91 of 388). Showing the fps (Options) also shows the held MB and the reads/evictions. What still sits in memory: the engine's own copy of
  each package it maps (HP3's `memmap2` becomes a copy into the wasm heap on Emscripten, kept for the run), so the heap, not the file system, is now the floor.
  Measured with HP3's initial heap lowered from 768 to 256 MB (`.cargo/config.toml` in r3paro; growth is on): by the first playable level (the train) the heap had grown to 804 MB.
  The packages opened by then total 419 MB (`alldialog.rus_uax` 140, `HPCharacters_32.ukx` 55, `soundeffects.uax` 47, textures ...). Next step if a phone still runs out: a package
  reader that preads on demand instead of mapping (the audio packages alone, 187 MB, are only read by range in `hp3-world/src/audio.rs`). Zip entries are inflated into one
  preallocated buffer (a 259 MB zip of HP1 tested: deflated entries read lazily).
- **Picture size and HP1 walking (2026-12-15, from a phone report):** (1) the engine multiplied its window size by the display scale and SDL then applied the pixel density again
  (`SetClientFrame` x `SDL_WINDOW_HIGH_PIXEL_DENSITY`): 640x480 on a density-2 phone became a 2560x1920 canvas, on density 3 a 5760x4320 one (past what a phone draws: the "strange
  stretch"). The browser build now has no high-density flag and a display scale of 1 (`sdl3_display_window.cpp`, in `engine-web.patch`), so the canvas is exactly the pixels asked. (2) HP2's ini
  opens its window 102x480 (`WindowedViewportX=102`): a vertical strip. (3) The page now chooses the size, `wantedSize()` in `web/index.html`: the screen's shape (aspect 1.25-2.4), at most 720
  lines on a touch device and 1080 otherwise, and calls the new export `flipendo_set_resolution(w, h)` (`web/web_main.cpp`; the engine's viewport follows the window each frame) at the first
  frame (the game is shown 350 ms later so the wrong first frame is not seen) and whenever the wanted size changes (rotation, fullscreen, a resized window; every 300 ms once it has stopped
  changing). Options > Picture shape: fill the screen (default) or 4:3. `?res=1280x600` forces a size. HP1's menus draw their own 4:3 picture in the middle of the wide canvas, as on Android. (4) HP1
  binds only the arrow keys (`DefUser.ini`: W A S D empty), so the stick, which sent W A S D, did nothing in HP1: it sends the arrow keys there now (HP2 keeps W A S D, HP3 W A S D / arrows
  while flying). (5) A storybook (HP1's New Game intro) now counts as a cutscene for the overlay, so SKIP shows (`HP1::Mods::StorybookActive`); a phone has no Space key. `?args=--level=Lev2_HogFront`
  passes engine arguments (testing). Tested in headless Edge with phone emulation (900x420 @2): HP1 and HP2 fill the screen, Harry walks in HP1.
- **Saves, export and import (2026-12-15):** the copy to IndexedDB now runs every 3 s, on `pagehide`/`freeze`/hidden, right after the touch SAVE button and when leaving to the launcher; a "Game saved in this browser" toast shows when a file under `Save/` was kept; `navigator.storage.persist()` is asked at Play. Options > Saved games: Export writes one `.flsv` file per game (magic `FLSV1\0`, game id, then path and bytes of each file, little-endian u32 lengths), Import (launcher only, before a game starts) puts the files back into IndexedDB. Round trip tested in headless Edge. Safari clears a site's data after 7 days without a visit unless the page is on the Home Screen: export is the safety net.
- **Controls stay in the game (2026-12-15):** while a game runs: `touch-action: none` and `overscroll-behavior: none` (no pull-to-refresh), no text selection or long-press menu, `touchmove`/`gesture*`/double-click/ctrl+wheel/browser zoom keys prevented (iOS ignores `user-scalable=no`), Space/arrows/Tab/Backspace never scroll the page, a `beforeunload` confirm (not on the page's own reloads), the Back button or edge swipe opens the options instead of leaving (a history entry is kept in front), Keyboard Lock for Esc/WASD/Tab in fullscreen on a computer, and a "click the game to capture the mouse again" hint when the pointer lock is lost. Web manifest (`manifest.webmanifest`, fullscreen, landscape) and the iOS meta tags let a phone add the page to the Home Screen and play without the browser bars (the only way to full screen on an iPhone). Tested in headless Edge with touch emulation; not on a real phone.
- **iOS (2026-12-15, from WebKit's release notes; not tested on a device):** Safari 27.0 ships JSPI, 27.3 ships Memory64. So HP3 (wasm32 + JSPI) can run on iOS 27+, and HP1/HP2 (wasm64) on 27.3+; older iOS needs an Asyncify/wasm32 build (not done). Memory is the open problem on iPhone: the game folder lives in memory next to the heap, and WebKit reports show only a few hundred MB reliably available to a page.
- **Browsers:** the C++ games need 64-bit WebAssembly memory and all three need JSPI, so the page checks (`browserProblem`) before it loads anything. Chrome/Edge 137+ and
  Firefox 139+ (tried: 161) have both. Safari, and so every browser on an iPhone or iPad, lacks them as far as I know: the zip picker works there (Files app), but the page says
  the games cannot run instead of failing late; `?force=1` skips the check. A phone also needs memory: a game folder is written into memory file by file and a failure
  names the file and how much was loaded.
- Not done: the Text/Sound pack choice of the Android launcher, HP3 on phones (memory), real-phone testing.

## Build and run

Needs the Emscripten SDK (the spike used emsdk 7.0.1 from `~/emsdk`), CMake, Ninja, a JDK (`jar` packs `SurrealEngine.pk3`).

```
web/build.sh                                  # wasm64, build-web/ (needs the engine patches, see below)
web/package.sh                                # dist-web/, the static site
python web/serve.py --port 8080 --data hp2=<HP2 folder>     # then open http://127.0.0.1:8080/
```

`web/serve.py` serves `build-web/` (and `web/index.html`) and, with `--data`, a game folder under `/data/` for the launcher's dev button. Put a TTF at `build-web/fonts/NotoSans-Regular.ttf` (the widgets read it). A
fresh checkout needs the engine patch first: `git -C src/engine apply ../../web/engine-web.patch` (after `tools/apply_patches.sh`).

Debugging: `-DWEB_DEBUG_GL=ON` links with per-call GL error checks; `serve.py --gltrace` (with `web/tools/gltrace.js`) reports the first
failing WebGL calls, with the framebuffer state at a failing `clear`; `node web/tools/cdp-run.mjs` runs the page in headless Edge over the
DevTools protocol (console of the page and its workers, `--click`, `--shots`, `--eval`, `--out`).

## How it runs

The game runs on the **page's main thread**: SDL's SwapWindow yields to the browser each frame (JSPI, `-sJSPI`), so the engine's blocking
`while` loop never freezes the page, the canvas is an ordinary one, and no threads or cross-origin isolation headers are needed (so any
static host will do). The first design, the game in a worker (`PROXY_TO_PTHREAD`) drawing to an OffscreenCanvas, was dropped: with it the
engine ran and its frames were committed, but nothing ever appeared on the canvas.

## What changed in the engine

`src/engine/` is a submodule, so its changes are `web/engine-web.patch` (on top of the other patches; fold into their owners in `routes.txt`
when refreshing): Emscripten branches in the two CMake files, the GL render device's ES 3.0 paths taken for `__EMSCRIPTEN__` as for Android,
no HP2 front end, a silent audio device, `/` as the executable folder, no `MAP_UNSYNCHRONIZED` buffer mapping, and the scene framebuffer's
`glClear` split per buffer (WebGL2 refuses a plain `glClear` while the integer hit buffer, `R32UI`, is a draw buffer). Flipendo's own
`src/knowwonder/KWNativeFont.cpp` skips fontconfig. The rest is in `web/`: `CMakeLists.txt`, `web_main.cpp`, `gl_stubs.cpp` (two ES 3.1/3.2
functions WebGL2 lacks), `resourcedata_web.cpp`, `compat.h` (headers libc++ doesn't pull in by itself, force-included).

## Known state and next steps

- **wasm32 does not work, wasm64 does.** On wasm32 script strings come out empty (`DynamicLoadObject: could not load ''`, then `Package.NewObject
  called with a null objclass`): the engine assumes 64-bit pointers somewhere (property layout or similar). Finding that would bring Safari
  and phones' older browsers back.
- **Speed (2026-11-28).** Measured with `web/tools/cdp-run.mjs --profile` on an RTX 4050 (Edge): the first build ran a cutscene scene at 48 fps,
  46% of it in `getError` (the engine calls `glGetError` after many operations and each call is a synchronous round trip to the GPU process:
  `glGetError()` is now a no-op in `GLESCompat.h`), then 15% in the emulated `glMapBufferRange` (it re-uploads the whole mapped range at every
  unmap: the browser build uses the engine's in-memory vertex/index path, `ShadowBuffersOnly`), 18% in the frame limiter's `nanosleep`
  (a busy wait in the browser: `FrameLimit.cpp` now sleeps through `emscripten_sleep` and spins only the last 2 ms), and the loop's
  once-per-frame yield (`setTimeout(0)` is clamped to 4 ms, which capped the game near 100 fps: the page swaps zero-delay timeouts for
  MessageChannel tasks). With the limit raised, 30/60/240 gave 30/60/~220 fps in that scene (the slider now stops at 100). Firefox was not measured (it was slow with the first build).
- **Settings panel** (`web/index.html`, the gear or F9, kept in `localStorage`): Max FPS 30-100 (default 100; applies through the exported
  `flipendo_set_fps_limit`; the start value goes in through `/fps.txt`, which `web_main.cpp` turns into `--fps=`), Show FPS, Language
  (`usa`/`int`/`rus`, at the next load), Fullscreen, and before Play the start choice (new game or saved slot). URL parameters `fps`, `lang`,
  `start`, `slot`, `showFps` override them. Above ~120 fps the original's per-frame movement misbehaves (docs/re/hp1/original_bugs.md);
  the Android limit stops at 120 and holds cutscenes at 60, the browser's does not yet.
- **Mouse lock and look:** the engine locks and unlocks the cursor every frame, and the browser only grants pointer lock inside a click or key
  press, so the engine's wish is a flag (`window.flipendoWantLock`) and the page takes the lock again at every click or key press while it is
  wanted (and not while the panel is open). While the pointer is locked the page sends the movement to the engine itself
  (`flipendo_raw_mouse` in `web_main.cpp`, whole pixels, a lock's first huge jump clipped) and `SDL3DisplayWindow::OnMouseMotion` ignores SDL's
  motion: SDL adds locked movement up into a position, and once that leaves the window `SDL_MousePositionInWindow` fails, the mouse
  "leaves" the window and SDL delivers no more motion at all (the "mouse stops working after a while, Esc fixes it for a bit" bug).
- **Audio limiter and debug tap:** every audio context's `destination` is a master limiter (DynamicsCompressor, -2 dB, ratio 20) in
  `web/index.html`, standing in for OpenAL Soft's output limiter the engine asks for on desktop. `?audiotap=1` adds a measuring node in front
  of it (`window.flipendoAudioStats`: peak, samples at full scale, jumps between samples, silent stretches); in the Dobby cutscene it showed
  a continuous stream with peaks 0.4-0.7, no clipping.
- **Casting while running:** `SDL3DisplayWindow::GetKeyState` answers for the mouse buttons in the browser build (it only read the keyboard);
  HP2's `harry.PlayerInput` lets Harry move while casting only when a mouse button is held. Android keeps its touch workaround in `HP2Natives.cpp`.
- **Panel idle:** while the settings panel is open the engine runs at 15 fps (a running scene keeps the page's one thread busy and the
  panel's slider answers the mouse late); the chosen Max FPS (30-100, default 100) applies when the panel closes. The game's own options
  sliders (Mouse Speed...) are a different case, not reproduced: with scripted input the Mouse Speed slider moves and logs its value.
- **Not done:** the zip loader and persistence (OPFS), the touch overlay, the host page, hosting and CI, HP1, the menu/input check beyond the
  first scene, performance (the whole 474 MB HP2 folder is held in memory), gating the Vulkan code out (the wasm is 9 MB with it).
- The page starts the engine on a click (the engine locks the cursor; Chrome logs `not granted` / `Fullscreen request denied` for refused
  requests, harmless).
