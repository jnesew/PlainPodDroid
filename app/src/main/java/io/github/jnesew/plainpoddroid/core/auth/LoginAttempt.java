package io.github.jnesew.plainpoddroid.core.auth;

import io.github.jnesew.plainpoddroid.core.network.CanonicalHttpsUrl;
import java.io.IOException;

/** One redirect chain. Only the opaque authority is carried across calls. */
public final class LoginAttempt {
    private FeedLoginProvider.Ticket expected;

    public LoginAttempt() { }
    public LoginAttempt(long id, long revision) {
        expected = new FeedLoginProvider.Ticket(id, revision);
    }

    public void check(FeedLoginProvider provider, CanonicalHttpsUrl original, boolean audio)
            throws IOException {
        var current = provider.ticket(original, audio);
        if (expected == null) expected = current;
        else if (!expected.equals(current)) throw new FeedLoginException();
    }
}
