#!/bin/sh
# encode.sh <frames_dir> <out.mp4> [fps] : composite RGBA frames over the backdrop and encode H.264
DIR=$1; OUT=$2; FPS=${3:-30}
SIZE=$(ffprobe -v error -select_streams v -show_entries stream=width,height -of csv=s=x:p=0 "$DIR/f_0001.png")
ffmpeg -v error -y -f lavfi -i "color=c=0x1d3a3f:s=$SIZE:r=$FPS" -framerate $FPS -i "$DIR/f_%04d.png" \
  -filter_complex "[0][1]overlay=shortest=1,format=yuv420p" -c:v libx264 -preset slow -crf 16 -movflags +faststart "$OUT"
