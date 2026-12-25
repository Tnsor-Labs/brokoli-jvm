package dev.brokoli.pipeline;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class SqlReferencesTest {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    @ParameterizedTest
    @CsvSource(delimiter = '|', quoteCharacter = '~', value = {
            "WHERE name LIKE '%${param.name}%'             | ${param.name}",
            "WHERE name = 'x${param.name}'                 | ${param.name}",
            "WHERE name = '${param.name}x'                 | ${param.name}",
            "WHERE name = '${param.first}${param.last}'    | ${param.first}",
            "WHERE name = 'it''s ${param.name}'            | ${param.name}",
            "WHERE name = '''${param.name}'''              | ${param.name}",
            "WHERE name = N'x${param.name}'                | ${param.name}",
            "WHERE name = E'x${param.name}'                | ${param.name}",
            "WHERE name = 'x${param.name}                  | ${param.name}",
            "WHERE name = '${param.name}                   | ${param.name}",
            "WHERE name = 'x${param.}'                     | ${param.}",
            "WHERE name = \"x${param.name}\"               | ${param.name}",
            "WHERE a = '${param.a}' AND b = 'x${param.b}'  | ${param.b}",
            "SELECT 1 /* a */ WHERE b = 'x${param.b}'      | ${param.b}",
            "SELECT ${param.a}, 'x${param.b}'              | ${param.b}"})
    void refusesAReferenceInsideALongerLiteral(String query, String reference) {
        String reason = "the query has " + reference + " inside a longer literal, where its value cannot be bound;"
                + " build the value outside the literal, such as CONCAT('%', '" + reference + "', '%')";

        assertRefused(query, reason);
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', quoteCharacter = '~', value = {
            "SELECT * FROM `${param.table}`                | ${param.table}",
            "SELECT * FROM `orders_${param.year}`          | ${param.year}",
            "SELECT `a``${param.column}` FROM t            | ${param.column}",
            "SELECT * FROM `${param.table}                 | ${param.table}"})
    void refusesAReferenceInBackticks(String query, String reference) {
        assertRefused(query, "the query has " + reference + " as a name in backticks, and a database cannot bind a"
                + " table or column name; write a fixed name, or a workspace variable such as ${var.table}");
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "SELECT 1",
            "",
            "'",
            "WHERE name = '${param.name}'",
            "WHERE name = N'${param.name}' OR name = E'${param.name}'",
            "WHERE name = \"${param.name}\"",
            "SELECT * FROM \"it's\" WHERE name = '${param.name}'",
            "SELECT * FROM `it's` WHERE name = '${param.name}'",
            "SELECT 'it''s', '' FROM t WHERE name = '${param.name}'",
            "WHERE amount > ${param.min} LIMIT ${param.limit}",
            "WHERE name LIKE CONCAT('%', '${param.name}', '%')",
            "WHERE name = '${param.name|default:'a'}'",
            "SELECT ${param.name|default:'a'}, 'b'",
            "SELECT ${param.name|default:it's}, ${param.limit}, 'b'",
            "SELECT 1 -- 'x${param.name}'",
            "SELECT 1 -- it's\nWHERE name = '${param.name}'",
            "SELECT 1 /* 'x${param.name}' */ WHERE name = '${param.name}'",
            "SELECT 1 /* it's */ WHERE name = '${param.name}'",
            "SELECT 1 /*/ 'x${param.name}' */",
            "SELECT 1 /* 'x${param.name}'",
            "WHERE name = 'x${var.name}' AND day = 'x${run.id}'",
            "WHERE name = 'x${param.name'",
            "SELECT 4 - 2, 4 / 2, '$1', $1"})
    void writesAQueryTheServerCanBindOrOneOnlyTheDatabaseCanRefuse(String query) {
        Pipeline p = Pipeline.builder("Shop").build();

        p.sourceDb("Orders", SourceDb.options().query(query).connId("shop"));
        p.migrate("Copy", Migrate.options().query(query).table("orders"));

        assertThat(JSON.readTree(p.toJson()).path("nodes")).extracting(node -> node.path("config"))
                .extracting(config -> config.has("query") ? config.path("query") : config.path("source_query"))
                .extracting(written -> written.stringValue())
                .containsExactly(query, query);
    }

    @Test
    void refusesAnItemReferenceInsideALongerLiteralOfANodeThatRunsOncePerItem() {
        Pipeline p = Pipeline.builder("Shop").build();
        DatasetRef regions = p.sourceDb("Regions", SourceDb.options().query("SELECT id FROM regions").connId("shop"));
        String before = p.toJson();
        SourceDb options = SourceDb.options().connId("shop").map(NodeMap.over(regions));

        assertThatThrownBy(() -> p.sourceDb("Orders", options.query("SELECT * FROM o WHERE region = 'eu-${item.id}'")))
                .isInstanceOf(PipelineException.class)
                .hasMessageStartingWith("source_db Orders: the query has ${item.id} inside a longer literal");
        assertThat(p.toJson()).isEqualTo(before);

        p.sourceDb("Orders", options.query("SELECT * FROM o WHERE region = '${item.id}'"));
        assertThat(JSON.readTree(p.toJson()).path("nodes")).hasSize(2);
    }

    @Test
    void refusesAReferenceInTheTableOfACdcBecauseItIsReadWithAQuery() {
        Pipeline p = Pipeline.builder("Shop").build();

        assertThatThrownBy(() -> p.migrate("Copy", Migrate.options().cdc("`${param.table}`", "id").table("orders")))
                .isInstanceOf(PipelineException.class)
                .hasMessageStartingWith("migrate Copy: the query has ${param.table} as a name in backticks");
    }

    private static void assertRefused(String query, String reason) {
        Pipeline p = Pipeline.builder("Shop").build();
        String before = p.toJson();

        assertThatThrownBy(() -> p.sourceDb("Orders", SourceDb.options().query(query).connId("shop")))
                .isInstanceOf(PipelineException.class)
                .hasMessage("source_db Orders: " + reason);
        assertThatThrownBy(() -> p.migrate("Copy", Migrate.options().query(query).table("orders")))
                .isInstanceOf(PipelineException.class)
                .hasMessage("migrate Copy: " + reason);
        assertThat(p.toJson()).isEqualTo(before);
    }
}
