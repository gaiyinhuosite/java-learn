package io.github.gaiyinhuosite.redis;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Arrays;
import org.junit.jupiter.api.Test;

class RespDecoderTest {

    @Test
    void roundTripsEveryResp2Type() {
        RespValue[] values = {
            RespValue.simple("PONG"),
            RespValue.error("ERR x"),
            RespValue.integer(0),
            RespValue.integer(-1),
            RespValue.integer(Long.MIN_VALUE),
            RespValue.bulk(new byte[] {0, (byte) 255, 'A'}),
            RespValue.bulk(new byte[0]),
            RespValue.nullBulk(),
            RespValue.array(java.util.List.of(RespValue.bulk(TestRedis.ascii("GET")), RespValue.integer(2))),
            RespValue.array(java.util.List.of()),
            RespValue.nullArray()
        };
        RespDecoder decoder = new RespDecoder();
        for (RespValue value : values) {
            decoder.feed(value.encode(), 0, value.encode().length);
        }
        for (RespValue value : values) {
            assertEquals(value, decoder.poll());
        }
        assertNull(decoder.poll());
        assertEquals(0, decoder.buffered());
    }

    @Test
    void splitCrlfAndBulkBodyStayIncompleteUntilTheLastByte() {
        RespDecoder decoder = new RespDecoder();
        byte[] encoded = RespValue.command(TestRedis.ascii("PING"));
        for (int i = 0; i < encoded.length - 1; i++) {
            decoder.feed(encoded, i, 1);
            assertNull(decoder.poll());
        }
        decoder.feed(encoded, encoded.length - 1, 1);
        RespValue value = decoder.poll();
        assertEquals(1, value.elements().size());
        assertArrayEquals(TestRedis.ascii("PING"), value.elements().get(0).bulk());
        assertNull(decoder.poll());
    }

    @Test
    void oneFeedCanHoldTwoValues() {
        RespDecoder decoder = new RespDecoder();
        byte[] first = RespValue.simple("OK").encode();
        byte[] second = RespValue.integer(3).encode();
        byte[] both = Arrays.copyOf(first, first.length + second.length);
        System.arraycopy(second, 0, both, first.length, second.length);
        decoder.feed(both, 0, both.length);
        assertEquals(RespValue.simple("OK"), decoder.poll());
        assertEquals(RespValue.integer(3), decoder.poll());
        assertEquals(both.length, decoder.consumed());
    }

    @Test
    void crSplitFromLfIsNotAnError() {
        RespDecoder decoder = new RespDecoder();
        decoder.feed(TestRedis.ascii("+OK\r"), 0, 4);
        assertNull(decoder.poll());
        decoder.feed(TestRedis.ascii("\n"), 0, 1);
        assertEquals(RespValue.simple("OK"), decoder.poll());
    }

    @Test
    void loneCrIsAProtocolErrorOnceTheNextByteArrives() {
        RespDecoder decoder = new RespDecoder();
        decoder.feed(TestRedis.ascii("+OK\r"), 0, 4);
        assertNull(decoder.poll());
        decoder.feed(TestRedis.ascii("X"), 0, 1);
        assertThrows(RespProtocolException.class, decoder::poll);
    }

    @Test
    void rejectsBadTypeNegativeLengthsAndOversize() {
        assertThrows(RespProtocolException.class, () -> poll(new RespDecoder(), "!x\r\n"));
        assertThrows(RespProtocolException.class, () -> poll(new RespDecoder(), "$-2\r\n"));
        assertThrows(RespProtocolException.class, () -> poll(new RespDecoder(), "*-2\r\n"));
        assertThrows(RespProtocolException.class, () -> poll(new RespDecoder(), ":\r\n"));
        assertThrows(RespProtocolException.class, () -> poll(new RespDecoder(), ":12a\r\n"));
        RespDecoder smallBulk = new RespDecoder(new RespLimits(64, 4, 16, 256));
        assertThrows(RespProtocolException.class, () -> poll(smallBulk, "$5\r\nhello\r\n"));
        RespDecoder smallLine = new RespDecoder(new RespLimits(4, 16, 8, 256));
        assertThrows(RespProtocolException.class, () -> poll(smallLine, "+12345\r\n"));
        RespDecoder smallArray = new RespDecoder(new RespLimits(64, 16, 1, 256));
        assertThrows(RespProtocolException.class, () -> poll(smallArray, "*2\r\n:1\r\n:2\r\n"));
    }

    @Test
    void bulkMissingCrlfIsAnErrorWhenTheBytesArePresent() {
        assertThrows(RespProtocolException.class, () -> poll(new RespDecoder(), "$2\r\nXY\n\n"));
    }

    @Test
    void nestingDeeperThanTheCapFailsAndTheCapItselfWorks() {
        assertThrows(RespProtocolException.class, () -> poll(new RespDecoder(), nested(RespDecoder.MAX_DEPTH + 1)));
        RespDecoder ok = new RespDecoder();
        feed(ok, nested(RespDecoder.MAX_DEPTH));
        RespValue top = ok.poll();
        RespValue cursor = top;
        for (int i = 1; i < RespDecoder.MAX_DEPTH; i++) {
            cursor = cursor.elements().get(0);
        }
        assertEquals(RespValue.simple("OK"), cursor.elements().get(0));
    }

    @Test
    void consumedSurvivesCompaction() {
        RespDecoder decoder = new RespDecoder();
        byte[] one = RespValue.simple("OK").encode();
        int copies = 2000;
        byte[] all = new byte[one.length * copies];
        for (int i = 0; i < copies; i++) {
            System.arraycopy(one, 0, all, i * one.length, one.length);
        }
        decoder.feed(all, 0, all.length);
        for (int i = 0; i < copies; i++) {
            assertEquals(RespValue.simple("OK"), decoder.poll());
        }
        assertEquals(all.length, decoder.consumed());
        assertEquals(0, decoder.buffered());
        assertTrue(all.length > 8192);
    }

    private static String nested(int arrays) {
        StringBuilder raw = new StringBuilder();
        for (int i = 0; i < arrays; i++) {
            raw.append("*1\r\n");
        }
        raw.append("+OK\r\n");
        return raw.toString();
    }

    private static void feed(RespDecoder decoder, String raw) {
        byte[] bytes = TestRedis.ascii(raw);
        decoder.feed(bytes, 0, bytes.length);
    }

    private static void poll(RespDecoder decoder, String raw) {
        feed(decoder, raw);
        decoder.poll();
    }
}
