# Quickstart

This page takes you from an empty Maven project to a pipeline that runs on a local Brokoli core. It uses the Java pipeline builder in `brokoli-pipeline`, which compiles the pipeline to Brokoli IR. The first pipeline reads a JSON file and writes a JSON file. Once it runs, the same shape can read from a database or an API and write to a database.

## Before you start

You need:

- JDK 17 or newer, because that is the SDK's minimum.
- Maven, or the `./mvnw` wrapper in a checkout of the SDK repository.
- A Brokoli core binary. The community edition is a single binary and needs no database server of its own.

The SDK is not on Maven Central yet. Build the snapshot once and install it into your local Maven repository:

```sh
git clone https://github.com/Tnsor-Labs/brokoli-jvm.git
cd brokoli-jvm
git switch develop
./mvnw install -DskipTests
```

This installs `dev.brokoli:brokoli-pipeline:0.1.0-SNAPSHOT`, along with the other SDK modules it depends on. When a release is published, use that version instead and skip this step.

## Create the project

Make a new directory with this `pom.xml`. It declares `brokoli-pipeline` and the `exec-maven-plugin`, so one command can compile and run the builder.

```xml
<?xml version="1.0" encoding="UTF-8"?>
<project xmlns="http://maven.apache.org/POM/4.0.0"
         xmlns:xsi="http://www.w3.org/2001/XMLSchema-instance"
         xsi:schemaLocation="http://maven.apache.org/POM/4.0.0
                             https://maven.apache.org/xsd/maven-4.0.0.xsd">
    <modelVersion>4.0.0</modelVersion>

    <groupId>com.example</groupId>
    <artifactId>brokoli-quickstart</artifactId>
    <version>1.0</version>

    <properties>
        <maven.compiler.release>17</maven.compiler.release>
        <project.build.sourceEncoding>UTF-8</project.build.sourceEncoding>
        <brokoli.version>0.1.0-SNAPSHOT</brokoli.version>
    </properties>

    <dependencies>
        <dependency>
            <groupId>dev.brokoli</groupId>
            <artifactId>brokoli-pipeline</artifactId>
            <version>${brokoli.version}</version>
        </dependency>
    </dependencies>

    <build>
        <plugins>
            <plugin>
                <groupId>org.codehaus.mojo</groupId>
                <artifactId>exec-maven-plugin</artifactId>
                <version>3.5.0</version>
                <configuration>
                    <mainClass>PipelineApp</mainClass>
                </configuration>
            </plugin>
        </plugins>
    </build>
</project>
```

Put this in `src/main/java/PipelineApp.java`. It builds two nodes, `sourceFile` and `sinkFile`, draws an edge with `then`, checks the pipeline locally, and writes the IR to `pipeline.json`.

```java
import dev.brokoli.pipeline.DatasetRef;
import dev.brokoli.pipeline.Pipeline;
import dev.brokoli.pipeline.SinkFile;
import dev.brokoli.pipeline.SourceFile;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

public final class PipelineApp {

    public static void main(String[] args) throws Exception {
        Pipeline p = Pipeline.builder("Local readings").build();

        DatasetRef rows = p.sourceFile("Read readings", SourceFile.options()
                .path("/tmp/brokoli-quickstart/readings.json")
                .format("json"));
        rows.then(p.sinkFile("Write readings", SinkFile.options()
                .path("/tmp/brokoli-quickstart/readings-out.json")
                .format("json")));

        List<String> problems = p.validate();
        if (!problems.isEmpty()) {
            throw new IllegalStateException("pipeline is not valid: " + problems);
        }

        Files.writeString(Path.of("pipeline.json"), p.toJson());
        System.out.println("digest: " + p.digest());
    }
}
```

The builder's `builder("Local readings")` names the pipeline. Each node gets a name, as well as its options. `then` returns the node it points to, so edges read left to right. `p.validate()` lists problems that depend on the whole pipeline, such as a pipeline with no node to start with. An empty list means the builder found none. `p.toJson()` is the IR. `p.digest()` is the `sha256:` digest of the canonical rendering.

## Run the pipeline on a local core

Create the input file and a place for the output:

```sh
mkdir -p /tmp/brokoli-quickstart
printf '%s\n' '[{"sensor":"north","count":3},{"sensor":"south","count":5}]' \
  > /tmp/brokoli-quickstart/readings.json
```

