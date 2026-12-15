# Core contract

Note: The bundled reference files in `bundles/` and `input/` are committed as intentional reference data for byte-exact contract comparison. They are regenerated from core's checkout using `core-contract/vendor.sh`. Do not edit these files by hand; instead, update `CORE_REF` and re-run `vendor.sh`.

The parts of [Tnsor-Labs/brokoli](https://github.com/Tnsor-Labs/brokoli)'s contract this SDK is tested against, at the core commit in [`CORE_REF`](CORE_REF). Nothing here is edited by hand.

- **`docs/`** holds copies of core's files at the same paths, listed in [`VENDORED`](VENDORED): the schemas `task-interface-v1.json`, `task-bundle-v2.json`, `pipeline-ir-2.3.json` (the pipeline IR the pipeline builder's output is checked against, which also accepts the 2.0, 2.1 and 2.2 the builder emits today) and `dataset-schema-v1.json` (the `schema` a node of that IR declares); core's golden of a mapped group, `fixtures/sdk-emitted-2.3-group.json`; the task interface's cross-SDK differential vectors with their expected renderings and digests; the canonical rendering vectors of `ir-canonicalization.md` section 2; and the positive and negative cases of the task bundle's manifest and of the dataset schema. The tests of `brokoli-task-processor`, `brokoli-bundle` and `brokoli-pipeline` read them. It also holds the rules those modules implement, `task-interface-canonicalization.md`, `task-bundle-v2-canonicalization.md` and `ir-canonicalization.md`, which no test reads, so that `check.sh` fails when core changes a rule.
- **[`NOT_VENDORED`](NOT_VENDORED)** lists the files in core's `docs/schema` that this SDK does not use: the schemas and cases of the task runtime protocol, the task result, the worker capabilities and the resolved execution record, which core's harness and workers handle; the task interface's positive and negative cases, which no test here reads; `execution-profile-v1.json`, the marker of a `sourceApi` execution profile, which the builder does not write yet; `pipeline-ir-2.1.json` with its golden `fixtures/sdk-emitted-2.1.json`, and `pipeline-ir-2.2.json`, versions before the one the builder is checked against; and the `README.md` files of the fixture directories, which describe the fixtures. A line that ends in `/` covers every file in that directory.
- **`bundles/`** holds reference bundles made by core's own `brokoli bundle jvm` at `CORE_REF`. Each `<name>.args` is the command's arguments, run from `bundles/`, and `<name>.tar.gz` is what it wrote. The inputs in `bundles/input/` are fixed bytes: classes compiled once from `input/src`, the task files the processor wrote next to them, and a small jar. The four cases cover each way Go's `archive/tar` writes a path:

- `classes-only` and `classes-and-jar`: short paths, plain USTAR, with and without a jar under `lib/`.
- `long-paths`: a path over 100 characters that USTAR's prefix field can hold, and two whose last part is over 100 characters, which get a PAX header.
- `non-ascii-paths`: a class named `Magazyn$Ładunek` and a task method `zważ`, which get a PAX header and literal UTF-8 in the manifest.

Two Python bundles are there too, for the benchmarks to compare a JVM task with a Python task on the same `task` node path. Core has no CLI for a Python bundle, so `vendor.sh` builds them with core's own `taskbundlev2.Assemble`, through `bundles/python/assemble.go`, which it runs inside the core checkout. Each folder under `bundles/python/` is one bundle: `task.json` names it, its module and function and its interface, and `src/` holds its files. `assemble.go` writes the digests the way `brokoli bundle jvm` does, with the interface digest from core's `taskinterface.InterfaceDigest`.

- `python-noop`: `noop(input=())`, which returns its input. Like the JVM `Noop`, it declares no interface, so it runs as a source with no input, and core's digest of that is the one the JVM `Noop` bundle has.
- `python-paid`: `paid(input)`, which keeps the rows whose `paid` is true, over records of six columns.

`bundles/limits.json` holds the caps core puts on a task bundle when it is uploaded: `max_archive_bytes`, the size of the gzipped archive, `max_total_bytes`, the sizes of its regular files added up, and `max_entries`, the number of tar entries, directories included. `vendor.sh` writes it with `bundles/limits/limits.go`, which it runs inside the core checkout as it does `assemble.go`. It reads core's `taskbundlev2.MaxArchiveBytes` and `MaxArchiveEntries`, and checks each cap against core's own `taskbundlev2.Extract`: a bundle at the cap is not refused for it, and one over is refused with core's message for that cap. So `check.sh` fails when core changes a cap or how `Extract` applies it.

The bundle plugin's parity test packages the same inputs and compares the result with these bundles below gzip: the manifest, the file list and the uncompressed tar. The gzip bytes are not compared, because neither Go nor zlib promises the same compressed bytes across versions.

## Checking and re-vendoring

`check.sh <core checkout>` rebuilds everything from that checkout into a temporary directory and fails, naming each file, when anything differs. It also fails when core's `docs/schema` has a file that is in neither `VENDORED` nor `NOT_VENDORED`, such as a new IR version, and when a line of `NOT_VENDORED` matches nothing in core any more. A new file goes in `VENDORED` when this SDK uses it, and in `NOT_VENDORED` when it does not.

- The `core-contract` job runs it on every PR against core at `CORE_REF`, so it fails only when a file here was changed by hand.
- The `Core drift` workflow runs it every Monday, and on demand, against core's `main`, so it fails when core has moved on. GitHub runs a scheduled workflow, and offers one on demand, only when its file is on the default branch, `main`, so this one starts running with the 0.1.0 release. Until then, run `check.sh` against core's `main` by hand before a PR that moves `CORE_REF`.

To re-vendor, check out core at the new commit and run:

```sh
core-contract/vendor.sh ../brokoli
git -C ../brokoli rev-parse HEAD > core-contract/CORE_REF
```

`vendor.sh` reads the files from core's git objects, not its working tree, so line endings match core on every platform, and it builds the CLI with the Go toolchain core's `go.mod` names. Commit the result in its own PR, with the new `CORE_REF`.
