package dev.brokoli.pipeline;

import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * The options of a {@code dbt} node, which runs a dbt command on a dbt project. Start from {@link #options()} and
 * change what differs:
 *
 * <pre>{@code
 * Dbt.options().command(DbtCommand.BUILD).select("marts").connId("warehouse").vars(Map.of("run_date", "2026-10-14"))
 * }</pre>
 *
 * <p>The server refuses an edge into a {@code dbt}, so the node reads no other node's output.
 *
 * @param command the command, {@link DbtCommand#RUN} unless set
 * @param projectDir the dbt project's directory, the server's working directory unless set
 * @param target the profile's target, if set
 * @param select the models the command selects, if set
 * @param profilesDir the directory of the project's {@code profiles.yml}, if set; it wins over a connection
 * @param vars the text passed to dbt's {@code --vars}, if set
 * @param connId the connection the server generates the dbt profile from, if set
 * @param targetSchema the schema of the profile generated from the connection, if set
 * @param outputModel the model whose table the node hands downstream when the command builds more than one, if set
 * @param node the options every node has
 */
public record Dbt(DbtCommand command, Optional<String> projectDir, Optional<String> target, Optional<String> select,
        Optional<String> profilesDir, Optional<String> vars, Optional<String> connId, Optional<String> targetSchema,
        Optional<String> outputModel, NodeOptions node) implements WithPool<Dbt> {

    /**
     * Creates the options.
     *
     * @param command the command
     * @param projectDir the project's directory, if set
     * @param target the target, if set
     * @param select the selected models, if set
     * @param profilesDir the profiles' directory, if set
     * @param vars the text of {@code --vars}, if set
     * @param connId the connection, if set
     * @param targetSchema the generated profile's schema, if set
     * @param outputModel the model handed downstream, if set
     * @param node the options every node has
     * @throws NullPointerException if a value is {@code null}
     */
    public Dbt {
        Objects.requireNonNull(command, "command");
        Objects.requireNonNull(projectDir, "projectDir");
        Objects.requireNonNull(target, "target");
        Objects.requireNonNull(select, "select");
        Objects.requireNonNull(profilesDir, "profilesDir");
        Objects.requireNonNull(vars, "vars");
        Objects.requireNonNull(connId, "connId");
        Objects.requireNonNull(targetSchema, "targetSchema");
        Objects.requireNonNull(outputModel, "outputModel");
        Objects.requireNonNull(node, "node");
    }

    /**
     * The default options: {@link DbtCommand#RUN} and {@link NodeOptions#defaults()}.
     *
     * @return the default options
     */
    public static Dbt options() {
        return new Dbt(DbtCommand.RUN, Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(),
                Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), NodeOptions.defaults());
    }

    /**
     * These options with another command.
     *
     * @param command the command, such as {@link DbtCommand#BUILD}
     * @return the new options
     */
    public Dbt command(DbtCommand command) {
        return new Dbt(command, projectDir, target, select, profilesDir, vars, connId, targetSchema, outputModel,
                node);
    }

    /**
     * These options with the dbt project's directory.
     *
     * @param projectDir the directory, such as {@code "/app/dbt"}
     * @return the new options
     */
    public Dbt projectDir(String projectDir) {
        return new Dbt(command, Optional.of(Objects.requireNonNull(projectDir, "projectDir")), target, select,
                profilesDir, vars, connId, targetSchema, outputModel, node);
    }

    /**
     * These options with the profile's target.
     *
     * @param target the target, such as {@code "prod"}
     * @return the new options
     */
    public Dbt target(String target) {
        return new Dbt(command, projectDir, Optional.of(Objects.requireNonNull(target, "target")), select,
                profilesDir, vars, connId, targetSchema, outputModel, node);
    }

    /**
     * These options with the models the command selects, in dbt's selection syntax.
     *
     * @param select the selection, such as {@code "staging.events marts.revenue"}
     * @return the new options
     */
    public Dbt select(String select) {
        return new Dbt(command, projectDir, target, Optional.of(Objects.requireNonNull(select, "select")),
                profilesDir, vars, connId, targetSchema, outputModel, node);
    }

    /**
     * These options with the directory of the project's {@code profiles.yml}, which wins over a connection.
     *
     * @param profilesDir the directory, such as {@code "/app/profiles"}
     * @return the new options
     */
    public Dbt profilesDir(String profilesDir) {
        return new Dbt(command, projectDir, target, select,
                Optional.of(Objects.requireNonNull(profilesDir, "profilesDir")), vars, connId, targetSchema,
                outputModel, node);
    }

    /**
     * These options with the variables passed to dbt's {@code --vars}, written as the Python SDK writes them: as
     * compact JSON with sorted keys and with every character outside ASCII escaped, and a {@link Double} as Python
     * writes a {@code float}, such as {@code 3.0} or {@code 1e-05}.
     *
     * @param vars the variables, whose values are {@code null}, a {@link String}, a {@link Boolean}, an
     *        {@link Integer}, a {@link Long}, a {@link java.math.BigInteger}, a finite {@link Double}, a
     *        {@link java.util.List} or a {@link Map} with {@link String} keys
     * @return the new options
     * @throws PipelineException if a value has no JSON form
     */
    public Dbt vars(Map<String, ?> vars) {
        Objects.requireNonNull(vars, "vars");
        return vars(PythonJson.dumps(JsonValues.of("vars", vars)));
    }

    /**
     * These options with the text passed to dbt's {@code --vars}, written as given.
     *
     * @param vars the text, such as {@code "{run_date: 2026-10-14}"}
     * @return the new options
     */
    public Dbt vars(String vars) {
        return new Dbt(command, projectDir, target, select, profilesDir,
                Optional.of(Objects.requireNonNull(vars, "vars")), connId, targetSchema, outputModel, node);
    }

    /**
     * These options with the connection the server generates the dbt profile from, unless a profiles directory is
     * set.
     *
     * @param connId the connection's id, such as {@code "warehouse"}
     * @return the new options
     */
    public Dbt connId(String connId) {
        return new Dbt(command, projectDir, target, select, profilesDir, vars,
                Optional.of(Objects.requireNonNull(connId, "connId")), targetSchema, outputModel, node);
    }

    /**
     * These options with the schema of the profile generated from the connection.
     *
     * @param targetSchema the schema, such as {@code "analytics"}
     * @return the new options
     */
    public Dbt targetSchema(String targetSchema) {
        return new Dbt(command, projectDir, target, select, profilesDir, vars, connId,
                Optional.of(Objects.requireNonNull(targetSchema, "targetSchema")), outputModel, node);
    }

    /**
     * These options with the model whose table the node hands downstream when the command builds more than one.
     *
     * @param outputModel the model, such as {@code "orders"}
     * @return the new options
     */
    public Dbt outputModel(String outputModel) {
        return new Dbt(command, projectDir, target, select, profilesDir, vars, connId, targetSchema,
                Optional.of(Objects.requireNonNull(outputModel, "outputModel")), node);
    }

    /**
     * These options with other options every node has.
     *
     * @param node the options every node has
     * @return the new options
     */
    @Override
    public Dbt node(NodeOptions node) {
        return new Dbt(command, projectDir, target, select, profilesDir, vars, connId, targetSchema, outputModel,
                node);
    }
}
