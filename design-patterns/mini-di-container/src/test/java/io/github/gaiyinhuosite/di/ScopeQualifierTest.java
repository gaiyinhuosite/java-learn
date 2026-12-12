package io.github.gaiyinhuosite.di;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.gaiyinhuosite.di.annotation.Inject;
import io.github.gaiyinhuosite.di.annotation.Prototype;
import io.github.gaiyinhuosite.di.annotation.Qualifier;
import io.github.gaiyinhuosite.di.annotation.Singleton;
import java.util.List;
import java.util.Objects;
import org.junit.jupiter.api.Test;

class ScopeQualifierTest {

    @Test
    void defaultScopeIsSingleton() {
        MiniContainer container = new MiniContainer();
        container.register(Plain.class);

        assertSame(container.get(Plain.class), container.get(Plain.class));
    }

    @Test
    void singletonIsCachedAndPrototypeIsNot() {
        MiniContainer container = new MiniContainer();
        container.register(Shared.class);
        container.register(Fresh.class);

        assertSame(container.get(Shared.class), container.get(Shared.class));
        assertNotSame(container.get(Fresh.class), container.get(Fresh.class));
    }

    @Test
    void prototypeReusesSingletonAndRebuildsPrototypeDependencies() {
        MiniContainer container = new MiniContainer();
        container.register(Shared.class);
        container.register(Fresh.class);
        container.register(Request.class);

        Request first = container.get(Request.class);
        Request second = container.get(Request.class);

        assertNotSame(first, second);
        assertSame(first.shared, second.shared);
        assertNotSame(first.fresh, second.fresh);
    }

    @Test
    void singletonCapturesOnePrototype() {
        MiniContainer container = new MiniContainer();
        container.register(Fresh.class);
        container.register(Holder.class);

        Holder holder = container.get(Holder.class);

        assertSame(holder, container.get(Holder.class));
        assertSame(holder.fresh, container.get(Holder.class).fresh);
        assertNotSame(holder.fresh, container.get(Fresh.class));
    }

    @Test
    void bothScopeAnnotationsAreRejected() {
        MiniContainer container = new MiniContainer();
        ContainerException ex = assertThrows(ContainerException.class, () -> container.register(Both.class));
        assertTrue(ex.getMessage().contains("both @Singleton and @Prototype"));
    }

    @Test
    void qualifierSelectsTheImplementation() {
        MiniContainer container = registerMessages();

        assertEquals("hi", container.get(Msg.class, "en").text());
        assertEquals("nihao", container.get(Msg.class, "zh").text());
        assertEquals("nihao", container.get(Greeter.class).msg.text());
        assertEquals("hi", container.get(Speaker.class).msg.text());
    }

    @Test
    void missingQualifierIsAmbiguousAndListsCandidates() {
        MiniContainer container = registerMessages();
        container.register(Chooser.class);

        AmbiguousBindingException top = assertThrows(AmbiguousBindingException.class, () -> container.get(Msg.class));
        assertEquals(Msg.class, top.type());
        assertNull(top.qualifier());
        assertNull(top.requiredBy());
        assertEquals(List.of("Chinese#zh", "English#en"), top.candidates());

        AmbiguousBindingException nested = assertThrows(AmbiguousBindingException.class, () -> container.get(Chooser.class));
        assertEquals(Msg.class, nested.type());
        assertEquals("Chooser", nested.requiredBy());
        assertEquals(List.of("Chinese#zh", "English#en"), nested.candidates());
        assertTrue(nested.getMessage().contains("Chinese#zh"));
        assertTrue(nested.getMessage().contains("English#en"));
    }

