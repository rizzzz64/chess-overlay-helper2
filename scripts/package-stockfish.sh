#!/usr/bin/env bash
set -euo pipefail
output=$1
cache=$2
mkdir -p "$cache" "$output"
download() {
    local abi=$1 platform=$2 checksum=$3
    local archive="$cache/stockfish-android-$platform.tar.gz"
    if [[ ! -f "$archive" ]] || ! printf '%s  %s\n' "$checksum" "$archive" | sha256sum --check --status; then
        curl --fail --location --silent --show-error --retry 3 \
            "https://github.com/official-stockfish/Stockfish/releases/download/sf_19/stockfish-android-$platform.tar.gz" \
            -o "$archive.tmp"
        printf '%s  %s\n' "$checksum" "$archive.tmp" | sha256sum --check
        mv "$archive.tmp" "$archive"
    fi
    mkdir -p "$output/$abi"
    local member
    member=$(tar -tzf "$archive" | awk -v name="stockfish-android-$platform" '$0 == name || $0 ~ ("/" name "$") {print}')
    test -n "$member"
    tar -xOzf "$archive" "$member" > "$output/$abi/libstockfish.so"
    chmod 755 "$output/$abi/libstockfish.so"
}
download arm64-v8a arm64-universal ebb24051aa4a222b4daaf049b882ecf1163d370c128fe02316602643f4d5e426
download armeabi-v7a armv7-neon 47c34963f1cdf4a6af34c1b5294f7a4e2679b3eb52698c324855af2c6486024b
