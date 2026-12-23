#!/usr/bin/env bash
# Measure one installed Mello build on a connected TV over adb. Run it once per build
# (baseline, then change) on the same TV, same network, after a reboot, and compare.
# Records only timings and frame counters: no account, title or pairing data.
# usage: tools/mello-tv-measure.sh <label> [runs]
set -euo pipefail
label="${1:?label, e.g. baseline or change}"; runs="${2:-5}"
pkg=io.github.ichiro786.mello
alias="$pkg/app.tubio.expressive.SelkaLauncher"
out="mello-measure-$label-$(date +%Y%m%d-%H%M%S)"; mkdir -p "$out"
adb shell dumpsys package "$pkg" | grep -m1 versionName | tee "$out/version.txt"
adb shell getprop ro.product.cpu.abi | tee -a "$out/version.txt"
key() { adb shell input keyevent "$@"; }

echo "== cold launch ($runs runs)"
for i in $(seq "$runs"); do
  adb shell am force-stop "$pkg"; sleep 2
  adb shell am start -W -n "$alias" | grep -E "TotalTime|WaitTime" | tee -a "$out/cold-start.txt"
  sleep 6
done
adb logcat -c
echo "== Home: fast D-pad (held Right/Down), Back"
adb shell dumpsys gfxinfo "$pkg" reset >/dev/null
for i in $(seq 30); do key 22; done; for i in $(seq 8); do key 20; done
for i in $(seq 30); do key 21; done; for i in $(seq 8); do key 19; done
adb shell dumpsys gfxinfo "$pkg" > "$out/gfx-home.txt"
echo "== Sidebar and Settings"
adb shell dumpsys gfxinfo "$pkg" reset >/dev/null
for i in $(seq 40); do key 21; done
for i in $(seq 6); do key 20; done; for i in $(seq 6); do key 19; done
adb shell dumpsys gfxinfo "$pkg" > "$out/gfx-rail.txt"
echo "== Open and close the player 3 times (first card on Home)"
key 22
for i in 1 2 3; do key 23; sleep 12; key 4; sleep 4; done
adb shell am start -n "$alias" >/dev/null; sleep 2
adb logcat -d -s MelloPerf:I > "$out/melloperf.txt" || true
for f in "$out"/gfx-*.txt; do
  echo "-- $(basename "$f")"; grep -E "Total frames rendered|Janky frames|50th|90th|99th" "$f" || true
done
echo "-- cold start"; awk '/TotalTime/{s+=$2;n++} END{if(n) printf "mean TotalTime %.0f ms over %d runs\n", s/n, n}' "$out/cold-start.txt"
echo "-- player"; cat "$out/melloperf.txt"
echo "Saved to $out (baseline builds have no MelloPerf lines; compare gfxinfo and cold start there)."
