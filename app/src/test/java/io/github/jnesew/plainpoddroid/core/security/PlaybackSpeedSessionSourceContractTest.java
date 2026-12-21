package io.github.jnesew.plainpoddroid.core.security;

import org.junit.Test;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public final class PlaybackSpeedSessionSourceContractTest {
    @Test
    public void onlyExternalControllersOverridePlayerCommandDefaults() throws Exception {
        String source = SourceFileReader.javaSource("playback", "PlaybackSessionCallback.java");

        String connect = source.substring(source.indexOf("public MediaSession.ConnectionResult onConnect("),
                source.indexOf("static Player.Commands externalPlayerCommands()"));
        int app = connect.indexOf("if (controller.getUid() == applicationUid)");
        int external = connect.indexOf("} else {", app);
        assertTrue(app >= 0 && external > app);
        assertFalse(connect.substring(0, external).contains("setAvailablePlayerCommands("));
        assertTrue(connect.substring(external).contains("result.setAvailablePlayerCommands(externalPlayerCommands())"));
        assertTrue(source.contains(".remove(Player.COMMAND_SET_SPEED_AND_PITCH)"));
    }
}
