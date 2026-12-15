#!/usr/bin/env python3
"""Dev server for the browser build: serves build-web/ and web/index.html, and, with --data <game>=<folder> (repeatable: hp1, hp2, hp3),
each game's folder under /data/<game>/ (plus /data/<game>/_files.json, its file list) so the launcher can start a game without a picker.
  python web/serve.py [--port 8080] --data hp1=C:/Games/HP --data hp2=C:/Games/HP2 --data hp3=C:/Games/HP3"""
import argparse, http.server, json, os, urllib.parse

ap = argparse.ArgumentParser()
ap.add_argument('--port', type=int, default=8080)
ap.add_argument('--data', action='append', default=[], help='<game>=<folder>, game one of hp1, hp2, hp3')
ap.add_argument('--build', action='append', help='a build folder to serve (repeatable; the first that has the file wins; default build-web). The Prisoner of Azkaban build: ../hp3-engine/target/wasm32-unknown-emscripten/release')
ap.add_argument('--gltrace', action='store_true', help='prepend web/tools/gltrace.js to flipendo.js (reports the first failing WebGL calls)')
ap.add_argument('--skip', default='support,help,save,screenshots,logs,hp3-cache', help='top-level folders left out of the file lists')
args = ap.parse_args()
root = os.path.join(os.path.dirname(os.path.abspath(__file__)), '..')
builds = [os.path.join(root, b) for b in (args.build or ['build-web'])]
web = os.path.join(root, 'web')
skip = {x.strip().lower() for x in args.skip.split(',') if x.strip()}
data = {}
for spec in args.data:
    game, _, folder = spec.partition('=')
    if not folder:
        raise SystemExit('--data wants <game>=<folder>, e.g. --data hp2=C:/Games/HP2')
    data[game] = folder


class Handler(http.server.SimpleHTTPRequestHandler):
    def end_headers(self):
        self.send_header('Cross-Origin-Opener-Policy', 'same-origin')
        self.send_header('Cross-Origin-Embedder-Policy', 'require-corp')
        self.send_header('Cross-Origin-Resource-Policy', 'same-origin')
        self.send_header('Cache-Control', 'no-store')
        super().end_headers()

    def split_data(self, path):
        """('/data/hp2/system/x.u') -> ('hp2', 'system/x.u'), or None"""
        if not path.startswith('/data/'):
            return None
        game, _, rest = path[len('/data/'):].partition('/')
        return (game, rest) if game in data else None

    def translate_path(self, path):
        path = urllib.parse.unquote(path.split('?', 1)[0])
        d = self.split_data(path)
        if d:
            return os.path.join(data[d[0]], d[1].replace('/', os.sep))
        if path in ('/', '/index.html'):
            return os.path.join(web, 'index.html')
        rel = path.lstrip('/').replace('/', os.sep)
        if path in ('/manifest.webmanifest', '/icon-180.png', '/icon-192.png', '/icon-512.png'):
            return os.path.join(web, rel)
        for b in builds:
            if os.path.isfile(os.path.join(b, rel)):
                return os.path.join(b, rel)
        return os.path.join(builds[0], rel)

    def send_bytes(self, body, ctype):
        self.send_response(200); self.send_header('Content-Type', ctype); self.send_header('Content-Length', str(len(body))); self.end_headers(); self.wfile.write(body)

    def do_GET(self):
        path = urllib.parse.unquote(self.path.split('?', 1)[0])
        if args.gltrace and path == '/flipendo.js':
            self.send_bytes(open(os.path.join(web, 'tools', 'gltrace.js'), 'rb').read() + b' ' + open(os.path.join(builds[0], 'flipendo.js'), 'rb').read(), 'application/javascript')
            return
        d = self.split_data(path)
        if d and d[1] == '_files.json':
            folder, files = data[d[0]], []
            for dirpath, dirs, names in os.walk(folder):
                rel = os.path.relpath(dirpath, folder).replace(os.sep, '/')
                if rel == '.': rel = ''
                if rel.split('/')[0].lower() in skip: continue
                for n in names:
                    p = (rel + '/' + n) if rel else n
                    files.append([p, os.path.getsize(os.path.join(dirpath, n))])
            self.send_bytes(json.dumps(files).encode(), 'application/json')
            return
        super().do_GET()

    def log_message(self, fmt, *a):
        pass


http.server.ThreadingHTTPServer(('127.0.0.1', args.port), Handler).serve_forever()
