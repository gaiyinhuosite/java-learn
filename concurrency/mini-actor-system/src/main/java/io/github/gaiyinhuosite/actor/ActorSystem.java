package io.github.gaiyinhuosite.actor;

import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * A flat group of actors sharing one fixed dispatcher. There is no parent supervision tree: each
 * actor applies its own {@link SupervisorStrategy}.
 *
 * <p>Dispatcher threads are daemons. {@link #close()} still waits until every actor has stopped.
 * Do not call {@link #awaitTermination} from an actor thread, and do not block an actor waiting
 * for another actor unless the dispatcher has a free thread to run that other actor.
 */
public final class ActorSystem implements AutoCloseable {

    private static final System.Logger LOG = System.getLogger(ActorSystem.class.getName());
    private static final Duration CLOSE_TIMEOUT = Duration.ofSeconds(30);

    private final String name;
    private final int parallelism;
    private final String threadPrefix;
    private final ExecutorService dispatcher;
    private final ScheduledExecutorService timeouts;
    private final ReentrantLock registryLock = new ReentrantLock();
    private final Map<String, ActorCell<?>> actors = new LinkedHashMap<>();
    private final CopyOnWriteArrayList<Consumer<DeadLetter>> deadLetterListeners = new CopyOnWriteArrayList<>();
    private final AtomicBoolean shutdownRequested = new AtomicBoolean();
    private final AtomicBoolean dispatchStopped = new AtomicBoolean();
    private final CompletableFuture<Void> terminated = new CompletableFuture<>();
    private final DeadLetterRef deadLetters = new DeadLetterRef();

    private ActorSystem(String name, int parallelism) {
        this.name = name;
        this.parallelism = parallelism;
        this.threadPrefix = "actor-system-" + name + "-";
        this.dispatcher = newDispatcher(threadPrefix, parallelism);
        this.timeouts = newTimeouts(threadPrefix);
    }

    public static ActorSystem create(String name) {
        return create(name, Math.max(1, Runtime.getRuntime().availableProcessors()));
    }

    public static ActorSystem create(String name, int parallelism) {
        checkName(name, "system name");
        if (parallelism < 1) {
            throw new IllegalArgumentException("parallelism must be at least 1");
        }
        ActorSystem system = new ActorSystem(name, parallelism);
        system.deadLetters.attach(system);
        return system;
    }

    public String name() {
        return name;
    }

    public int parallelism() {
        return parallelism;
    }

    /** Accepts any message and publishes it as a dead letter. */
    public ActorRef<Object> deadLetters() {
        return deadLetters;
    }

    public <T> ActorRef<T> actorOf(Supplier<Actor<T>> factory, String name) {
        return actorOf(Props.create(factory), name);
    }

    /**
     * Creates an actor and runs {@code preStart} on this thread. Returns only after {@code preStart}
     * has finished. The name is unique and must not contain {@code '/'}.
     */
    public <T> ActorRef<T> actorOf(Props<T> props, String actorName) {
        Objects.requireNonNull(props, "props");
        checkName(actorName, "actor name");
        LocalActorRef<T> ref = new LocalActorRef<>();
        ActorCell<T> cell = new ActorCell<>(this, actorName, props, ref);
        ref.bind(cell);
        registryLock.lock();
        try {
            if (shutdownRequested.get()) {
                throw new IllegalStateException("actor system is shutting down");
            }
            if (actors.containsKey(actorName)) {
                throw new IllegalArgumentException("duplicate actor name: " + actorName);
            }
            actors.put(actorName, cell);
        } finally {
            registryLock.unlock();
        }
        try {
            cell.start();
        } catch (Throwable ex) {
            unregister(cell);
            throw ex;
        }
        return ref;
    }

    /**
     * Stops the actor after the messages already in its mailbox. The ref must belong to this
     * system.
     */
    public void stop(ActorRef<?> ref) {
        Objects.requireNonNull(ref, "ref");
        if (!(ref instanceof LocalActorRef<?> local)) {
            throw new IllegalArgumentException("actor is not from this system: " + ref.path());
        }
        ActorCell<?> cell = local.cell();
        if (cell.system() != this) {
            throw new IllegalArgumentException("actor is not from this system: " + ref.path());
        }
        cell.requestStop();
    }

    public void subscribeDeadLetters(Consumer<DeadLetter> listener) {
        deadLetterListeners.add(Objects.requireNonNull(listener, "listener"));
    }

    public void unsubscribeDeadLetters(Consumer<DeadLetter> listener) {
        deadLetterListeners.remove(Objects.requireNonNull(listener, "listener"));
    }

    /**
     * Enqueues a stop signal on every live actor. Messages already queued are handled first.
     * New actors are rejected. A second call does nothing.
     */
    public void shutdown() {
        List<ActorCell<?>> snapshot;
        registryLock.lock();
        try {
            if (!shutdownRequested.compareAndSet(false, true)) {
                return;
            }
            snapshot = new ArrayList<>(actors.values());
        } finally {
            registryLock.unlock();
        }
        if (snapshot.isEmpty()) {
            finishDispatcher();
            return;
        }
        for (ActorCell<?> cell : snapshot) {
            cell.requestStop();
        }
    }

    /**
     * Waits until {@link #shutdown()} has stopped every actor and the dispatcher threads have
     * exited. Returns false on timeout.
     *
     * @throws IllegalStateException if {@link #shutdown()} was not called, or if this is a
     *     dispatcher thread
     */
    public boolean awaitTermination(Duration timeout) throws InterruptedException {
        Objects.requireNonNull(timeout, "timeout");
        if (timeout.isNegative()) {
            throw new IllegalArgumentException("timeout must not be negative");
        }
        if (isDispatcherThread()) {
            throw new IllegalStateException("awaitTermination must not run on an actor thread");
        }
        if (!shutdownRequested.get() && !dispatchStopped.get()) {
            throw new IllegalStateException("shutdown() was not called");
        }
        long nanos = timeout.toNanos();
        long start = System.nanoTime();
        try {
            terminated.get(nanos, TimeUnit.NANOSECONDS);
        } catch (TimeoutException ex) {
            return false;
        } catch (ExecutionException ex) {
            throw new IllegalStateException("actor system termination failed", ex.getCause());
        }
        long left = Math.max(0L, nanos - (System.nanoTime() - start));
        if (!dispatcher.awaitTermination(left, TimeUnit.NANOSECONDS)) {
            return false;
        }
        left = Math.max(0L, nanos - (System.nanoTime() - start));
        return timeouts.awaitTermination(left, TimeUnit.NANOSECONDS);
    }

    /** True after {@link #awaitTermination} has observed a finished dispatcher. */
    public boolean isTerminated() {
        return terminated.isDone() && dispatcher.isTerminated() && timeouts.isTerminated();
    }

    @Override
    public void close() {
        shutdown();
        boolean finished;
        try {
            finished = awaitTermination(CLOSE_TIMEOUT);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("interrupted while closing actor system " + name, ex);
        }
        if (!finished) {
            throw new IllegalStateException("actor system did not terminate in 30s: " + name);
        }
    }

    void execute(ActorCell<?> cell) {
        try {
            dispatcher.execute(cell);
        } catch (RejectedExecutionException ex) {
            cell.abandon();
        }
    }

    ScheduledFuture<?> scheduleTimeout(Duration delay, Runnable task) {
        return timeouts.schedule(task, delay.toNanos(), TimeUnit.NANOSECONDS);
    }

    void publish(DeadLetter letter) {
        for (Consumer<DeadLetter> listener : deadLetterListeners) {
            try {
                listener.accept(letter);
            } catch (RuntimeException ex) {
                LOG.log(System.Logger.Level.DEBUG, () -> "dead letter listener failed", ex);
            }
        }
    }

    void unregister(ActorCell<?> cell) {
        boolean finish;
        registryLock.lock();
        try {
            actors.remove(cell.name(), cell);
            finish = shutdownRequested.get() && actors.isEmpty();
        } finally {
            registryLock.unlock();
        }
        if (finish) {
            finishDispatcher();
        }
    }

    private void finishDispatcher() {
        if (!dispatchStopped.compareAndSet(false, true)) {
            return;
        }
        dispatcher.shutdown();
        timeouts.shutdownNow();
        terminated.complete(null);
    }

    private boolean isDispatcherThread() {
        return Thread.currentThread().getName().startsWith(threadPrefix);
    }

    static void checkName(String name, String label) {
        Objects.requireNonNull(name, label);
        if (name.isBlank()) {
            throw new IllegalArgumentException(label + " must not be blank");
        }
        if (name.indexOf('/') >= 0) {
            throw new IllegalArgumentException(label + " must not contain '/'");
        }
    }

    private static ExecutorService newDispatcher(String threadPrefix, int parallelism) {
        AtomicInteger ids = new AtomicInteger();
        return Executors.newFixedThreadPool(parallelism, runnable -> {
            Thread thread = new Thread(runnable, threadPrefix + ids.incrementAndGet());
            thread.setDaemon(true);
            return thread;
        });
    }

    private static ScheduledExecutorService newTimeouts(String threadPrefix) {
        return Executors.newSingleThreadScheduledExecutor(runnable -> {
            Thread thread = new Thread(runnable, threadPrefix + "timeout");
            thread.setDaemon(true);
            return thread;
        });
    }
}
