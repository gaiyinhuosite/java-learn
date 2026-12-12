package io.github.gaiyinhuosite.di;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.gaiyinhuosite.di.annotation.Inject;
import java.util.Objects;
import org.junit.jupiter.api.Test;

class InjectionTest {

    @Test
    void constructorInjectionWiresDependencies() {
        MiniContainer container = new MiniContainer();
        container.register(Wheel.class);
        container.register(Bike.class);

        Bike bike = container.get(Bike.class);

        assertNotNull(bike.wheel);
        assertSame(container.get(Wheel.class), bike.wheel);
    }

    @Test
    void fieldInjectionWiresDependencies() {
        MiniContainer container = new MiniContainer();
        container.register(Engine.class);
        container.register(Car.class);

        assertEquals("v8", container.get(Car.class).name());
    }

    @Test
    void constructorAndFieldAreBothInjected() {
        MiniContainer container = new MiniContainer();
        container.register(Wheel.class);
        container.register(Engine.class);
        container.register(Combo.class);

        Combo combo = container.get(Combo.class);

        assertNotNull(combo.wheel);
        assertEquals("v8", combo.engine.name());
    }

    @Test
    void injectConstructorWinsOverAnotherConstructor() {
        MiniContainer container = new MiniContainer();
        container.register(Wheel.class);
        container.register(Preferred.class);

        Preferred preferred = container.get(Preferred.class);

        assertTrue(preferred.injected);
        assertNotNull(preferred.wheel);
    }

    @Test
    void privateInjectConstructorIsUsed() {
        MiniContainer container = new MiniContainer();
        container.register(Wheel.class);
        container.register(Hidden.class);

        assertNotNull(container.get(Hidden.class).wheel);
    }

    @Test
    void finalInjectFieldIsRejected() {
        MiniContainer container = new MiniContainer();
        ContainerException ex = assertThrows(ContainerException.class, () -> container.register(FinalField.class));
        assertTrue(ex.getMessage().contains("is final"));
    }

    @Test
    void twoInjectConstructorsAreRejected() {
        MiniContainer container = new MiniContainer();
        ContainerException ex = assertThrows(ContainerException.class, () -> container.register(TwoInject.class));
        assertTrue(ex.getMessage().contains("2 @Inject constructors"));
    }

    @Test
    void multipleConstructorsRequireInject() {
        MiniContainer container = new MiniContainer();
        ContainerException ex = assertThrows(ContainerException.class, () -> container.register(TwoPlain.class));
        assertTrue(ex.getMessage().contains("mark one with @Inject"));
    }

    static final class Wheel {
    }

    static final class Engine {
        String name() {
            return "v8";
        }
    }

    static final class Bike {
        final Wheel wheel;

        @Inject
        Bike(Wheel wheel) {
            this.wheel = wheel;
        }
    }

    static final class Car {
        @Inject
        Engine engine;

        String name() {
            return engine.name();
        }
    }

    static final class Combo {
        final Wheel wheel;

        @Inject
        Engine engine;

        @Inject
        Combo(Wheel wheel) {
            this.wheel = wheel;
        }
    }

    static final class Preferred {
        final Wheel wheel;
        final boolean injected;

        Preferred() {
            this.wheel = null;
            this.injected = false;
        }

        @Inject
        Preferred(Wheel wheel) {
            this.wheel = wheel;
            this.injected = true;
        }
    }

    static final class Hidden {
        final Wheel wheel;

        @Inject
        private Hidden(Wheel wheel) {
            this.wheel = wheel;
        }
    }

    static final class FinalField {
        @Inject
        final Wheel wheel;

        FinalField() {
            wheel = null;
        }
    }

    static final class TwoInject {
        @Inject
        TwoInject(Wheel wheel) {
            Objects.requireNonNull(wheel);
        }

        @Inject
        TwoInject(Engine engine) {
            Objects.requireNonNull(engine);
        }
    }

    static final class TwoPlain {
        TwoPlain(Wheel wheel) {
            Objects.requireNonNull(wheel);
        }

        TwoPlain(Engine engine) {
            Objects.requireNonNull(engine);
        }
    }
}
