package io.github.jnesew.plainpoddroid.core.security;

import org.junit.Test;
import static org.junit.Assert.*;

/** Scoped policy guards supplement PlaybackActions/PlaybackConnection behavior tests. */
public final class PlaybackUiSourceContractTest {
    @Test public void playbackAdapterCannotInjectRawMediaUrls() throws Exception {
        String source = SourceFileReader.javaSource("ui", "PlaybackPanel.java");
        assertTrue(source.contains(".setMediaId(opaqueMediaId)"));
        assertFalse(source.contains(".setUri("));
        assertFalse(source.contains("MediaItem.fromUri"));
    }

    @Test public void navigationRowsHaveNoPlaybackOrDownloadDependency() throws Exception {
        for (String binding : new String[] {"NavigationShell.java", "PodcastLibraryView.java", "EpisodeListView.java", "PullRefreshScrollView.java", "ChapterPanel.java", "ChapterSeekBar.java"}) {
            String redesigned = SourceFileReader.javaSource("ui", binding);
            assertFalse(redesigned.contains("MediaController"));
            assertFalse(redesigned.contains("PlaybackActions"));
            assertFalse(redesigned.contains("EpisodeDownloadController"));
            assertFalse(redesigned.contains(".setUri("));
        }
    }

    @Test public void playbackSpeedUsesBoundedSettingsRatherThanControllerInjection()
            throws Exception {
        String source = SourceFileReader.javaSource("ui", "PlaybackPanel.java");
        assertTrue(source.contains("PlaybackSpeedSetting.values()"));
        assertTrue(source.contains("playbackControlSettings.setPlaybackSpeed("));
        assertFalse(source.contains("controller().setPlaybackSpeed("));
        assertFalse(source.contains("controller().setPlaybackParameters("));
    }
}
