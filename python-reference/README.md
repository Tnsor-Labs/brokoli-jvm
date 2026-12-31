# Python reference

The pipelines the Python SDK compiles, and what it prints for each, that the JVM SDK's pipeline builder is checked against. Core's `docs/schema/ir-canonicalization.md` names the Python SDK as the reference: a second SDK must render the same pipeline byte for byte and give the same digest. Only `local/fixtures/` is written by hand.

- **`fixtures/`** holds the Python half of [brokoli-typescript](https://github.com/Tnsor-Labs/brokoli-typescript)'s differential suite, `tests/differential/fixtures/*.py`, at the commit in [`REFS`](REFS). Each builds one pipeline with the Python SDK and prints its canonical rendering and digest. The TypeScript SDK runs the same files against its own builder.
- **`expected/`** holds what each fixture printed with [brokoli-sdk](https://github.com/Tnsor-Labs/brokoli-sdk) at the commit in `REFS`: `<name>.ir.json` is the canonical rendering, and `<name>.digest` is the `sha256:` digest, which is the SHA-256 of that file's bytes.
- **`local/`** holds cases the differential suite does not cover yet, in the same two directories. `local/fixtures/*.py` are written here, in the form of the suite's fixtures, and `local/expected/` is what each printed with brokoli-sdk at the commit in `REFS`. They are proposed for the differential suite, and move there once it has them. `wait_contract_source_first` and `migrate_dbt_options_standalone` are the suite's `wait_contract` and `migrate_dbt_options` without the edges core refuses, an edge into a source and one out of a `migrate` ([brokoli-sdk#129](https://github.com/Tnsor-Labs/brokoli-sdk/issues/129)). The JVM builder refuses those edges, so it is checked against these two until the suite's fixtures change. `options_no_overlap` and `call_no_retries` are the suite's `options` and `call` without the options the JVM builder does not have yet, and the suite's `task_ports` has no JVM test yet, because a `@Task` method has one input and one output (#195, #200, #201).

The JVM SDK's tests build each of these pipelines with its own builder and compare the rendering and the digest with `expected/`, so Maven needs no Python.

## Checking and re-vendoring

`check.sh <brokoli-sdk checkout> <brokoli-typescript checkout>` runs every fixture again into a temporary directory and fails, naming each file, when one differs, when the TypeScript SDK has a fixture that is not vendored, or when a vendored one is gone. It runs the fixtures in `local/fixtures/` the same way and compares what they print with `local/expected/`. It needs `python3` and Linux or WSL. The Python SDK runs from a copy of the checkout's last commit, so local changes in either checkout are not used.

- The `python-reference` job runs it on every PR against both SDKs at the commits in `REFS`, so it fails only when a file here was changed by hand, or a local fixture was changed without running `vendor.sh` again.
- The `Python reference drift` workflow runs it every Monday, and on demand, against both SDKs' `main`, so it fails when the Python SDK compiles a pipeline differently or the fixtures change. GitHub runs a scheduled workflow, and offers one on demand, only when its file is on the default branch, `main`, so this one starts running with the 0.1.0 release. Until then, run `check.sh` against both SDKs' `main` by hand before a PR that moves `REFS`.

To re-vendor, check out both SDKs at the new commits and run:

```sh
python-reference/vendor.sh ../brokoli-sdk ../brokoli-typescript
```

`vendor.sh` also writes both commits to `REFS`. Commit the result in its own PR.

To add a local case, write `local/fixtures/<name>.py`, check out both SDKs at the commits in `REFS`, and run the same `vendor.sh`. It writes the case's `local/expected/` files and writes the others as they already are.
