#!/usr/bin/env bash
# Restore original fallback artwork without copying it into the Mello Git branch.
set -euo pipefail
umask 022
root="$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")/.." && pwd -P)"
rel=smarttubetv/src/main/res/mipmap-nodpi
assets="$root/$rel"
[[ "$(realpath -m -- "$assets")" == "$assets" ]]
mkdir -p -- "$assets"
[[ "$(realpath -- "$assets")" == "$assets" ]]
base="https://raw.githubusercontent.com/abdoatsss/tubio/9d45601c912789c869003fd33ae770594657e635/$rel"
restore() (
    local file="$1" digest="$2" bytes="$3" target stage
    target="$assets/$file"
    [[ ! -L "$target" ]]
    if [[ ! -e "$target" ]]; then
        stage="$(mktemp "$assets/.mello-asset-download.XXXXXXXX")"
        trap 'rm -f -- "$stage"' EXIT
        curl --fail --silent --show-error --proto '=https' --max-time 60 --max-filesize "$bytes" \
            --output "$stage" "$base/$file"
        [[ "$(stat -c %s -- "$stage")" = "$bytes" ]]
        printf '%s  %s\n' "$digest" "$stage" | sha256sum -c --status -
        chmod 644 "$stage"
        ln -- "$stage" "$target"
    fi
    [[ -f "$target" && ! -L "$target" && "$(stat -c %s -- "$target")" = "$bytes" ]]
    printf '%s  %s\n' "$digest" "$target" | sha256sum -c -
)
restore app_banner.png a2ad46e0dee69ffdd136c38e6344688081646eaf454cb12f27ad2c2b6c3cf6aa 78684
for f in app_icon.png app_icon_alt.png; do
    restore "$f" 214f03cd5bd840f0dddeb23c10fb6638bb9d7f4bdf17682a17a3ea76790eb456 35067
done
for f in app_logo.png app_logo_semi_grey.png app_logo_semi_red.png; do
    restore "$f" 4ea6998c9c942916b36c55fed8ea6603fb82e48e9ceb2c0076bda3859df569f0 5771
done
restore app_logo_none.png 9ed18ca5a9de2cf6a0f44783fe45f38dd23be188fbc2cfe56079a796ee7bf070 575
