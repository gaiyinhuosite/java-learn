package io.github.gaiyinhuosite.actor;

import java.time.Duration;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * One actor, its mailbox, and the single dispatcher run that drains it.
 *
 * <p>Successful {@code preStart} calls and {@code postStop} calls are paired by generation. The
 * generation advances only after {@code preStart} returns, so a failed start never gets
 * {@code postStop}.
 */
final class ActorCell<T> implements Runnable {

    private static final System.Logger LOG = System.getLogger(ActorCell.class.getName());

    private final ActorSystem system;
    private final String name;
    private final String path;
    private final Props<T> props;
    private final MessageQueue<T> mailbox;
    private final LocalActorRef<T> ref;
    private final AtomicBoolean stopOnce = new AtomicBoolean();

    private ActorContext<T> context;
    private Actor<T> actor;
    private Envelope<T> current;
    private int generation = -1;
    private int closedGeneration = -1;
    private volatile boolean stopped;

    ActorCell(ActorSystem system, String name, Props<T> props, LocalActorRef<T> ref) {
        this.system = system;
        this.name = name;
        this.path = "/" + system.name() + "/" + name;
        this.props = props;
        this.mailbox = new MessageQueue<>(props.mailbox());
        this.ref = ref;
    }

    ActorSystem system() {
        return system;
    }

    String name() {
        return name;
    }

    String path() {
        return path;
    }

    boolean isTerminated() {
        return stopped;
    }

    int pendingMessages() {
        return mailbox.size();
    }

    void start() {
        context = new CellContext();
        mailbox.suspend();
        boolean startedOk = false;
        try {
            Actor<T> created = props.newActor();
            if (created == null) {
                throw new ActorInitializationException(path, "actor factory returned null");
            }
            actor = created;
            created.preStart(context);
            markStarted();
            startedOk = true;
        } catch (Exception ex) {
            restoreInterrupt(ex);
            throw ex instanceof ActorInitializationException initialization
                    ? initialization
                    : new ActorInitializationException(path, ex);
        } finally {
            if (!startedOk) {
                stopOnce.compareAndSet(false, true);
                stopped = true;
                deadLetterAll(mailbox.terminateAndDrain(), DeadLetter.TERMINATED);
            }
            if (mailbox.resume()) {
                system.execute(this);
            }
        }
    }

    void tell(T message, ActorRef<?> sender) {
        Objects.requireNonNull(message, "message");
        ActorRef<?> from = sender == null ? ActorRef.noSender() : sender;
        deliver(message, null, from);
    }

    <R> CompletableFuture<R> ask(T message, Duration timeout) {
        Objects.requireNonNull(message, "message");
        Objects.requireNonNull(timeout, "timeout");
        if (timeout.isZero() || timeout.isNegative()) {
            throw new IllegalArgumentException("timeout must be positive");
        }
        CompletableFuture<R> future = new CompletableFuture<>();
        deliver(message, future, ActorRef.noSender());
        if (future.isDone()) {
            return future;
        }
        ScheduledFuture<?> task = system.scheduleTimeout(timeout, () ->
                future.completeExceptionally(new AskTimeoutException(path, timeout)));
        future.whenComplete((value, error) -> task.cancel(false));
        return future;
    }

    void requestStop() {
        if (stopped) {
            return;
        }
        if (mailbox.enqueueStop()) {
            system.execute(this);
        }
    }

    void abandon() {
        shutdownCell();
    }

    @Override
    public void run() {
        try {
            while (!stopped) {
                Envelope<T> envelope = mailbox.take();
                if (envelope == null) {
                    return;
                }
                if (envelope.isStop()) {
                    shutdownCell();
                    return;
                }
                handle(envelope);
            }
        } catch (Throwable ex) {
            LOG.log(System.Logger.Level.ERROR, () -> "dispatcher failure in " + path, ex);
            shutdownCell();
        }
    }

    private void handle(Envelope<T> envelope) {
        current = envelope;
        try {
            actor.onReceive(context, envelope.message());
        } catch (Exception ex) {
            restoreInterrupt(ex);
            failAsk(ex);
            current = null;
            switch (strategy()) {
                case RESUME -> {
                    // The instance and its fields stay as they were.
                }
                case RESTART -> restart(ex);
                case STOP -> shutdownCell();
            }
        } finally {
            current = null;
        }
    }

    private void restart(Exception cause) {
        LOG.log(System.Logger.Level.DEBUG, () -> "restarting " + path, cause);
        callPostStopOnce();
        try {
            Actor<T> next = props.newActor();
            if (next == null) {
                throw new ActorInitializationException(path, "actor factory returned null");
            }
            actor = next;
            next.preStart(context);
            markStarted();
        } catch (Exception ex) {
            restoreInterrupt(ex);
            LOG.log(System.Logger.Level.DEBUG, () -> "restart failed for " + path, ex);
            closedGeneration = generation;
            shutdownCell();
        }
    }

