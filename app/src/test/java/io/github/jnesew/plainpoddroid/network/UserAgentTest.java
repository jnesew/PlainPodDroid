package io.github.jnesew.plainpoddroid.network;

import org.junit.Test;
import static org.junit.Assert.*;

public final class UserAgentTest {
    @Test public void acceptsOnlyBoundedVersionTokens() {
        String longest = "a".repeat(64);
        assertEquals("PlainPodDroid/" + longest, UserAgent.forVersion(longest));
        for (String invalid : new String[]{null, "", longest + "a", "device/model", "1.0\r\nCookie: value"})
            assertThrows(IllegalArgumentException.class, () -> UserAgent.forVersion(invalid));
    }
}
