#!/usr/bin/env bash
# Assembles the static site (a folder any static host can serve) from build-web/ (web/build.sh): the launcher page, the engine
# (flipendo.js, flipendo.wasm), its resources and one font. No game data and no server code: players bring their own game files.
# The build needs no special response headers (no threads), so GitHub Pages, Cloudflare Pages or plain object storage all work.
#   web/package.sh [output folder, default dist-web]
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
OUT="${1:-$ROOT/dist-web}"
BUILD="$ROOT/build-web"
for f in flipendo.js flipendo.wasm SurrealEngine.pk3 fonts/NotoSans-Regular.ttf; do
	[ -f "$BUILD/$f" ] || { echo "missing $BUILD/$f: run web/build.sh first" >&2; exit 1; }
done
rm -rf "$OUT"
mkdir -p "$OUT/fonts"
cp "$ROOT/web/index.html" "$ROOT/web/manifest.webmanifest" "$ROOT/web/icon-180.png" "$ROOT/web/icon-192.png" "$ROOT/web/icon-512.png" "$OUT/"
cp "$BUILD/flipendo.js" "$BUILD/flipendo.wasm" "$BUILD/SurrealEngine.pk3" "$OUT/"
cp "$BUILD/fonts/NotoSans-Regular.ttf" "$OUT/fonts/"
# The Prisoner of Azkaban's engine (the Rust project r3paro, apps/hp3-web/build.sh --release there) when it has been built: without it the page keeps
# that game switched off. HP3_WEB names its build folder.
HP3_WEB="${HP3_WEB:-$ROOT/../hp3-engine/target/wasm32-unknown-emscripten/release}"
if [ -f "$HP3_WEB/hp3web.wasm" ] && [ -f "$HP3_WEB/hp3web.js" ]; then
	cp "$HP3_WEB/hp3web.js" "$HP3_WEB/hp3web.wasm" "$OUT/"
	echo "included the Prisoner of Azkaban engine from $HP3_WEB"
else
	echo "no Prisoner of Azkaban engine in $HP3_WEB: the site will not offer that game"
fi
touch "$OUT/.nojekyll" # GitHub Pages: serve the files as they are
# Cloudflare Pages / Netlify read this file; GitHub Pages ignores it
cat > "$OUT/_headers" <<'HEADERS'
/*.wasm
  Content-Type: application/wasm
/flipendo.*
  Cache-Control: public, max-age=300
/hp3web.*
  Cache-Control: public, max-age=300
/SurrealEngine.pk3
  Cache-Control: public, max-age=300
HEADERS
du -sh "$OUT" | cut -f1 | sed "s|^|site in $OUT: |"
