package io.github.jnesew.plainpoddroid.core.security;

import org.junit.Test;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public final class PlaybackSleepTimerSourceContractTest {
    @Test
    public void serviceOwnsTransientMonotonicTimerAndReliableEpisodeBoundary()
            throws Exception {
        String source = SourceFileReader.javaSource("playback", "PlaybackService.java");

        assertTrue(source.contains("SleepTimerState sleepTimerState"));
        assertTrue(source.contains("SystemClock.elapsedRealtime()"));
        assertTrue(source.contains("mainHandler.postDelayed(sleepTimerExpiry,"));
        assertTrue(source.contains("player.setPauseAtEndOfMediaItems("));
        assertTrue(source.contains(
                "Player.PLAY_WHEN_READY_CHANGE_REASON_END_OF_MEDIA_ITEM"));
        assertTrue(source.contains("player.pause();"));
        assertTrue(source.contains("cancelSleepTimerInternal(true);"));
        assertTrue(source.contains("mediaSession.getConnectedControllers()"));
        assertTrue(source.contains("if (controller.getUid() == Process.myUid())"));
        assertTrue(source.contains("mediaSession.sendCustomCommand("));
        assertFalse(source.contains("mediaSession.broadcastCustomCommand("));
        assertFalse(source.contains("AlarmManager"));
        assertFalse(source.contains("SharedPreferences.Editor"));
    }

    @Test
    public void onlyApplicationUidReceivesAndExecutesTimerCommands() throws Exception {
        String source = SourceFileReader.javaSource("playback", "PlaybackSessionCallback.java");

        assertTrue(source.contains("if (controller.getUid() == applicationUid)"));
        assertTrue(source.contains(".add(PlaybackSleepTimerCommands.armCommand())"));
        assertTrue(source.contains(".add(PlaybackSleepTimerCommands.cancelCommand())"));
        assertTrue(source.contains(".add(PlaybackSleepTimerCommands.getStatusCommand())"));
        assertTrue(source.contains("if (controller.getUid() != applicationUid)"));
        assertTrue(source.contains("SessionError.ERROR_PERMISSION_DENIED"));
        assertTrue(source.contains("SessionError.ERROR_BAD_VALUE"));
    }

    @Test
    public void activityUsesAllowlistedOptionsAndExplicitActions() throws Exception {
        String source = SourceFileReader.javaSource("ui", "PlaybackPanel.java");

        assertTrue(source.contains("SleepTimerOption.values()"));
        assertTrue(source.contains("playbackSleepTimerSetButton.setOnClickListener("));
        assertTrue(source.contains("playbackSleepTimerCancelButton.setOnClickListener("));
        assertTrue(source.contains("PlaybackSleepTimerCommands.armArguments(option)"));
        assertTrue(source.contains("controller.sendCustomCommand(command, args)"));
        assertTrue(source.contains("requestSleepTimerStatus();"));
        assertFalse(source.contains("AlarmManager"));
    }

    @Test
    public void commandCodecUsesNamespacedBoundedIntegerValues() throws Exception {
        String source = SourceFileReader.javaSource("playback", "PlaybackSleepTimerCommands.java");

        assertTrue(source.contains(
                "io.github.jnesew.plainpoddroid.playback.sleep_timer."));
        assertTrue(source.contains("SleepTimerOption.fromCommandValue("));
        assertTrue(source.contains("extras.containsKey(EXTRA_OPTION)"));
        assertTrue(source.contains("remainingMillis > option.getDurationMillis()"));
        assertFalse(source.contains("Serializable"));
        assertFalse(source.contains("Parcelable"));
    }
}
