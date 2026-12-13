#!/usr/bin/env bash
# Fetch the two exact upstream Music model blobs; they're not re-hosted here.
set -euo pipefail
umask 022
root="$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")/.." && pwd -P)"
assets="$root/music/app/src/fullMusicAi/assets"
[[ "$(realpath -m -- "$assets")" == "$assets" ]]
mkdir -p -- "$assets"
[[ "$(realpath -- "$assets")" == "$assets" ]]
base=https://raw.githubusercontent.com/abdoatsss/tubio/9d45601c912789c869003fd33ae770594657e635/music/app/src/main/assets
install_asset() (
    local file="$1" digest="$2" bytes="$3" target stage
    target="$assets/$file"
    [[ ! -L "$target" ]]
    if [[ ! -e "$target" ]]; then
        stage="$(mktemp "$assets/.mello-model-download.XXXXXXXX")"
        trap 'rm -f -- "$stage"' EXIT
        curl --fail --silent --show-error --proto '=https' --max-time 180 --max-filesize "$bytes" \
            --output "$stage" "$base/$file"
        [[ "$(stat -c %s -- "$stage")" = "$bytes" ]]
        printf '%s  %s\n' "$digest" "$stage" | sha256sum -c --status -
        chmod 644 "$stage"
        ln -- "$stage" "$target"
    fi
    [[ -f "$target" && ! -L "$target" && "$(stat -c %s -- "$target")" = "$bytes" ]]
    printf '%s  %s\n' "$digest" "$target" | sha256sum -c -
)
install_asset beat_this_u8.onnx fe7bbf705a5a137b164e1c693822bb8812b1ae9b9da6808de80f10293be582fe 4533252
install_asset uvr_mdxnet_9482.onnx f4f365207c56deb115bceedff3ad8fe98a751c745f9e370cecec6226b8b47184 29704436
