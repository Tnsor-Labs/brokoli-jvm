#!/usr/bin/env bash
set -euo pipefail
export GOWORK=off

core="$(cd "${1:?usage: core-contract/check-refusals.sh <core checkout>}" && pwd)"
here="$(cd "$(dirname "$0")" && pwd)"
"$here/require-clean.sh" "$core"

toolchain="$(awk '$1 == "toolchain" { print $2 }' "$core/go.mod")"
check="$core/engine/brokoli_jvm_refusals_test.go"
trap 'rm -f "$check"' EXIT
cp "$here/refusals/refusals_test.go" "$check"

cd "$core"
GOTOOLCHAIN="${toolchain:-auto}" BROKOLI_JVM_REFUSALS="$here/refusals/cases.json" \
    BROKOLI_JVM_REFERENCE="$here/../python-reference" \
    go test ./engine -count=1 -run '^Test(JvmBuilderAndCoreRefuseTheSamePipelines|CoreAcceptsTheJvmBuildersFixtures)$'

echo "the builder and core at $(git rev-parse HEAD) agree on every case"
