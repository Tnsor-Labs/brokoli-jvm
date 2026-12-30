package dev.brokoli.pipeline;

/**
 * What a node of a {@link Plugin} does, as the plugin declares it.
 */
public enum PluginKind {

    /**
     * It reads a stream of the plugin.
     */
    SOURCE,

    /**
     * It writes its input to a stream of the plugin.
     */
    SINK,

    /**
     * It makes a new output from its input.
     */
    TRANSFORM,

    /**
     * It does something, such as starting a job in another system, with or without an input.
     */
    ACTION
}
