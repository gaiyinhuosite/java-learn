package io.github.gaiyinhuosite.shorten.id;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.HashSet;
import java.util.Random;
import java.util.Set;
import org.junit.jupiter.api.Test;

class Base62Test {

    @Test
    void alphabetIsSixtyTwoDistinctCharacters() {
        assertEquals(62, Base62.ALPHABET.length());
        Set<Character> seen = new HashSet<>();
        for (int i = 0; i < Base62.ALPHABET.length(); i++) {
            assertTrue(seen.add(Base62.ALPHABET.charAt(i)));
        }
    }

    @Test
    void encodesKnownValues() {
        assertEquals("0", Base62.encode(0));
        assertEquals("A", Base62.encode(10));
        assertEquals("Z", Base62.encode(35));
        assertEquals("a", Base62.encode(36));
        assertEquals("z", Base62.encode(61));
        assertEquals("10", Base62.encode(62));
        assertEquals("11", Base62.encode(63));
        assertEquals("100", Base62.encode(62L * 62L));
    }

    @Test
    void roundTripsNonNegativeLongs() {
        assertEquals(0L, Base62.decode(Base62.encode(0)));
        assertEquals(Long.MAX_VALUE, Base62.decode(Base62.encode(Long.MAX_VALUE)));
        assertEquals(10L, Base62.decode("00A"));
        Random random = new Random(42);
        for (int i = 0; i < 1_000; i++) {
            long value = random.nextLong() & Long.MAX_VALUE;
            assertEquals(value, Base62.decode(Base62.encode(value)));
        }
    }

    @Test
    void isCaseSensitive() {
        assertNotEquals(Base62.decode("A"), Base62.decode("a"));
    }

    @Test
    void rejectsInvalidInput() {
        assertThrows(IllegalArgumentException.class, () -> Base62.encode(-1));
        assertThrows(IllegalArgumentException.class, () -> Base62.decode(null));
        assertThrows(IllegalArgumentException.class, () -> Base62.decode(""));
        assertThrows(IllegalArgumentException.class, () -> Base62.decode(" "));
        assertThrows(IllegalArgumentException.class, () -> Base62.decode("10!"));
        assertThrows(IllegalArgumentException.class, () -> Base62.decode("zzzzzzzzzzz"));
    }
}
