# Recipes

These recipes are complete Java classes for the node shapes pipelines use most. Each one builds a pipeline with `brokoli-pipeline`, prints its IR, and compiles against the dependency from the [quickstart](quickstart.md). The notes below each snippet say what the builder writes and what core does with it when the pipeline runs.

## API source with pagination

```java
import dev.brokoli.pipeline.DatasetRef;
import dev.brokoli.pipeline.Interpolation;
import dev.brokoli.pipeline.PageExecution;
import dev.brokoli.pipeline.Pagination;
import dev.brokoli.pipeline.Pipeline;
import dev.brokoli.pipeline.SinkFile;
import dev.brokoli.pipeline.SourceApi;

import java.util.Map;

public final class PaginatedApi {

    public static void main(String[] args) {
        Pipeline p = Pipeline.builder("Items sync").build();

        DatasetRef items = p.sourceApi("Fetch items", SourceApi.options()
                .url("https://api.example.com/items")
                .headers(Map.of("X-Api-Key", Interpolation.secret("items_key")))
                .records("data.items")
                .pagination(Pagination.offset(100)
                        .endFlag("paging.done")
                        .maxRecords(30_000)
                        .execution(PageExecution.options()
                                .maxConcurrency(4)
                                .pageMaxRetries(3))));

        items.then(p.sinkFile("Save items", SinkFile.options()
                .path("/data/items.json")
                .format("json")));

        System.out.println(p.toJson());
    }
}
```

This does: `records("data.items")` says where each page's rows are in the response. `Pagination.offset(100)` asks for 100 rows a page with the `offset` and `limit` query parameters. `endFlag("paging.done")` stops when that field is true, and `maxRecords(30_000)` stops earlier if the endpoint keeps returning pages. `Interpolation.secret("items_key")` writes `${secret.items_key}`, so the IR holds the reference and not the key.

What core does: it calls the URL repeatedly, adding the offset and limit each time, and collects every page into one dataset. It runs up to four requests at once, retries a failed page up to three times, and stops at the end flag, at 30,000 rows, or at an empty page. It resolves the secret from `BROKOLI_SECRET_ITEMS_KEY` on the server.

## A mapped node over a collection

```java
import dev.brokoli.pipeline.DatasetRef;
import dev.brokoli.pipeline.NodeMap;
import dev.brokoli.pipeline.OnItemFailure;
import dev.brokoli.pipeline.Pipeline;
import dev.brokoli.pipeline.SinkDb;
import dev.brokoli.pipeline.SourceDb;

public final class MappedSource {

    public static void main(String[] args) {
        Pipeline p = Pipeline.builder("Orders per customer").build();

        DatasetRef customers = p.sourceDb("Customers", SourceDb.options()
                .connId("shop")
                .query("SELECT id, region FROM customers"));

        DatasetRef orders = p.sourceDb("Orders", SourceDb.options()
                .connId("shop")
                .query("SELECT * FROM orders WHERE customer_id = ${item.id}")
                .map(NodeMap.over(customers)
                        .key("id")
                        .maxParallel(8)
                        .onItemFailure(OnItemFailure.CONTINUE)));

        orders.then(p.sinkDb("Load orders", SinkDb.options()
                .connId("warehouse")
                .table("orders")
                .createTable(true)));

        System.out.println(p.toJson());
    }
}
```

This does: the `Orders` node runs once per row of `Customers` instead of once over its whole input. `NodeMap.over(customers)` names that collection. `key("id")` names each item after the customer's `id`, so a retry runs the same items. `maxParallel(8)` lets eight items run at once, and `onItemFailure(OnItemFailure.CONTINUE)` keeps going when one item fails.

What core does: it expands the node into one instance per customer row. The query reads `id` from the current item through `${item.id}`. Each instance has its own status, so the run shows which customers succeeded and which failed. The builder draws the edge from `Customers` to `Orders` for you, in the order the collections are given.

## A migrate with a partition

```java
import dev.brokoli.pipeline.Migrate;
import dev.brokoli.pipeline.MigratePartition;
import dev.brokoli.pipeline.Pipeline;

public final class PartitionedMigrate {

    public static void main(String[] args) {
        Pipeline p = Pipeline.builder("Events copy").build();

        p.migrate("Copy events", Migrate.options()
                .sourceConnId("oltp")
                .targetConnId("dwh")
                .query("SELECT * FROM events")
                .table("events")
                .upsert("id", "updated_at")
                .partition(MigratePartition.date("updated_at",
                                "2026-01-01T00:00:00Z",
                                "2026-02-01T00:00:00Z",
                                "2026-03-01T00:00:00Z")
                        .maxParallel(2)));

        System.out.println(p.toJson());
    }
}
```

This does: `migrate` copies the rows the query returns from `oltp` into the `events` table on `dwh`. `upsert("id", "updated_at")` writes an upsert and gives the keys it matches rows on. `MigratePartition.date` splits the copy into two ranges of `updated_at`, from January 1 to February 1 and from February 1 to March 1. `maxParallel(2)` copies both ranges at once.

