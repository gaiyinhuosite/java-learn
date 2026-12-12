package io.github.gaiyinhuosite.hashring;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Objects;

/** First 8 bytes of MD5, read as a big-endian long. The input is UTF-8. */
public final class Md5Hash64 implements HashFunction {

    public static final Md5Hash64 INSTANCE = new Md5Hash64();

    public Md5Hash64() {
    }

    @Override
    public long hash(String input) {
        Objects.requireNonNull(input, "input");
        try {
            byte[] digest = MessageDigest.getInstance("MD5")
                    .digest(input.getBytes(StandardCharsets.UTF_8));
            long value = 0L;
            for (int i = 0; i < 8; i++) {
                value = (value << 8) | (digest[i] & 0xffL);
            }
            return value;
        } catch (NoSuchAlgorithmException failure) {
            throw new IllegalStateException("MD5 is missing", failure);
        }
    }
}
