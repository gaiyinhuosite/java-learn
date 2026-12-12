package io.github.gaiyinhuosite.shorten.service;

final class ClientAddresses {

    private ClientAddresses() {
    }

    static String normalize(String remoteAddr) {
        if (remoteAddr == null || remoteAddr.isBlank()) {
            return "unknown";
        }
        return remoteAddr.strip();
    }
}
