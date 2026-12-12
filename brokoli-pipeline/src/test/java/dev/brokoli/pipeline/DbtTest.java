package dev.brokoli.pipeline;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.time.Duration;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class DbtTest {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    @Test
    void writesItsOptionsInThePythonSdksOrderWithTheVarsAsSortedCompactJson() {
        Map<String, Object> vars = new LinkedHashMap<>();
        vars.put("b", 1);
        vars.put("a", "x");
        Pipeline p = Pipeline.builder("Models").build();

        p.dbt("Models", Dbt.options()
                .pool("dwh")
                .timeout(Duration.ofSeconds(600))
                .retryDelay(Duration.ofMillis(2000))
                .retries(1)
                .outputModel("orders")
                .targetSchema("analytics")
                .connId("dwh")
                .vars(vars)
                .profilesDir("/p")
                .select("marts")
                .target("prod")
                .projectDir("/app/dbt")
                .command(DbtCommand.BUILD));

        assertThat(node(p).path("config").toString()).isEqualTo("""
                {"command":"build","project_dir":"/app/dbt","target":"prod","select":"marts","profiles_dir":"/p",\
                "vars":"{\\"a\\":\\"x\\",\\"b\\":1}","conn_id":"dwh","target_schema":"analytics",\
                "output_model":"orders","max_retries":1,"retry_backoff":"exponential","retry_delay":2000,\
                "timeout":600,"pool":"dwh"}""");
        assertThat(CoreSchema.pipelineErrors(p.toJson())).isEmpty();
    }

    @Test
    void runsByDefaultAsASourceAsThePythonSdkDoes() {
        Pipeline p = Pipeline.builder("Models").build();

        p.dbt("Default", Dbt.options());

        assertThat(node(p).path("config").toString()).isEqualTo("""
                {"command":"run"}""");
        assertThat(node(p).path("capabilities").toString()).isEqualTo("""
                ["source","dataset-output"]""");
    }

    @Test
    void writesEachCommandTheServerRuns() {
        Map<DbtCommand, String> commands = Map.of(DbtCommand.RUN, "run", DbtCommand.TEST, "test", DbtCommand.BUILD,
                "build", DbtCommand.SEED, "seed", DbtCommand.SNAPSHOT, "snapshot", DbtCommand.COMPILE, "compile",
                DbtCommand.LS, "ls");

        assertThat(commands).hasSize(DbtCommand.values().length);
        commands.forEach((command, written) -> {
            Pipeline p = Pipeline.builder("Models").build();
            p.dbt("Models", Dbt.options().command(command));
            assertThat(node(p).path("config").path("command").stringValue()).isEqualTo(written);
        });
    }

    @Test
    void writesVarsGivenAsTextAsGiven() {
        Pipeline p = Pipeline.builder("Models").build();

        p.dbt("Models", Dbt.options().vars("{run_date: 2026-10-14}"));

        assertThat(node(p).path("config").path("vars").stringValue()).isEqualTo("{run_date: 2026-10-14}");
    }

    @Test
    void writesVarsGivenAsAMapAsThePythonSdksJsonDumps() {
        Map<String, Object> nested = new HashMap<>();
        nested.put("b", 2);
        nested.put("a", Arrays.asList(1, "x", null));
        Map<String, Object> vars = new HashMap<>();
        vars.put("run_date", "2026-10-14");
        vars.put("full_refresh", true);
        vars.put("nested", nested);
        vars.put("whole", 3.0);

        assertThat(Dbt.options().vars(vars).vars()).hasValue("""
                {"full_refresh":true,"nested":{"a":[1,"x",null],"b":2},"run_date":"2026-10-14","whole":3.0}""");
        assertThat(Dbt.options().vars(Map.of()).vars()).hasValue("{}");
    }

    @Test
    void refusesAVarThatHasNoJsonForm() {
        assertThatThrownBy(() -> Dbt.options().vars(Map.of("rate", 0.5f)))
                .isInstanceOf(PipelineException.class)
                .hasMessage("vars.rate is a java.lang.Float; a JSON value is null, a String, a Boolean, an Integer,"
                        + " a Long, a BigInteger, a finite Double, a List, or a Map with String keys");
        assertThatThrownBy(() -> Dbt.options().vars(Map.of("tags", List.of(Double.NaN))))
                .isInstanceOf(PipelineException.class)
                .hasMessageStartingWith("vars.tags[0] is NaN;");
    }

    @Test
    void refusesANullValue() {
        assertThatThrownBy(() -> Dbt.options().vars((Map<String, ?>) null))
                .isInstanceOf(NullPointerException.class)
                .hasMessage("vars");
        assertThatThrownBy(() -> Dbt.options().vars((String) null))
                .isInstanceOf(NullPointerException.class)
                .hasMessage("vars");
        assertThatThrownBy(() -> Dbt.options().command(null))
                .isInstanceOf(NullPointerException.class)
                .hasMessage("command");
        assertThatThrownBy(() -> Dbt.options().select(null))
                .isInstanceOf(NullPointerException.class)
                .hasMessage("select");
        assertThatThrownBy(() -> Pipeline.builder("Models").build().dbt(null, Dbt.options()))
                .isInstanceOf(NullPointerException.class)
                .hasMessage("name");
    }

    private static JsonNode node(Pipeline p) {
        return JSON.readTree(p.toJson()).path("nodes").get(0);
    }
}
