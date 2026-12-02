#!/bin/sh
# iterate.sh <tag> <parts> [pct] [samples]  -> builds blend/<tag>.blend, renders renders/<tag>_c.png
cd "$(dirname "$0")/.."
TAG=$1; PARTS=${2:-terrain,water}; PCT=${3:-50}; SPP=${4:-64}
blender -b --factory-startup --python-exit-code 1 -P scripts/build.py -- --parts $PARTS --out $TAG.blend 2>&1 | grep -E "@@JSON|Error|Traceback|File \"|line [0-9]" || exit 1
blender -b blend/$TAG.blend --python-exit-code 1 -P scripts/render_still.py -- --pct $PCT --samples $SPP --out renders/$TAG.png 2>&1 | grep -E "@@JSON|Error|Traceback"
scripts/comp.sh renders/$TAG.png renders/${TAG}_c.png
