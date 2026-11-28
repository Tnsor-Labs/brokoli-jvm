package dev.brokoli.pipeline;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/**
 * The options of a {@code contract_gate} node, which enforces an actually-fine data contract on its input: the
 * records the contract clears go on downstream, quarantined records are dropped, and a breach or a halt fails the
 * node once its evidence is recorded. The contract is its canonical IR, as a map:
 *
 * <pre>{@code
 * ContractGate.options().contract(Map.of(
 *         "ir_version", "1.0",
 *         "contract", Map.of("id", "orders", "version", "1"),
 *         "input", Map.of("kind", "record-stream"),
 *         "rules", List.of(rule)))
 * }</pre>
 *
 * <p>The pipeline refuses a contract without {@code ir_version}, {@code contract}, {@code input} or {@code rules}
 * when the node is added, as the Python SDK's {@code validate} does; the server decodes the rest and refuses an
 * invalid contract when the pipeline is saved. A {@code contract_gate} runs in no pool, as in the Python SDK.
 *
 * @param contract the contract's IR, empty unless set
 * @param node the options every node has, with no pool
 */
public record ContractGate(Map<String, Object> contract, NodeOptions node) implements WithNodeOptions<ContractGate> {

    /**
     * Creates the options, with a copy of the contract.
     *
     * @param contract the contract's IR
     * @param node the options every node has
     * @throws IllegalArgumentException if the node options have a pool
     * @throws NullPointerException if a value is {@code null}
     */
    public ContractGate {
        contract = Collections.unmodifiableMap(new LinkedHashMap<>(Objects.requireNonNull(contract, "contract")));
        Objects.requireNonNull(node, "node");
        node.pool().ifPresent(pool -> {
            throw new IllegalArgumentException("a contract_gate node runs in no pool, but its options have the pool "
                    + pool);
        });
    }

    /**
     * The default options: no contract yet, and {@link NodeOptions#defaults()}.
     *
     * @return the default options
     */
    public static ContractGate options() {
        return new ContractGate(Map.of(), NodeOptions.defaults());
    }

    /**
     * These options with another contract.
     *
     * @param contract the contract's IR, whose values are {@code null}, a {@code String}, a {@code Boolean}, an
     *        {@code Integer}, a {@code Long}, a {@code BigInteger}, a finite {@code Double}, a {@code List} of such
     *        values, or a {@code Map} from {@code String} to such values
     * @return the new options
     * @throws NullPointerException if the contract is {@code null}
     */
    public ContractGate contract(Map<String, ?> contract) {
        return new ContractGate(new LinkedHashMap<>(Objects.requireNonNull(contract, "contract")), node);
    }

    /**
     * These options with other options every node has.
     *
     * @param node the options every node has, with no pool
     * @return the new options
     * @throws IllegalArgumentException if the node options have a pool
     */
    @Override
    public ContractGate node(NodeOptions node) {
        return new ContractGate(contract, node);
    }
}
