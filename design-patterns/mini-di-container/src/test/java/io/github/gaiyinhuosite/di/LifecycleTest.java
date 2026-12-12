package io.github.gaiyinhuosite.di;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.gaiyinhuosite.di.annotation.Inject;
import io.github.gaiyinhuosite.di.annotation.PostConstruct;
import io.github.gaiyinhuosite.di.annotation.PreDestroy;
import io.github.gaiyinhuosite.di.annotation.Prototype;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import org.junit.jupiter.api.Test;

class LifecycleTest {

    @Test
    void postConstructRunsDependencyFirstAndPreDestroyReversesIt() {
        MiniContainer container = new MiniContainer();
        container.register(Journal.class);
        container.register(Alpha.class);
        container.register(Beta.class);
        container.register(Gamma.class);

        Gamma gamma = container.get(Gamma.class);
        container.get(Gamma.class);

        assertEquals(List.of("init-alpha", "init-beta", "init-gamma"), gamma.journal.events);
        container.close();
        assertEquals(
                List.of("init-alpha", "init-beta", "init-gamma", "close-gamma", "close-beta", "close-alpha"),
                gamma.journal.events);
        container.close();
        assertEquals(6, gamma.journal.events.size());
    }

    @Test
    void superclassHooksRunAroundTheSubclass() {
        MiniContainer container = new MiniContainer();
        container.register(Journal.class);
        container.register(Child.class);

        Child child = container.get(Child.class);
        assertEquals(List.of("init-base", "init-child"), child.journal.events);
        container.close();
        assertEquals(List.of("init-base", "init-child", "close-child", "close-base"), child.journal.events);
    }

    @Test
    void hooksOnOneClassRunByNameAndCloseInReverse() {
        MiniContainer container = new MiniContainer();
        container.register(Journal.class);
        container.register(Named.class);

        Journal journal = container.get(Named.class).journal;
        assertEquals(List.of("a-init", "b-init"), journal.events);
        container.close();
        assertEquals(List.of("a-init", "b-init", "b-close", "a-close"), journal.events);
    }

    @Test
    void dependencyPostConstructFinishesBeforeTheDependentConstructorReturns() {
        MiniContainer container = new MiniContainer();
        container.register(Ready.class);
        container.register(After.class);

        assertTrue(container.get(After.class).sawReady);
    }

    @Test
    void prototypesAreCreatedAndDestroyedInReverse() {
        MiniContainer container = new MiniContainer();
        container.register(Journal.class);
        container.register(Sequencer.class);
        container.register(Ticket.class);

        Journal journal = container.get(Journal.class);
        assertNotSameTickets(container);
        assertEquals(List.of("init-1", "init-2"), journal.events);
        container.close();
        assertEquals(List.of("init-1", "init-2", "close-2", "close-1"), journal.events);
    }

    @Test
    void failedPostConstructDoesNotKeepTheBeanAndStillDestroysDependencies() {
        MiniContainer container = new MiniContainer();
        container.register(Journal.class);
        container.register(Alpha.class);
        container.register(Bad.class);

        assertThrows(IllegalStateException.class, () -> container.get(Bad.class));
        Journal journal = container.get(Journal.class);
        assertEquals(List.of("init-alpha"), journal.events);
        container.close();
        assertEquals(List.of("init-alpha", "close-alpha"), journal.events);
    }

    @Test
    void preDestroyContinuesAfterACallbackThrows() {
        MiniContainer container = new MiniContainer();
        container.register(Journal.class);
        container.register(Loud.class);
        container.register(Quiet.class);
        Journal journal = container.get(Journal.class);
        container.get(Loud.class);
        container.get(Quiet.class);

        IllegalStateException ex = assertThrows(IllegalStateException.class, container::close);

        assertEquals("loud", ex.getMessage());
        assertEquals(List.of("quiet", "loud"), journal.events);
    }

    @Test
    void getAfterCloseIsRejected() {
        MiniContainer container = new MiniContainer();
        container.register(Journal.class);
        container.get(Journal.class);
        container.close();

        ContainerException ex = assertThrows(ContainerException.class, () -> container.get(Journal.class));
        assertEquals("Container is closed", ex.getMessage());
    }

