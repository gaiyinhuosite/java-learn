package io.github.gaiyinhuosite.di;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import io.github.gaiyinhuosite.di.annotation.Inject;
import java.util.List;
import java.util.Objects;
import org.junit.jupiter.api.Test;

class CycleTest {

    @Test
    void twoNodeCycleReportsThePath() {
        MiniContainer container = new MiniContainer();
        container.register(Left.class);
        container.register(Right.class);

        CircularDependencyException ex = assertThrows(CircularDependencyException.class, () -> container.get(Left.class));

        assertEquals("Left -> Right -> Left", ex.cycle());
        assertEquals(List.of("Left", "Right", "Left"), ex.path());
        assertEquals("Circular dependency: Left -> Right -> Left", ex.getMessage());
    }

    @Test
    void threeNodeCycleReportsThePath() {
        MiniContainer container = new MiniContainer();
        container.register(A.class);
        container.register(B.class);
        container.register(C.class);

        CircularDependencyException ex = assertThrows(CircularDependencyException.class, () -> container.get(A.class));

        assertEquals("A -> B -> C -> A", ex.cycle());
        assertEquals(List.of("A", "B", "C", "A"), ex.path());
        assertEquals("Circular dependency: A -> B -> C -> A", ex.getMessage());
    }

    @Test
    void selfCycleReportsThePath() {
        MiniContainer container = new MiniContainer();
        container.register(Self.class);

        CircularDependencyException ex = assertThrows(CircularDependencyException.class, () -> container.get(Self.class));

        assertEquals("Self -> Self", ex.cycle());
    }

    static final class Left {
        @Inject
        Left(Right right) {
            Objects.requireNonNull(right);
        }
    }

    static final class Right {
        @Inject
        Right(Left left) {
            Objects.requireNonNull(left);
        }
    }

    static final class A {
        @Inject
        A(B b) {
            Objects.requireNonNull(b);
        }
    }

    static final class B {
        @Inject
        B(C c) {
            Objects.requireNonNull(c);
        }
    }

    static final class C {
        @Inject
        C(A a) {
            Objects.requireNonNull(a);
        }
    }

    static final class Self {
        @Inject
        Self(Self self) {
            Objects.requireNonNull(self);
        }
    }
}
