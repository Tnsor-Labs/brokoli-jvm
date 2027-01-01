# JVM-ADR-004: The bundle plugin

**Status:** proposed
**Date:** 2026-11-10

## Context

A task only runs on a Brokoli server as a task-bundle/v2 archive. Core's `brokoli bundle jvm` (`cmd/bundle.go`) can build one, but it is a separate binary, takes one entrypoint per call, and writes the source digest into `interface_digest` because it cannot see the task's interface. A Maven user should get one bundle per `@Task` method from `mvn package`, with nothing else to install.

What a second builder has to match, at core `4fd47c1`:

- **The archive.** `task-bundle-v2-canonicalization.md` (#987) defines it: a gzip stream with `MTIME` 0 and `OS` 255, directories first in byte order with mode 0700, then `manifest.json`, then files in byte order with mode 0600, all with mtime, uid and gid 0. A path is written the way Go's `archive/tar` writes it: in the name field when it fits, split into USTAR's prefix field when it can be, and otherwise behind a PAX header (amended in #988). The manifest is compact JSON in the `Manifest` struct's field order, with Go's escaping, which writes `\b` and `\f` as two-character escapes (#992). Parity between two builders is the uncompressed tar, because neither Go nor zlib promises the same deflate bytes.
- **The JVM payload.** `brokoli bundle jvm` packages `.class` files at their path under the classes directory, each `--jar` as `lib/<file name>`, and a payload `jvm-any` with `runtime` `jvm`, `os` and `arch` `any`, `effects` `pure`, and the entrypoint's class and method as `module` and `symbol`. `source_digest` and `payload_digest` are the SHA-256 of every path, a NUL byte and its bytes, in path order. The harness puts the bundle root and every jar under `lib/` on the classpath.
- **`interface_digest`.** It must equal the ADR-032 digest of the task node's interface. `task-interface-canonicalization.md` section 5 gives the formula, over the key-sorted canonical rendering with record `fields` sorted by name (section 4 rule 2). Core implements it in `pkg/taskinterface` (Tnsor-Labs/brokoli#991, closing #990), and every differential vector carries the expected rendering and digest of its interface, and of its parameters for a parameter vector. A task that declares no interface digests the interface a `task` node has then: an `input` and a `result` dataset of unknown rows.

The reference bundles in `core-contract/bundles`, made by `brokoli bundle jvm` at `CORE_REF`, cover each way a path is written.

## Decision

Two new modules. `brokoli-bundle` is a library that reads the task files the processor wrote and writes one archive per task, byte for byte as core's `Assemble` writes it. `brokoli-maven-plugin` is a thin goal, `brokoli:bundle`, bound to `package`, that calls it and attaches each archive to the build.

- **One bundle per task.** Every bundle of a project holds the same files and differs only in its manifest. Its `name` is the task's display name, and its entrypoint is the generated entry method (JVM-ADR-003).
- **Contents.** Everything under the classes directory except `META-INF/brokoli/`, so resources reach the task's classpath, as packagers such as Jib put them there. Each `compile` and `runtime` dependency jar goes under `lib/<file name>`, `brokoli-task` included. A `provided` dependency is left out. A symbolic link, a dependency that is not a file, and two files with the same path in the bundle are refused. So is a file at `manifest.json` or inside a directory of that name, such as a resource `src/main/resources/manifest.json`, because core's extractor would let it replace the bundle's own manifest. A path that would be both a file and the directory of another file, such as a resource named `lib` next to the jars, is refused too, because it cannot be extracted.
- **Attached as `<finalName>-<method>.tar.gz`,** with the method name as the classifier, so `install` and `deploy` publish the bundles next to the jar. Two tasks with the same method name are refused, because they would have the same classifier.
- **The manifest records the builder,** `"build":{"builder":"brokoli-jvm/<plugin version>"}`, the form core's own byte test uses. A new plugin version gives the same input a new bundle digest; `source_digest` stays the same.
- **`interface_digest` follows the spec.** The task's interface, with the `input` and `result` ports filled in as datasets of unknown rows when the task file has `"interface": null`, has every record's `fields` sorted by name in UTF-8 byte order, is rendered as `ir-canonicalization.md` section 2 says, and is hashed. The tests compare the rendering and the digest with every differential vector's expected fields. The plugin computed the same values before core published them, and they were proposed in Tnsor-Labs/brokoli#990.
- **The tar writer is written here,** about 200 lines, rather than taken from a library. It follows Go's `archive/tar` rules, which a general-purpose tar writer does not: the PAX header's name, the fields it leaves NUL, and the self-counting record length. `JsonNumbers` from `brokoli-task` writes the floats of the canonical rendering.

## Consequences

### Positive

- `mvn package` gives one bundle per task, and `mvn deploy` publishes them, with nothing to install beyond the plugin.
- A bundle the plugin writes from the same files is the same tar that `brokoli bundle jvm` writes. The parity test compares the two for all four reference bundles, and ten more paths are compared with what Go 1.26's `archive/tar` writes.
- Core's `taskbundlev2.Extract` reads the plugin's bundles and verifies every file's size and hash.
- A bundle from the plugin runs on core. The end-to-end test uploads one to a core release, runs it in a pipeline on JDK 17, 21 and 25, and checks the rows it returns, so the entry method, the resources on the classpath and the typed parameters are tested on the server, not only in this repo.

### Negative

- A change to section 5 in core changes every bundle digest. The vendored vectors make that a failing test here, in the PR that takes the new `CORE_REF`.
- A bundle's manifest differs from what `brokoli bundle jvm` writes for the same files in two fields, `interface_digest` and `build`, so their bundle digests differ even though the tar layout and files are the same.
- Core builds the classpath itself (`jvmharness.Classpath`): the bundle root, then every `.jar` the manifest lists, in manifest order, which is byte order. So a `.jar` kept as a resource goes on the task's classpath, and jars come in name order rather than Maven's resolution order. When two jars hold the same class, the task can load a different copy than `mvn exec:java` or the tests do.
- Bundles are written from memory, so the build needs heap for the project's classes and jars.

### Deferred

- A Gradle plugin, built on the same library.

## Alternatives considered

- **Running core's `brokoli bundle jvm` from the plugin.** It needs a Go binary per platform, and it cannot write `interface_digest`, since it does not read the task file.
- **Apache Commons Compress for the tar.** It writes PAX headers with its own names and fields, so the bytes would differ from Go's.
- **Only `.class` files, as core's CLI does.** A task that reads a resource with `getResource` would fail at run time.
- **Leaving `build` out, as core's CLI does.** The same input would keep its digest across plugin versions, but nothing would record which builder made a bundle.

## Follow-ups

- #27: refuse a bundle over core's size and entry caps at build time, instead of leaving it to the upload.

## Update (2026-11-24)

`brokoli-bundle` refuses a bundle core would refuse on upload (#27). Core's `taskbundlev2.Extract` caps an archive at 64 MiB, the regular files it holds at 64 MiB added up, and the tar entries at 10000, directories included, and the upload handler refuses an archive over 64 MiB before that. Before, `mvn package` wrote such a bundle without complaint and the failure only showed on upload.

- **Where.** In the library, as the Python SDK checks its size in its packager (`brokoli/taskbundle.py`), so `brokoli:bundle` and `Pipeline.task` both refuse. `TaskBundles.of` refuses too many entries or bytes of files before anything is written; every bundle of a project holds the same files, so the check is made once, with the largest manifest. The compressed size is only known once the archive is written, so `TaskBundle.writeTo` counts it and refuses after writing, and the plugin deletes the file it was writing. Files that are already compressed, such as jars, can make the archive larger than the files.
- **The message** names the cap, the bundle's size in bytes and MiB or its entry count, and what holds the most: the five largest files for a byte cap, or the five directories with the most entries for the entry cap.
- **The caps** are core's, vendored in `core-contract/bundles/limits.json`, which `vendor.sh` checks against core's own `Extract` at each cap and one over it. A test compares the SDK's caps with that file, so a change in core fails a test here.

## Update (2026-12-29)

The payload's `effects` are the ones the task declares with `@Task(effects = ...)`, where they were always `pure` (#177). They are only in the manifest. A task that declares nothing gets the same archive as before from the same files.

## Update (2026-12-30)

The payload has `requires` when the project's classes need a Java newer than 17 (#188). Core reads it since v0.36.0 (`CheckVersion` in `pkg/taskbundlev2/requires.go`) and fails the step before the task starts, with both versions in the error. Without it the step fails when Java loads the class.

- **How the version is found.** It is the highest version in the header of the `.class` files under the classes directory, written as a lower bound such as `>=21`. The rule is the one of `brokoli bundle jvm` (`javaOf` in `cmd/bundle.go`, Tnsor-Labs/brokoli#1396). Core also looks for the task's class in the jars, because its command can be given one that holds it. Here the entry class is always under the classes directory, so the jars are not opened.
- **Java 17 or older writes nothing.** Every server that runs JVM tasks has Java 17, and the bundle keeps its digest.
- **The dependencies do not count.** A jar can hold classes for a newer Java that it uses only there, in `META-INF/versions` or behind a check at run time, and counting them would refuse a task that runs. So a dependency that really needs a newer Java still fails when its class is loaded.
- **Preview features are not covered.** A class compiled with `--enable-preview` needs exactly its own Java version and that option, and the range only says the lowest version.

## Update (2027-01-01)

The project's classes under `META-INF/versions` do not count for `requires` (#194). Java reads that directory only in a jar, and a bundle has the classes in a directory, so a task never uses them. Before this, a project with a class for Java 25 there got `>=25`, and a server with Java 17 refused a task that runs on it. `brokoli bundle jvm` leaves them out since core v0.37.0 (Tnsor-Labs/brokoli#1406). The files stay in the bundle, as core keeps them.
