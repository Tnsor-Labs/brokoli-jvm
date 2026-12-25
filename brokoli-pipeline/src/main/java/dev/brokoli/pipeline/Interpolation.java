package dev.brokoli.pipeline;

import java.util.Objects;
import java.util.regex.Pattern;

/**
 * The references the server resolves in a node's config when the node runs, written as {@code ${namespace.name}}.
 * A reference is a {@code String}, so it goes in any text a node takes, whole or inside a larger value:
 *
 * <pre>{@code
 * SourceApi.options()
 *         .url("https://api.example.com/orders/" + Interpolation.param("day"))
 *         .headers(Map.of("X-Api-Key", Interpolation.secret("items_key")))
 * }</pre>
 *
 * <p>The IR holds the reference, never the value. A name has only letters, digits, dots, dashes and underscores, as
 * in the Python and TypeScript SDKs.
 */
public final class Interpolation {

    private static final Pattern NAME = Pattern.compile("[A-Za-z0-9_.\\-]+");

    private Interpolation() {
    }

    /**
     * A reference to a secret, which the server reads from its {@code BROKOLI_SECRET_<NAME>} environment variable.
     *
     * @param name the secret's name, such as {@code "items_key"}
     * @return the reference, such as {@code "${secret.items_key}"}
     * @throws IllegalArgumentException if the name is empty or has another character
     * @throws NullPointerException if the name is {@code null}
     */
    public static String secret(String name) {
        return reference("secret", "secret", name);
    }

    /**
     * A reference to a parameter of the run, such as one given with {@code brokoli run --param since=2026-01-01}.
     * The script of a {@code code} node cannot hold one: the server refuses it, because whoever starts a run would
     * choose the code. A query takes one only where {@link SourceDb#query(String)} says.
     *
     * @param name the parameter's name, such as {@code "since"}
     * @return the reference, such as {@code "${param.since}"}
     * @throws IllegalArgumentException if the name is empty or has another character
     * @throws NullPointerException if the name is {@code null}
     */
    public static String param(String name) {
        return reference("param", "param", name);
    }

    /**
     * A reference to a variable stored on the server for the run's workspace.
     *
     * @param name the variable's name, such as {@code "region"}
     * @return the reference, such as {@code "${var.region}"}
     * @throws IllegalArgumentException if the name is empty or has another character
     * @throws NullPointerException if the name is {@code null}
     */
    public static String variable(String name) {
        return reference("variable", "var", name);
    }

    /**
     * A reference to an environment variable of the server, which resolves only when the server's
     * {@code BROKOLI_PIPELINE_ENV_ALLOW} lists it.
     *
     * @param name the environment variable's name, such as {@code "REGION"}
     * @return the reference, such as {@code "${env.REGION}"}
     * @throws IllegalArgumentException if the name is empty or has another character
     * @throws NullPointerException if the name is {@code null}
     */
    public static String env(String name) {
        return reference("environment variable", "env", name);
    }

    private static String reference(String what, String namespace, String name) {
        Objects.requireNonNull(name, "name");
        if (name.isEmpty()) {
            throw new IllegalArgumentException("a reference to " + (what.startsWith("e") ? "an " : "a ") + what
                    + " needs a name");
        }
        if (!NAME.matcher(name).matches()) {
            throw new IllegalArgumentException("the " + what + " name " + name + " may contain only letters, digits,"
                    + " dots, dashes and underscores");
        }
        return "${" + namespace + "." + name + "}";
    }
}
