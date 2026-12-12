package io.github.gaiyinhuosite.shorten;

public final class ShortenerLimits {

    public static final int MAX_URL_LENGTH = 2048;
    public static final int MAX_CODE_LENGTH = 32;
    public static final long MAX_TTL_SECONDS = 157_680_000L;
    public static final int MAX_REFERRER_LENGTH = 2048;
    public static final int MAX_USER_AGENT_LENGTH = 512;
    public static final String CODE_PATTERN = "[0-9A-Za-z]{3,32}";
    public static final String URL_PATTERN = "https?://\\S+";

    private ShortenerLimits() {
    }
}
