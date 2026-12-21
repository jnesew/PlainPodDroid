package io.github.jnesew.plainpoddroid.core.security;

import org.junit.Test;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public final class PlaybackControlSettingsSourceContractTest {
    @Test
    public void settingsPersistOnlyAllowlistedSecondValues() throws Exception {
        String source = SourceFileReader.javaSource("playback", "PlaybackControlSettings.java");

        assertTrue(source.contains("PlaybackSkipInterval.fromSeconds(seconds)"));
        assertTrue(source.contains(".putInt(key, interval.getSeconds())"));
        assertTrue(source.contains(".commit();"));
        assertFalse(source.contains("putString("));
        assertFalse(source.contains("http"));
        assertFalse(source.contains("Uri"));
    }

    @Test
    public void malformedValuesFallBackWithoutExpandingTheRange() throws Exception {
        String source = SourceFileReader.javaSource("playback", "PlaybackControlSettings.java");

        assertTrue(source.contains("catch (ClassCastException exception)"));
        assertTrue(source.contains("catch (IllegalArgumentException exception)"));
        assertTrue(source.contains("return fallback;"));
        assertTrue(source.contains("return PlaybackSpeedSetting.DEFAULT;"));
    }

    @Test
    public void playbackSpeedIsStoredAsAnAllowlistedIntegerPercentage() throws Exception {
        String source = SourceFileReader.javaSource("playback", "PlaybackControlSettings.java");

        assertTrue(source.contains(".putInt(KEY_SPEED_PERCENT, speed.getPercent())"));
        assertTrue(source.contains("PlaybackSpeedSetting.fromPercent(percent)"));
        assertFalse(source.contains("putFloat("));
    }
}