    @Test
    void missingBindingNamesTheTypeQualifierAndRequester() {
        MiniContainer container = new MiniContainer();
        MissingBindingException top = assertThrows(MissingBindingException.class, () -> container.get(Ghost.class));
        assertEquals(Ghost.class, top.type());
        assertNull(top.qualifier());
        assertNull(top.requiredBy());
        assertEquals("No binding for " + Ghost.class.getName(), top.getMessage());

        container.register(English.class);
        container.register(Chinese.class);
        container.register(NeedsFrench.class);
        MissingBindingException nested = assertThrows(MissingBindingException.class, () -> container.get(NeedsFrench.class));
        assertEquals(Msg.class, nested.type());
        assertEquals("fr", nested.qualifier());
        assertEquals("NeedsFrench", nested.requiredBy());
        assertTrue(nested.getMessage().contains("qualifier=fr"));
        assertTrue(nested.getMessage().contains("required by NeedsFrench"));
    }

    @Test
    void explicitQualifierRegistrationAndConflicts() {
        MiniContainer container = new MiniContainer();
        container.register(Engine.class, "diesel", Diesel.class);
        container.register(Engine.class, "gas", Gas.class);

        assertEquals("diesel", container.get(Engine.class, "diesel").name());
        assertEquals("gas", container.get(Engine.class, "gas").name());
        AmbiguousBindingException ex = assertThrows(AmbiguousBindingException.class, () -> container.get(Engine.class));
        assertEquals(List.of("Diesel#diesel", "Gas#gas"), ex.candidates());

        ContainerException conflict = assertThrows(
                ContainerException.class, () -> container.register(Engine.class, "diesel", MarkedGas.class));
        assertTrue(conflict.getMessage().contains("qualified as gas"));

        ContainerException duplicate = assertThrows(ContainerException.class, () -> container.register(Diesel.class));
        assertTrue(duplicate.getMessage().contains("already registered"));
    }

    @Test
    void suppliedInstanceIsReturnedAsIs() {
        MiniContainer container = new MiniContainer();
        Diesel diesel = new Diesel();
        container.instance(Engine.class, "diesel", diesel);

        assertSame(diesel, container.get(Engine.class, "diesel"));
    }

    private static MiniContainer registerMessages() {
        MiniContainer container = new MiniContainer();
        container.register(English.class);
        container.register(Chinese.class);
        container.register(Greeter.class);
        container.register(Speaker.class);
        return container;
    }

    interface Msg {
        String text();
    }

    interface Ghost {
    }

    interface Engine {
        String name();
    }

    static final class Plain {
    }

    @Singleton
    static final class Shared {
    }

    @Prototype
    static final class Fresh {
    }

    @Prototype
    static final class Request {
        final Shared shared;
        final Fresh fresh;

        @Inject
        Request(Shared shared, Fresh fresh) {
            this.shared = shared;
            this.fresh = fresh;
        }
    }

    @Singleton
    static final class Holder {
        final Fresh fresh;

        @Inject
        Holder(Fresh fresh) {
            this.fresh = fresh;
        }
    }

    @Singleton
    @Prototype
    static final class Both {
    }

    @Qualifier("en")
    static final class English implements Msg {
        @Override
        public String text() {
            return "hi";
        }
    }

    @Qualifier("zh")
    static final class Chinese implements Msg {
        @Override
        public String text() {
            return "nihao";
        }
    }

    static final class Greeter {
        final Msg msg;

        @Inject
        Greeter(@Qualifier("zh") Msg msg) {
            this.msg = msg;
        }
    }

    static final class Speaker {
        @Inject
        @Qualifier("en")
        Msg msg;
    }

    static final class Chooser {
        @Inject
        Chooser(Msg msg) {
            Objects.requireNonNull(msg);
        }
    }

    static final class NeedsFrench {
        @Inject
        NeedsFrench(@Qualifier("fr") Msg msg) {
            Objects.requireNonNull(msg);
        }
    }

    static final class Diesel implements Engine {
        @Override
        public String name() {
            return "diesel";
        }
    }

    static final class Gas implements Engine {
        @Override
        public String name() {
            return "gas";
        }
    }

    @Qualifier("gas")
    static final class MarkedGas implements Engine {
        @Override
        public String name() {
            return "gas";
        }
    }
}
