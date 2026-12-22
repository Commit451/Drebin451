#!/usr/bin/env bash
# Emit GITHUB_ENV variables for both signed APKs. Never interpolate raw tag text into a command.
set -euo pipefail

part='(0|[1-9][0-9]{0,2})'
stable="^v?${part}\.${part}\.${part}$"
suffix=''
if [[ "$GITHUB_REF" == refs/heads/main ]]; then
    # Keep CI uploads distinguishable from the tagged APK, even at the same version code.
    tag=$(git tag --merged HEAD | grep -E "$stable" | sed 's/^v//' | sort -V | tail -n 1)
    suffix=-dev
else
    tag=${GITHUB_REF#refs/tags/}
fi
if [[ ! $tag =~ $stable ]]; then
    echo 'Expected a release tag like 1.2.3 or v1.2.3 (components 0–999).' >&2
    exit 1
fi
code=$((BASH_REMATCH[1] * 1000000 + BASH_REMATCH[2] * 1000 + BASH_REMATCH[3]))
((code > 0)) || exit 1
printf 'ANDROID_VERSION_NAME=%s%s\nANDROID_VERSION_CODE=%d\n' "${tag#v}" "$suffix" "$code"
