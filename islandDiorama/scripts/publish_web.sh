#!/bin/sh
# publish_web.sh: build the Kotlin/JS viewer and assemble build/artifact/ for the claude.ai artifact host,
# which serves no raw binaries (they ship as base64 text twins, which IslandData falls back to) and wraps
# the page in its own <html> skeleton.
set -e
cd "$(dirname "$0")/../.."
./gradlew :islandDiorama:jsBrowserDistribution --console=plain -q
DIST=islandDiorama/build/dist/js/productionExecutable
OUT=islandDiorama/build/artifact
rm -rf "$OUT" && mkdir -p "$OUT/data"
cp "$DIST/island-diorama.js" "$DIST/styles.css" "$DIST/thumb.jpg" "$OUT/"
cp "$DIST/data/island.json" "$OUT/data/"
for f in terrain static; do base64 -i "$DIST/data/$f.bin" -o "$OUT/data/$f.b64.txt"; done
python3 - "$DIST/index.html" "$OUT/index.html" <<'PY'
import re, sys
src = open(sys.argv[1]).read()
head = re.search(r"<head>(.*?)</head>", src, re.S).group(1)
body = re.search(r"<body>(.*?)</body>", src, re.S).group(1)
keep = [l for l in head.splitlines() if "<title" in l or "<link" in l]
page = "\n".join(l.strip() for l in keep)
page = page.replace("<title>", '<meta name="claude:viewport-fit-sides" content="cover">\n<title>', 1)
open(sys.argv[2], "w").write(page + "\n" + body.strip() + "\n")
PY
ls -la "$OUT" "$OUT/data"
