package io.github.gaiyinhuosite.shorten.hash;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

/** SHA-256 of {@code salt + ':' + ip}. The raw address is not stored. */
public final class IpHasher {

    private final byte[] salt;

    public IpHasher(String salt) {
        if (salt == null || salt.isBlank()) {
            throw new IllegalArgumentException("ip hash salt is required");
        }
        this.salt = salt.getBytes(StandardCharsets.UTF_8);
    }

    public String hash(String ip) {
        String value = ip == null ? "" : ip;
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            digest.update(salt);
            digest.update((byte) ':');
            digest.update(value.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest.digest());
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 is not available", ex);
        }
    }
}