    @Test
    void suppliedInstanceSkipsLifecycle() {
        MiniContainer container = new MiniContainer();
        External external = new External();
        container.instance(External.class, external);

        assertSame(external, container.get(External.class));
        assertEquals(0, external.hooks);
        container.close();
        assertEquals(0, external.hooks);
    }

    private static void assertNotSameTickets(MiniContainer container) {
        Ticket first = container.get(Ticket.class);
        Ticket second = container.get(Ticket.class);
        assertNotSame(first, second);
        assertEquals(1, first.id);
        assertEquals(2, second.id);
    }

    static final class Journal {
        final List<String> events = new ArrayList<>();
    }

    static final class Alpha {
        final Journal journal;

        @Inject
        Alpha(Journal journal) {
            this.journal = journal;
        }

        @PostConstruct
        void init() {
            journal.events.add("init-alpha");
        }

        @PreDestroy
        void done() {
            journal.events.add("close-alpha");
        }
    }

    static final class Beta {
        final Journal journal;

        @Inject
        Beta(Journal journal, Alpha alpha) {
            this.journal = journal;
            Objects.requireNonNull(alpha);
        }

        @PostConstruct
        void init() {
            journal.events.add("init-beta");
        }

        @PreDestroy
        void done() {
            journal.events.add("close-beta");
        }
    }

    static final class Gamma {
        final Journal journal;

        @Inject
        Gamma(Journal journal, Beta beta) {
            this.journal = journal;
            Objects.requireNonNull(beta);
        }

        @PostConstruct
        void init() {
            journal.events.add("init-gamma");
        }

        @PreDestroy
        void done() {
            journal.events.add("close-gamma");
        }
    }

    static class Base {
        @Inject
        Journal journal;

        @PostConstruct
        void initBase() {
            journal.events.add("init-base");
        }

        @PreDestroy
        void closeBase() {
            journal.events.add("close-base");
        }
    }

    static final class Child extends Base {
        @PostConstruct
        void initChild() {
            journal.events.add("init-child");
        }

        @PreDestroy
        void closeChild() {
            journal.events.add("close-child");
        }
    }

    static final class Named {
        final Journal journal;

        @Inject
        Named(Journal journal) {
            this.journal = journal;
        }

        @PostConstruct
        void bInit() {
            journal.events.add("b-init");
        }

        @PostConstruct
        void aInit() {
            journal.events.add("a-init");
        }

        @PreDestroy
        void bClose() {
            journal.events.add("b-close");
        }

        @PreDestroy
        void aClose() {
            journal.events.add("a-close");
        }
    }

    static final class Ready {
        boolean ready;

        @PostConstruct
        void init() {
            ready = true;
        }
    }

    static final class After {
        final boolean sawReady;

        @Inject
        After(Ready ready) {
            this.sawReady = ready.ready;
        }
    }

    static final class Sequencer {
        private int n;

        int next() {
            n++;
            return n;
        }
    }

    @Prototype
    static final class Ticket {
        final Journal journal;
        final int id;

        @Inject
        Ticket(Journal journal, Sequencer sequencer) {
            this.journal = journal;
            this.id = sequencer.next();
        }

        @PostConstruct
        void init() {
            journal.events.add("init-" + id);
        }

        @PreDestroy
        void done() {
            journal.events.add("close-" + id);
        }
    }

    static final class Bad {
        @Inject
        Bad(Alpha alpha) {
            Objects.requireNonNull(alpha);
        }

        @PostConstruct
        void init() {
            throw new IllegalStateException("nope");
        }
    }

    static final class Loud {
        final Journal journal;

        @Inject
        Loud(Journal journal) {
            this.journal = journal;
        }

        @PreDestroy
        void done() {
            journal.events.add("loud");
            throw new IllegalStateException("loud");
        }
    }

    static final class Quiet {
        final Journal journal;

        @Inject
        Quiet(Journal journal) {
            this.journal = journal;
        }

        @PreDestroy
        void done() {
            journal.events.add("quiet");
        }
    }

    static final class External {
        int hooks;

        @PostConstruct
        void init() {
            hooks++;
        }

        @PreDestroy
        void done() {
            hooks++;
        }
    }
}
