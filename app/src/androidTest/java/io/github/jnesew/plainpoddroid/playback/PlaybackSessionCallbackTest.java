package io.github.jnesew.plainpoddroid.playback;

import android.test.InstrumentationTestCase;

import androidx.media3.common.Player;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.session.MediaSession;

@UnstableApi
@SuppressWarnings("deprecation")
public final class PlaybackSessionCallbackTest extends InstrumentationTestCase {
    public void testExternalCommandsPreserveAllOtherMedia3Defaults() {
        Player.Commands defaults = MediaSession.ConnectionResult.DEFAULT_PLAYER_COMMANDS;
        Player.Commands external = PlaybackSessionCallback.externalPlayerCommands();

        assertTrue(external.contains(Player.COMMAND_PLAY_PAUSE));
        assertTrue(external.contains(Player.COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM));
        Player.Commands.Builder restored = external.buildUpon();
        for (int command : new int[]{Player.COMMAND_SET_MEDIA_ITEM, Player.COMMAND_CHANGE_MEDIA_ITEMS,
                Player.COMMAND_SET_PLAYLIST_METADATA, Player.COMMAND_SET_SPEED_AND_PITCH}) {
            assertFalse(external.contains(command));
            if (defaults.contains(command)) restored.add(command);
        }
        assertEquals(defaults, restored.build());
    }
}
