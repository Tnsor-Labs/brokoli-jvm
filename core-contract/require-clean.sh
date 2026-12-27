#!/usr/bin/env bash
set -euo pipefail

core="$(cd "${1:?usage: core-contract/require-clean.sh <core checkout>}" && pwd)"

changes="$(git -C "$core" status --porcelain --untracked-files=normal)"
if [ -n "$changes" ]; then
    {
        echo "$core has local changes, which Go would build in while the result names the commit $(git -C "$core" rev-parse HEAD):"
        echo "$changes"
        echo "commit, stash or remove them first"
    } >&2
    exit 1
fi
