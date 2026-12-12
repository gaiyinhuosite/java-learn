package io.github.gaiyinhuosite.hashring;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import org.junit.jupiter.api.Test;

class HashAlgorithmsTest {

    @Test
    void murmur3MatchesPublishedVectors() {
        assertEquals(0L, Murmur3Hash64.INSTANCE.hash(""));
        assertEquals(0x629942693e10f867L, Murmur3Hash64.INSTANCE.hash("hell"));
        assertEquals(0xe34bbc7bbc071b6cL, Murmur3Hash64.INSTANCE.hash(
                "The quick brown fox jumps over the lazy dog"));
        assertEquals(0xa78ddff5adae8d10L, new Murmur3Hash64(1).hash("hello"));
        assertEquals(0x421c8c738743acadL, new Murmur3Hash64(123).hash("Hello, world!"));
        assertEquals(Murmur3Hash64.INSTANCE.hash("hello"), new Murmur3Hash64().hash("hello"));
        assertNotEquals(new Murmur3Hash64(0).hash("hello"), new Murmur3Hash64(1).hash("hello"));
    }

    @Test
    void fnv1aMatchesPublishedVectors() {
        Fnv1aHash64 hash = Fnv1aHash64.INSTANCE;
        assertEquals(0xcbf29ce484222325L, hash.hash(""));
        assertEquals(0xaf63dc4c8601ec8cL, hash.hash("a"));
        assertEquals(0x089c4407b545986aL, hash.hash("ab"));
        assertEquals(0xe71fa2190541574bL, hash.hash("abc"));
        assertEquals(0x85944171f73967e8L, hash.hash("foobar"));
        assertEquals(hash.hash("你好"), new Fnv1aHash64().hash("你好"));
        assertNotEquals(hash.hash("a"), hash.hash("b"));
    }

    @Test
    void md5UsesTheFirstEightBytes() {
        Md5Hash64 hash = Md5Hash64.INSTANCE;
        assertEquals(0xd41d8cd98f00b204L, hash.hash(""));
        assertEquals(0x0cc175b9c0f1b6a8L, hash.hash("a"));
        assertEquals(0x900150983cd24fb0L, hash.hash("abc"));
        assertEquals(hash.hash("hello"), new Md5Hash64().hash("hello"));
        assertNotEquals(hash.hash("a"), hash.hash("b"));
    }

    @Test
    void builtInHashesDisagreeAndRejectNull() {
        String input = "ring-key";
        long murmur = Murmur3Hash64.INSTANCE.hash(input);
        long fnv = Fnv1aHash64.INSTANCE.hash(input);
        long md5 = Md5Hash64.INSTANCE.hash(input);
        assertNotEquals(murmur, fnv);
        assertNotEquals(murmur, md5);
        assertNotEquals(fnv, md5);
        assertThrows(NullPointerException.class, () -> Murmur3Hash64.INSTANCE.hash(null));
        assertThrows(NullPointerException.class, () -> Fnv1aHash64.INSTANCE.hash(null));
        assertThrows(NullPointerException.class, () -> Md5Hash64.INSTANCE.hash(null));
    }
}
