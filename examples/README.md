# Examples

Runnable pipelines that show how to build Brokoli IR with `brokoli-pipeline`. Each program builds a pipeline, checks it with `Pipeline.validate()`, and prints the canonical IR and digest. They do not contact a database or an API; upload the IR to a Brokoli server to run the pipeline.

- [Database copy](database-copy/README.md): copies changed orders from one database to another with a `migrate` node.
- [API source into a database](api-to-database/README.md): reads records from an HTTP endpoint and upserts them into a database table.
- [Mapped source](mapped-source/README.md): runs one database query per item of another node's output.

## Build

```sh
./mvnw -B -pl examples -am -DskipTests compile
```

## Run

Install the SDK once, then run any example by its main class:

```sh
./mvnw -q -DskipTests install
./mvnw -q -pl examples exec:java -Dexec.mainClass=dev.brokoli.examples.databasecopy.DatabaseCopy
./mvnw -q -pl examples exec:java -Dexec.mainClass=dev.brokoli.examples.apitodatabase.ApiToDatabase
./mvnw -q -pl examples exec:java -Dexec.mainClass=dev.brokoli.examples.mappedsource.MappedSource
```

Each example is a small, self-contained program. Add new ones in their own package under `src/main/java/dev/brokoli/examples/` with a short README next to the other example docs, and link them from this page.
