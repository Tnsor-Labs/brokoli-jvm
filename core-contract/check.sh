#!/usr/bin/env bash
set -euo pipefail

core="$(cd "${1:?usage: core-contract/check.sh <core checkout>}" && pwd)"
here="$(cd "$(dirname "$0")" && pwd)"
fresh="$(mktemp -d)"
trap 'rm -rf "$fresh"' EXIT
"$here/vendor.sh" "$core" "$fresh"

status=0
while IFS= read -r path; do
    if ! cmp -s "$here/$path" "$fresh/$path"; then
        echo "differs from core: $path"
        status=1
    fi
done < "$here/VENDORED"

listed_as_not_vendored() {
    while IFS= read -r entry; do
        case "$entry" in
            */) if [[ "$1" == "$entry"* ]]; then return 0; fi ;;
            *) if [ "$1" = "$entry" ]; then return 0; fi ;;
        esac
    done < "$here/NOT_VENDORED"
    return 1
}

while IFS= read -r path; do
    if ! grep -qxF "$path" "$here/VENDORED" && ! listed_as_not_vendored "$path"; then
        echo "in core but neither in VENDORED nor in NOT_VENDORED: $path"
        status=1
    fi
done < <(git -C "$core" ls-tree -r --name-only HEAD docs/schema)

while IFS= read -r entry; do
    if [ -z "$(git -C "$core" ls-tree -r --name-only HEAD "$entry")" ]; then
        echo "in NOT_VENDORED but no longer in core: $entry"
        status=1
    fi
done < "$here/NOT_VENDORED"

for args in "$here"/bundles/*.args; do
    name="$(basename "$args" .args)"
    if [ ! -f "$here/bundles/$name.tar.gz" ]; then
        echo "no reference bundle for $name.args"
        status=1
    elif ! cmp -s <(gzip -dc "$here/bundles/$name.tar.gz") <(gzip -dc "$fresh/bundles/$name.tar.gz"); then
        echo "differs from core's brokoli bundle jvm, uncompressed: bundles/$name.tar.gz"
        status=1
    fi
done

for case in "$here"/bundles/python/*/; do
    name="python-$(basename "$case")"
    if [ ! -f "$here/bundles/$name.tar.gz" ]; then
        echo "no reference bundle for bundles/python/$(basename "$case")"
        status=1
    elif ! cmp -s <(gzip -dc "$here/bundles/$name.tar.gz") <(gzip -dc "$fresh/bundles/$name.tar.gz"); then
        echo "differs from core's taskbundlev2.Assemble, uncompressed: bundles/$name.tar.gz"
        status=1
    fi
done

if [ ! -f "$here/bundles/limits.json" ]; then
    echo "no vendored task bundle caps: bundles/limits.json"
    status=1
elif ! cmp -s "$here/bundles/limits.json" "$fresh/bundles/limits.json"; then
    echo "differs from core's task bundle caps: bundles/limits.json"
    status=1
fi

if [ "$status" -eq 0 ]; then
    echo "core-contract matches core at $(git -C "$core" rev-parse HEAD)"
fi
exit "$status"