    private SupervisorStrategy strategy() {
        SupervisorStrategy explicit = props.explicitSupervisor();
        if (explicit != null) {
            return explicit;
        }
        SupervisorStrategy chosen = actor.supervisorStrategy();
        return chosen == null ? SupervisorStrategy.RESTART : chosen;
    }

    private void shutdownCell() {
        if (!stopOnce.compareAndSet(false, true)) {
            return;
        }
        stopped = true;
        deadLetterAll(mailbox.terminateAndDrain(), DeadLetter.STOPPED);
        callPostStopOnce();
        system.unregister(this);
    }

    private void markStarted() {
        generation++;
    }

    private void callPostStopOnce() {
        if (actor == null || generation < 0 || closedGeneration == generation) {
            return;
        }
        closedGeneration = generation;
        try {
            actor.postStop(context);
        } catch (Exception ex) {
            restoreInterrupt(ex);
            LOG.log(System.Logger.Level.DEBUG, () -> "postStop failed for " + path, ex);
        }
    }

    private void failAsk(Throwable failure) {
        CompletableFuture<?> ask = current == null ? null : current.ask();
        if (ask != null) {
            ask.completeExceptionally(failure);
        }
    }

    private void deliver(T message, CompletableFuture<?> ask, ActorRef<?> sender) {
        Offer<T> offer = mailbox.offer(Envelope.user(message, ask, sender));
        switch (offer.status()) {
            case QUEUED -> {
                Envelope<T> evicted = offer.evicted();
                if (evicted != null) {
                    reject(evicted.message(), evicted.ask(), evicted.sender(), DeadLetter.DROPPED_OLDEST);
                }
                if (offer.schedule()) {
                    system.execute(this);
                }
            }
            case REJECTED -> {
                if (ask != null) {
                    ask.completeExceptionally(new MailboxFullException(path));
                } else {
                    throw new MailboxFullException(path);
                }
            }
            case DROPPED_NEW -> reject(message, ask, sender, DeadLetter.DROPPED_NEW);
            case TERMINATED -> reject(message, ask, sender, DeadLetter.TERMINATED);
        }
    }

    private void deadLetterAll(List<Envelope<T>> envelopes, String reason) {
        for (int i = 0; i < envelopes.size(); i++) {
            Envelope<T> envelope = envelopes.get(i);
            if (!envelope.isStop()) {
                reject(envelope.message(), envelope.ask(), envelope.sender(), reason);
            }
        }
    }

    private void reject(T message, CompletableFuture<?> ask, ActorRef<?> sender, String reason) {
        system.publish(new DeadLetter(message, path, sender.path(), reason));
        if (ask != null) {
            ask.completeExceptionally(failureFor(reason));
        }
    }

    private RuntimeException failureFor(String reason) {
        if (DeadLetter.TERMINATED.equals(reason) || DeadLetter.STOPPED.equals(reason)) {
            return new ActorTerminatedException(path);
        }
        return new MailboxFullException(path);
    }

    private static void restoreInterrupt(Exception exception) {
        if (exception instanceof InterruptedException) {
            Thread.currentThread().interrupt();
        }
    }

    private final class CellContext implements ActorContext<T> {

        @Override
        public ActorRef<T> self() {
            return ref;
        }

        @Override
        public ActorRef<?> sender() {
            Envelope<T> envelope = current;
            if (envelope == null) {
                return ActorRef.noSender();
            }
            return envelope.sender();
        }

        @Override
        public ActorSystem system() {
            return system;
        }

        @Override
        public void reply(Object value) {
            Envelope<T> envelope = current;
            if (envelope == null || envelope.ask() == null) {
                system.publish(new DeadLetter(value, path, sender().path(), DeadLetter.NO_ASK));
                return;
            }
            if (!Futures.complete(envelope.ask(), value)) {
                system.publish(new DeadLetter(value, path, sender().path(), DeadLetter.LATE_REPLY));
            }
        }

        @Override
        public void replyFailure(Throwable failure) {
            Objects.requireNonNull(failure, "failure");
            Envelope<T> envelope = current;
            if (envelope == null || envelope.ask() == null) {
                system.publish(new DeadLetter(failure, path, sender().path(), DeadLetter.NO_ASK));
                return;
            }
            if (!envelope.ask().completeExceptionally(failure)) {
                system.publish(new DeadLetter(failure, path, sender().path(), DeadLetter.LATE_REPLY));
            }
        }

        @Override
        public void stop() {
            requestStop();
        }
    }
}
