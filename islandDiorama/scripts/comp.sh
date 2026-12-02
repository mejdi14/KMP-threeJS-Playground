#!/bin/sh
# comp.sh in.png out.png : put an RGBA render over the flat backdrop colour
ffmpeg -v error -y -i "$1" -filter_complex "color=c=0x1d3a3f:s=$(ffprobe -v error -select_streams v -show_entries stream=width,height -of csv=s=x:p=0 "$1")[bg];[bg][0:v]overlay=shortest=1,format=rgb24" -frames:v 1 "$2"
