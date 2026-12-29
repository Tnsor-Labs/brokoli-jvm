package dev.brokoli.task;

import java.util.Map;

/**
 * What a task does besides returning its output, which a {@link Task} says with {@link Task#effects()}. It decides
 * whether the server may start the task again in the same run, which it does when the task fails and its node has
 * retries, and when the worker that runs the task dies.
 *
 * <p>Needs a server v0.35.1 or newer. An older one may start every task again, whatever it says here.
 */
public enum Effects {

    /**
     * The task changes nothing outside of its output, so it may be started again.
     */
    PURE,

    /**
     * The task changes another system and sends it {@link #idempotencyKey()}, so that the system makes the change
     * once. It may be started again.
     */
    IDEMPOTENT_WITH_KEY,

    /**
     * The task must not run twice, so a run starts it once. If it fails or its worker dies after that, the run fails.
     * What fails before the task has started may still be tried again. A task that runs once per item of a collection
     * is started once for each item. When a person resumes the run from this task, it is started again.
     */
    NON_IDEMPOTENT;

    private static final String KEY_VARIABLE = "BROKOLI_EFFECT_IDEMPOTENCY_KEY";

    /**
     * The key an {@link #IDEMPOTENT_WITH_KEY} task sends to the system it changes. It is the same every time the
     * server starts the task in one run, and differs between runs, between nodes and between the items of a
     * collection the task runs once per item of. A run that a person resumes is a new run, with a new key.
     *
     * <p>A task that makes more than one change adds something of its own to the key for each, such as the id of the
     * row, because a system that takes a key makes one change per key.
     *
     * <p>There is a key only while a server runs the task. A test calls the code that makes the change with a key of
     * its own.
     *
     * @return the key, 64 hexadecimal digits
     * @throws IllegalStateException if there is no key, because the task does not say
     *         {@code @Task(effects = Effects.IDEMPOTENT_WITH_KEY)}, the server is older than v0.35.1, or no server
     *         runs the task
     */
    public static String idempotencyKey() {
        return idempotencyKey(System.getenv());
    }

    static String idempotencyKey(Map<String, String> environment) {
        String key = environment.get(KEY_VARIABLE);
        if (key == null || key.isBlank()) {
            throw new IllegalStateException("there is no idempotency key: " + KEY_VARIABLE + " is not set; a task gets"
                    + " one when it is declared with @Task(effects = Effects.IDEMPOTENT_WITH_KEY) and runs on a Brokoli"
                    + " server v0.35.1 or newer");
        }
        return key;
    }
}
