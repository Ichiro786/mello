#!/usr/bin/env bash
set -euo pipefail
# Only self-authored lavfi sources; no network, external media, fonts, or hardware encoder.
out="${1:-selka-offline.mp4}"
ffmpeg -nostdin -hide_banner -loglevel error -n -f lavfi \
    -i "color=c=0x17142B:s=320x180:r=12:d=90,drawbox=x=0:y=80:w=320:h=20:color=0x7867C4:t=fill,drawbox=x=144:y=64:w=32:h=52:color=0x67FBD4:t=fill:enable='lt(mod(t,1),0.5)'" \
    -f lavfi -i "anullsrc=r=44100:cl=mono:d=90" \
    -map 0:v -map 1:a -map_metadata -1 -fflags +bitexact -flags:v +bitexact -flags:a +bitexact \
    -c:v libx264 -threads:v 1 -pix_fmt yuv420p -profile:v baseline -level:v 3.0 -crf 25 \
    -g 12 -keyint_min 12 -sc_threshold 0 -c:a aac -b:a 32k -movflags +faststart "$out"
sha256sum "$out"
