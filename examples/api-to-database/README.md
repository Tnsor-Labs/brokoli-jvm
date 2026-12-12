# API source into a database

Reads the open issues of this repository from the GitHub API with a `sourceApi` node, then upserts them into a warehouse table with a `sinkDb` node. The records are the response body itself, so the request has no records path.

The `warehouse` connection is named, not opened here. Create it on the Brokoli server before running the pipeline there.

## Run

```sh
./mvnw -q -DskipTests install
./mvnw -q -pl examples exec:java -Dexec.mainClass=dev.brokoli.examples.apitodatabase.ApiToDatabase
```

The program prints the pipeline IR and its digest. Change the URL, headers, parameters and table in `src/main/java/dev/brokoli/examples/apitodatabase/ApiToDatabase.java`.
