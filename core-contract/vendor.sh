#!/usr/bin/env bash
set -euo pipefail
export GOWORK=off

core="$(cd "${1:?usage: core-contract/vendor.sh <core checkout> [output directory]}" && pwd)"
here="$(cd "$(dirname "$0")" && pwd)"
"$here/require-clean.sh" "$core"
target="${2:-$here}"
mkdir -p "$target"
out="$(cd "$target" && pwd)"

while IFS= read -r path; do
    mkdir -p "$out/$(dirname "$path")"
    git -C "$core" show "HEAD:$path" > "$out/$path"
done < "$here/VENDORED"

toolchain="$(awk '$1 == "toolchain" { print $2 }' "$core/go.mod")"
build="$(mktemp -d)"
assembler=""
limiter=""
trap 'rm -rf "$build" ${assembler:+"$assembler"} ${limiter:+"$limiter"}' EXIT
cli="$build/brokoli$(cd "$core" && GOTOOLCHAIN="${toolchain:-auto}" go env GOEXE)"
(cd "$core" && GOTOOLCHAIN="${toolchain:-auto}" go build -o "$cli" .)

mkdir -p "$out/bundles"
for args in "$here"/bundles/*.args; do
    name="$(basename "$args" .args)"
    (cd "$here/bundles" && xargs "$cli" bundle jvm --out "$out/bundles/$name.tar.gz" < "$args" > /dev/null)
done

assembler="$(mktemp -d "$core/brokoli-jvm-assemble.XXXXXX")"
limiter="$(mktemp -d "$core/brokoli-jvm-limits.XXXXXX")"
cp "$here/bundles/python/assemble.go" "$assembler/main.go"
(cd "$core" && GOTOOLCHAIN="${toolchain:-auto}" go run "./$(basename "$assembler")" "$here/bundles/python" "$out/bundles")
cp "$here/bundles/limits/limits.go" "$limiter/main.go"
(cd "$core" && GOTOOLCHAIN="${toolchain:-auto}" go run "./$(basename "$limiter")" "$out/bundles/limits.json")

if [ "$out" = "$here" ]; then
    git -C "$core" rev-parse HEAD > "$here/CORE_REF"
fi
