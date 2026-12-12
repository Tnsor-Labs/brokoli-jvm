# Mapped source

Reads the active customers, then runs one orders query per customer with a `NodeMap`. Each item's `id` fills `${item.id}` in the query. The mapped node runs up to eight items at once and continues past a failed item, then fails if any item failed.

The `shop` and `warehouse` connections are named, not opened here. Create them on the Brokoli server before running the pipeline there.

## Run

```sh
./mvnw -q -DskipTests install
./mvnw -q -pl examples exec:java -Dexec.mainClass=dev.brokoli.examples.mappedsource.MappedSource
```

The program prints the pipeline IR and its digest. Change the queries, connections and map settings in `src/main/java/dev/brokoli/examples/mappedsource/MappedSource.java`.
