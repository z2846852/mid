#!/usr/bin/env bash
set -euo pipefail
apk="${1:?signed APK required}"
asset="${2:?release asset name required}"
prefix="${3:?tag prefix required}"
version="${4:?target version required}"
sdk="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-}}"
signer="$(find "$sdk/build-tools" -maxdepth 2 -type f -name apksigner | sort -V | tail -1)"
[[ -x "$signer" && -f "$apk" ]]
tmp="$(mktemp -d)"
trap 'rm -rf "$tmp"' EXIT
cert() {
    "$signer" verify --print-certs "$1" > "$tmp/cert.txt"
    grep 'certificate SHA-256 digest:' "$tmp/cert.txt" | sort
}
current="$(cert "$apk")"
[[ -n "$current" ]]
previous="$(gh api --paginate "repos/$GH_REPO/releases?per_page=100" | jq -sr --arg asset "$asset" --arg prefix "$prefix" --argjson version "$version" '[.[][] | select(.draft==false and .prerelease==false) | select(any(.assets[]; .name==$asset)) | select(.tag_name|startswith($prefix)) | . + {code:(.tag_name|ltrimstr($prefix)|tonumber?)} | select(.code < $version)] | sort_by(.code) | last | .tag_name // empty')"
if [[ -n "$previous" ]]; then
    gh release download "$previous" --repo "$GH_REPO" --pattern "$asset" --dir "$tmp"
    old="$(cert "$tmp/$asset")"
    [[ -n "$old" && "$old" == "$current" ]] || { echo "::error::APK signing identity changed"; exit 1; }
fi
echo "APK signer verified"
