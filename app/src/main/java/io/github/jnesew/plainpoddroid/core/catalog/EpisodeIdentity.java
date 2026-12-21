package io.github.jnesew.plainpoddroid.core.catalog;

import java.util.regex.Pattern;

public final class EpisodeIdentity {
    public static final Pattern PATTERN = Pattern.compile("episode-[0-9a-f]{64}");
    private EpisodeIdentity() { }
    public static boolean isValid(String id) { return id != null && PATTERN.matcher(id).matches(); }
}
