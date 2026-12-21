package io.github.jnesew.plainpoddroid.network;

final class UserAgent {
    private UserAgent() { }

    static String forVersion(String version) {
        if (version == null || !version.matches("[A-Za-z0-9][A-Za-z0-9._-]{0,63}")) {
            throw new IllegalArgumentException("Invalid application version for User-Agent.");
        }
        return "PlainPodDroid/" + version;
    }
}
