package dev.brokoli.pipeline;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ContractGateTest {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    @Test
    void writesTheContractThenTheRetriesAndTimeoutAsThePythonSdkDoes() {
        Pipeline p = Pipeline.builder("Orders").build();
        DatasetRef orders = p.sourceDb("Orders", SourceDb.options().query("SELECT * FROM orders"));

        DatasetRef cleared = p.contractGate("Orders contract", orders, ContractGate.options()
                .contract(contract())
                .retries(1)
                .timeout(Duration.ofSeconds(60)));

        JsonNode ir = JSON.readTree(p.toJson());
        assertThat(cleared.nodeId()).isEqualTo("orders_contract_1");
        assertThat(ir.path("nodes").get(1).path("config").toString()).isEqualTo("""
                {"contract":{"ir_version":"1.0","contract":{"id":"orders","version":"1"},\
                "input":{"kind":"record-stream"},"rules":[{"id":"email-valid","kind":"record","path":"$.email",\
                "predicate":{"op":"format","format":"email"}}]},"max_retries":1,"retry_backoff":"exponential",\
                "timeout":60}""");
        assertThat(ir.path("nodes").get(1).path("capabilities").toString()).isEqualTo("""
                ["compute"]""");
        assertThat(ir.path("edges").toString()).isEqualTo("""
                [{"from":"orders_1","to":"orders_contract_1"}]""");
        assertThat(CoreSchema.pipelineErrors(p.toJson())).isEmpty();
    }

    @Test
    void refusesAContractWithoutTheKeysOfAnActuallyFineContract() {
        Pipeline p = Pipeline.builder("Orders").build();
        Map<String, Object> partial = new LinkedHashMap<>(contract());
        partial.remove("input");
        partial.remove("rules");

        assertThatThrownBy(() -> p.contractGate("Orders contract", ContractGate.options().contract(partial)))
                .isInstanceOf(PipelineException.class)
                .hasMessage("contract_gate Orders contract: contract is missing input, rules; an actually-fine"
                        + " contract has ir_version, contract, input and rules");
        assertThatThrownBy(() -> p.contractGate("Orders contract", ContractGate.options()))
                .isInstanceOf(PipelineException.class)
                .hasMessage("contract_gate Orders contract: contract is missing ir_version, contract, input, rules;"
                        + " an actually-fine contract has ir_version, contract, input and rules");
        assertThat(JSON.readTree(p.toJson()).path("nodes")).isEmpty();
    }

    @Test
    void refusesASecondInputAndTakesTheSameOneTwice() {
        Pipeline p = Pipeline.builder("Orders").build();
        DatasetRef orders = p.sourceDb("Orders", SourceDb.options().query("SELECT * FROM orders"));
        DatasetRef others = p.sourceDb("Others", SourceDb.options().query("SELECT * FROM others"));
        DatasetRef cleared = orders.then(p.contractGate("Check", ContractGate.options().contract(contract())));
        String before = p.toJson();

        assertThatThrownBy(() -> others.then(cleared))
                .isInstanceOf(PipelineException.class)
                .hasMessage("the edge others_1 -> check_1 is one too many: node check_1 (type contract_gate) takes"
                        + " exactly 1 input, and it already has orders_1");
        orders.then(cleared);
        assertThat(p.toJson()).isEqualTo(before);
    }

    @Test
    void validateReportsOneWithNoInputUnlessItIsTheFirstNodeOfAGroup() {
        Pipeline p = Pipeline.builder("Orders").build();
        DatasetRef orders = p.sourceDb("Orders", SourceDb.options().query("SELECT * FROM orders"));
        p.group("Per order", Group.options(NodeMap.over(orders)),
                g -> g.contractGate("Each", ContractGate.options().contract(contract())));
        assertThat(p.validate()).isEmpty();

        DatasetRef check = p.contractGate("Check", ContractGate.options().contract(contract()));
        check.then(p.sinkFile("Write", SinkFile.options().path("/out/orders.csv")));
        assertThat(p.validate()).containsExactly(
                "node check_1 has no input, and the server refuses a contract_gate without exactly one");

        orders.then(check);
        assertThat(p.validate()).isEmpty();
    }

    @Test
    void refusesAContractValueWithNoJsonForm() {
        Map<String, Object> contract = new LinkedHashMap<>(contract());
        contract.put("input", Map.of("kind", Duration.ZERO));

        assertThatThrownBy(() -> Pipeline.builder("Orders").build()
                .contractGate("Orders contract", ContractGate.options().contract(contract)))
                .isInstanceOf(PipelineException.class)
                .hasMessage("contract_gate Orders contract: contract.input.kind is a java.time.Duration; a JSON value"
                        + " is null, a String, a Boolean, an Integer, a Long, a BigInteger, a finite Double, a List, or"
                        + " a Map with String keys");
    }

    @Test
    void keepsACopyOfTheContract() {
        Map<String, Object> contract = new LinkedHashMap<>(contract());
        ContractGate options = ContractGate.options().contract(contract);

        contract.clear();

        assertThat(options.contract()).containsOnlyKeys("ir_version", "contract", "input", "rules");
        assertThatThrownBy(() -> options.contract().clear()).isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void refusesAPool() {
        assertThatThrownBy(() -> ContractGate.options().node(NodeOptions.defaults().pool("gates")))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("a contract_gate node runs in no pool, but its options have the pool gates");
    }

    private static Map<String, Object> contract() {
        Map<String, Object> contract = new LinkedHashMap<>();
        contract.put("ir_version", "1.0");
        contract.put("contract", orderedMap("id", "orders", "version", "1"));
        contract.put("input", Map.of("kind", "record-stream"));
        Map<String, Object> rule = new LinkedHashMap<>();
        rule.put("id", "email-valid");
        rule.put("kind", "record");
        rule.put("path", "$.email");
        rule.put("predicate", orderedMap("op", "format", "format", "email"));
        contract.put("rules", List.of(rule));
        return contract;
    }

    private static Map<String, Object> orderedMap(String firstKey, Object first, String secondKey, Object second) {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put(firstKey, first);
        map.put(secondKey, second);
        return map;
    }
}