What core does: it runs one query per range, writes each range as an upsert, and retries a failed range on its own. A partitioned copy must be an upsert whose key columns include the partition column, into a table that already exists, so a retried range cannot duplicate rows. The builder refuses the invalid combinations before you deploy. A `migrate` reads no other node's output, so it stands alone and draws no edges.

## A migrate that copies only what changed

```java
import dev.brokoli.pipeline.CursorNullPolicy;
import dev.brokoli.pipeline.Migrate;
import dev.brokoli.pipeline.Pipeline;

public final class ChangesOnly {

    public static void main(String[] args) {
        Pipeline p = Pipeline.builder("Shop copy").schedule("*/15 * * * *").build();

        p.migrate("New orders", Migrate.options()
                .sourceConnId("shop")
                .targetConnId("dwh")
                .query("SELECT * FROM orders")
                .table("orders")
                .upsert("id")
                .createTable(true)
                .cursorColumn("updated_at")
                .cursorNullPolicy(CursorNullPolicy.STOP));

        p.migrate("Follow customers", Migrate.options()
                .sourceConnId("shop")
                .targetConnId("dwh")
                .table("customers")
                .createTable(true)
                .cdc("public.customers", "id"));

        System.out.println(p.toJson());
    }
}
```

This does: `New orders` copies the whole query once, and from then on only the rows at or past the largest `updated_at` it has seen. `cursorNullPolicy(CursorNullPolicy.STOP)` fails the run if a row has no `updated_at`, because a later run would never read it. `Follow customers` copies the `public.customers` table once, and from then on applies the inserts, updates and deletes in its change log. `cdc` takes the table and its key columns, and needs no query.

What core does: it reads the rows at the last value again, so a copy with a cursor column must be an upsert, and it does not see a row deleted at the source. For a `cdc` the source must be PostgreSQL with `wal_level=logical`, and the role must own the table and be allowed to replicate. The run keeps its place in a replication slot, which makes the source keep its log until the next run, also while the pipeline is off. Both need core v0.29.0: an older server ignores these options and copies everything.

## A sink API with a body template

```java
import dev.brokoli.pipeline.DatasetRef;
import dev.brokoli.pipeline.Pipeline;
import dev.brokoli.pipeline.SinkApi;
import dev.brokoli.pipeline.SourceDb;

import java.util.Map;

public final class TemplateSink {

    public static void main(String[] args) {
        Pipeline p = Pipeline.builder("Events push").build();

        DatasetRef events = p.sourceDb("Read events", SourceDb.options()
                .connId("oltp")
                .query("SELECT id, kind, payload FROM events"));

        events.then(p.sinkApi("Push events", SinkApi.options()
                .url("/ingest/events")
                .connId("events_api")
                .batchSize(250)
                .body(Map.of(
                        "source", "brokoli",
                        "rows", "{{rows}}"))));

        System.out.println(p.toJson());
    }
}
```

This does: `sinkApi` sends the input's rows to an HTTP endpoint. `url("/ingest/events")` is added to the base URL of the `events_api` connection. `batchSize(250)` puts up to 250 rows in each request. The `body` is sent as JSON, and each value equal to `"{{rows}}"` is replaced with that request's rows.

What core does: it splits the input into batches, sends one request per batch, and substitutes the rows into the body template. The server refuses a body with no `"{{rows}}"` value because the requests would send none of the rows, and the builder refuses it too on the line that sets the body. Without a `body`, core sends the rows as the request body itself.

## A quality check

```java
import dev.brokoli.pipeline.DatasetRef;
import dev.brokoli.pipeline.NodeRef;
import dev.brokoli.pipeline.Pipeline;
import dev.brokoli.pipeline.QualityCheck;
import dev.brokoli.pipeline.SinkDb;
import dev.brokoli.pipeline.SourceDb;

import java.util.List;
import java.util.Map;

public final class QualityGate {

    public static void main(String[] args) {
        Pipeline p = Pipeline.builder("Customer import").build();

        DatasetRef customers = p.sourceDb("Read customers", SourceDb.options()
                .connId("shop")
                .query("SELECT id, email, created_at FROM customers"));

        NodeRef gated = customers.then(p.qualityCheck("Check customers", QualityCheck.options()
                .rules(List.of(
                        Map.of("rule", "not_null", "column", "email", "on_failure", "block"),
                        Map.of("rule", "unique", "column", "id", "on_failure", "warn")))));

        gated.then(p.sinkDb("Load customers", SinkDb.options()
                .connId("warehouse")
                .table("customers")
                .upsert("id")
                .createTable(true)));

        System.out.println(p.toJson());
    }
}
```

This does: `qualityCheck` runs its rules over the input rows before the sink sees them. The first rule fails the node when `email` is null, because its `on_failure` is `block`. The second records a warning when `id` is not unique, but the run continues.

What core does: it evaluates the rules as the rows flow through and records the result with the run. A blocking failure stops the run before the downstream node runs. A warning is recorded on the run and the rows continue to the sink. The builder writes the rules in the same shape core validates, and a `quality_check` runs in no pool.

## More shapes

The [README](../README.md) has snippets for joins, unions, conditions, waits, dbt, code nodes, notifications and tasks. Combine them the same way: build the options, add the node, and use `then` to draw the edge.
