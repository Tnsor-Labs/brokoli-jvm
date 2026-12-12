package dev.brokoli.examples.apitodatabase;

import dev.brokoli.pipeline.DatasetRef;
import dev.brokoli.pipeline.Pipeline;
import dev.brokoli.pipeline.SinkDb;
import dev.brokoli.pipeline.SourceApi;

import java.util.List;
import java.util.Map;

public final class ApiToDatabase {

    private ApiToDatabase() {
    }

    public static void main(String[] args) {
        Pipeline pipeline = Pipeline.builder("GitHub Issues to Warehouse")
                .description("Reads the open issues from GitHub and upserts them into a warehouse table.")
                .schedule("0 * * * *")
                .build();
        DatasetRef issues = pipeline.sourceApi("Fetch issues", SourceApi.options()
                .url("https://api.github.com/repos/Tnsor-Labs/brokoli-jvm/issues")
                .headers(Map.of("Accept", "application/vnd.github+json"))
                .params(Map.of("state", "open", "per_page", "100")));
        issues.then(pipeline.sinkDb("Load issues", SinkDb.options()
                .connId("warehouse")
                .table("github_issues")
                .upsert("number")
                .createTable(true)));
        print(pipeline);
    }

    private static void print(Pipeline pipeline) {
        List<String> problems = pipeline.validate();
        if (!problems.isEmpty()) {
            throw new IllegalStateException(String.join(System.lineSeparator(), problems));
        }
        System.out.println(pipeline.render());
        System.out.println("digest: " + pipeline.digest());
    }
}
