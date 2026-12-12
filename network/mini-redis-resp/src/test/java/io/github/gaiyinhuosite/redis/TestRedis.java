package io.github.gaiyinhuosite.redis;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

final class TestRedis {

    private TestRedis() {}

    static byte[] ascii(String text) {
        return text.getBytes(StandardCharsets.US_ASCII);
    }

    static List<byte[]> cmd(String... parts) {
        List<byte[]> args = new ArrayList<>(parts.length);
        for (String part : parts) {
            args.add(ascii(part));
        }
        return args;
    }

    static CommandExecutor executor(Clock clock) {
        return new CommandExecutor(new RedisStore(clock, 20), null);
    }

    static void assertSimple(RespValue value, String text) {
        assertEquals(RespValue.Kind.SIMPLE, value.kind(), value::toString);
        assertEquals(text, value.text());
    }

    static void assertInt(RespValue value, long expected) {
        assertEquals(RespValue.Kind.INTEGER, value.kind(), value::toString);
        assertEquals(expected, value.integer());
    }

    static void assertBulk(RespValue value, String text) {
        assertBulk(value, ascii(text));
    }

    static void assertBulk(RespValue value, byte[] data) {
        assertEquals(RespValue.Kind.BULK, value.kind(), value::toString);
        assertArrayEquals(data, value.bulk());
    }

    static void assertNullBulk(RespValue value) {
        assertEquals(RespValue.Kind.BULK, value.kind(), value::toString);
        assertTrue(value.isNull(), value::toString);
    }

    static void assertError(RespValue value, String text) {
        assertEquals(RespValue.Kind.ERROR, value.kind(), value::toString);
        assertEquals(text, value.text());
    }

    static void assertBulks(RespValue value, String... parts) {
        assertEquals(RespValue.Kind.ARRAY, value.kind(), value::toString);
        assertEquals(parts.length, value.elements().size(), value::toString);
        for (int i = 0; i < parts.length; i++) {
            assertArrayEquals(ascii(parts[i]), value.elements().get(i).bulk());
        }
    }

    static Map<String, String> infoFields(RespValue value) {
        assertEquals(RespValue.Kind.BULK, value.kind(), value::toString);
        String text = new String(value.bulk(), StandardCharsets.US_ASCII);
        Map<String, String> fields = new LinkedHashMap<>();
        for (String line : text.split("\n", -1)) {
            if (line.isEmpty() || line.charAt(0) == '#') {
                continue;
            }
            int colon = line.indexOf(':');
            fields.put(line.substring(0, colon), line.substring(colon + 1).trim());
        }
        return fields;
    }
}
