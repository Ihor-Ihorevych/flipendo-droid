#!/usr/bin/env bash
# Builds the browser version into build-web/ and packs the engine's resources (needs the Emscripten SDK: EMSDK=<dir>, else ~/emsdk, or
# emcc already on PATH; CMake, Ninja, a JDK for `jar`). The engine submodule must carry the patches (tools/apply_patches.sh, then
# `git -C src/engine apply ../../web/engine-web.patch`).
#   web/build.sh [extra cmake options, e.g. -DWEB_PROFILE=ON]
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
cd "$ROOT"
if ! command -v emcc >/dev/null 2>&1; then
	source "${EMSDK:-$HOME/emsdk}/emsdk_env.sh" >/dev/null 2>&1 || true
fi
# SDL3, the same release the Android build uses
if [ ! -d android/deps/SDL ]; then
	mkdir -p android/deps
	git clone --depth 1 --branch release-3.2.20 https://github.com/libsdl-org/SDL android/deps/SDL
fi
emcmake cmake -S web -B build-web -G Ninja -DCMAKE_BUILD_TYPE=Release "$@"
cmake --build build-web --target flipendo
# the engine's resources (the widgets read SurrealEngine.pk3 from the exe folder; the Android build packs it the same way)
jar --create --no-manifest --file build-web/SurrealEngine.pk3 -C src/engine/Resources .
mkdir -p build-web/fonts && cp src/engine/Resources/noto/NotoSans-Regular.ttf build-web/fonts/
