package io.github.gaiyinhuosite.queue.handler;

public final class TaskTypes {

    public static final String ECHO = "echo";
    public static final String WEBHOOK_SIM = "webhook-sim";
    public static final String FAIL_N_TIMES = "fail-n-times";

    public static final String TYPE_PATTERN = "^[a-z][a-z0-9-]{0,63}$";
    public static final String IDEMPOTENCY_KEY_PATTERN = "^[A-Za-z0-9._:-]{1,200}$";

    public static final int MAX_ATTEMPTS = 50;
    public static final long MAX_INITIAL_DELAY_MS = 60_000L;

    private TaskTypes() {
    }
}