Compile and run the builder:

```sh
mvn -q compile exec:java
```

It prints a digest and writes `pipeline.json`. That is the local dry run: the pipeline is built, checked and rendered without a server.

Start core in a directory outside your Maven project, since core writes its own data where it runs:

```sh
mkdir -p /tmp/brokoli-core
cd /tmp/brokoli-core
brokoli serve --api-key local-dev
```

It listens on `http://127.0.0.1:8080`. In another terminal, deploy the IR. Replace the API key if you started core with another one.

```sh
curl -sS -X POST http://127.0.0.1:8080/api/pipelines \
  -H "Authorization: Bearer local-dev" \
  -H "Content-Type: application/json" \
  --data @pipeline.json
```

The response holds the pipeline's `id`. Copy it, or capture it with `jq`:

```sh
PIPELINE_ID=$(curl -sS -X POST http://127.0.0.1:8080/api/pipelines \
  -H "Authorization: Bearer local-dev" \
  -H "Content-Type: application/json" \
  --data @pipeline.json | jq -r .id)
```

Start a run:

```sh
curl -sS -X POST "http://127.0.0.1:8080/api/pipelines/${PIPELINE_ID}/run" \
  -H "Authorization: Bearer local-dev" \
  -H "Content-Type: application/json" \
  -d '{}'
```

Core now runs the two nodes in order. When the run finishes, the sink writes the same rows to `/tmp/brokoli-quickstart/readings-out.json`:

```sh
cat /tmp/brokoli-quickstart/readings-out.json
```

You can also watch the run in core's UI at `http://127.0.0.1:8080`. A successful run, the output file and the node previews are the same evidence the UI shows for any other pipeline.

## Use a database source and sink

The quickstart above avoids external systems. The shape most pipelines use is a database source into a database sink. Create two connections in core's UI first, for example `shop` for the source and `warehouse` for the sink. Core shows each connection's id, which is what the builder takes.

```java
import dev.brokoli.pipeline.DatasetRef;
import dev.brokoli.pipeline.Pipeline;
import dev.brokoli.pipeline.SinkDb;
import dev.brokoli.pipeline.SourceDb;

public final class DatabasePipeline {

    public static void main(String[] args) {
        Pipeline p = Pipeline.builder("Paid orders").build();

        DatasetRef orders = p.sourceDb("Read orders", SourceDb.options()
                .connId("shop")
                .query("SELECT id, email, total FROM orders"));
        orders.then(p.sinkDb("Load paid orders", SinkDb.options()
                .connId("warehouse")
                .table("paid_orders")
                .upsert("id")
                .createTable(true)));

        System.out.println(p.toJson());
    }
}
```

`sourceDb` writes the query as the node's config. Core runs it on the connection when the run starts. `sinkDb` writes its input to the target table. `upsert("id")` matches rows on `id` and updates a matching row instead of appending a duplicate. `createTable(true)` lets the server create the table from the input's columns when it does not exist. Deploy this the same way: write `p.toJson()` to a file and POST it to `/api/pipelines`.

An API source into a database sink is the same shape:

```java
import dev.brokoli.pipeline.DatasetRef;
import dev.brokoli.pipeline.Pipeline;
import dev.brokoli.pipeline.SinkDb;
import dev.brokoli.pipeline.SourceApi;

public final class ApiPipeline {

    public static void main(String[] args) {
        Pipeline p = Pipeline.builder("API items").build();

        DatasetRef items = p.sourceApi("Fetch items", SourceApi.options()
                .url("https://api.example.com/items")
                .records("data.items"));
        items.then(p.sinkDb("Load items", SinkDb.options()
                .connId("warehouse")
                .table("items")
                .createTable(true)));

        System.out.println(p.toJson());
    }
}
```

`records("data.items")` tells core where the list of rows sits in the response body. Without it, core treats the body itself as the list. The [recipes](recipes.md) page shows pagination for endpoints that return one page at a time.

## When the pipeline has task nodes

A pipeline made only of sources, transforms and sinks deploys as a single IR document. A `task` node also references a task bundle by digest. In that case, upload each bundle from `p.taskBundles()` to `/api/task-bundles-v2/<digest>` before you POST the pipeline. The Maven plugin's end-to-end test does this, and the bundle API is the same one core's own CLI uses.
