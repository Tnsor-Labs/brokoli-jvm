# Database copy

Copies the orders changed in the last day from the `shop` connection to the `warehouse` connection with a `migrate` node. The node upserts on `id`, so a retried run updates rows instead of duplicating them.

The database connections are named, not opened here. Create `shop` and `warehouse` on the Brokoli server before running the pipeline there.

## Run

```sh
./mvnw -q -DskipTests install
./mvnw -q -pl examples exec:java -Dexec.mainClass=dev.brokoli.examples.databasecopy.DatabaseCopy
```

The program prints the pipeline IR and its digest. Change the query, table, connections and schedule in `src/main/java/dev/brokoli/examples/databasecopy/DatabaseCopy.java`.
