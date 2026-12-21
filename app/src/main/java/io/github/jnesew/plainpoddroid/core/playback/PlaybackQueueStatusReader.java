package io.github.jnesew.plainpoddroid.core.playback;

import io.github.jnesew.plainpoddroid.core.download.DownloadLookup;
import io.github.jnesew.plainpoddroid.core.download.VerifiedDownloadStore;
import io.github.jnesew.plainpoddroid.core.queue.EpisodeQueueEntry;
import io.github.jnesew.plainpoddroid.core.queue.EpisodeQueueStore;
import java.io.IOException;

/** Read-only local status: no acquisition, playback command or durable autoplay intent. */
public final class PlaybackQueueStatusReader {
    public enum Availability { EMPTY, DOWNLOADED, DOWNLOAD_FIRST, STREAM, OFFLINE_BLOCKED, UNAVAILABLE }
    public record Snapshot(String nextTitle, Availability availability) { }
    private final EpisodeQueueStore queue;
    private final VerifiedDownloadStore downloads;
    private final PlaybackPrivacyPolicy privacy;

    public PlaybackQueueStatusReader(EpisodeQueueStore queue, VerifiedDownloadStore downloads,
            PlaybackPrivacyPolicy privacy) {
        this.queue = queue; this.downloads = downloads; this.privacy = privacy;
    }

    public Snapshot read(String currentId) throws IOException {
        EpisodeQueueEntry head = queue.headExcluding(currentId);
        boolean offline = privacy.isNeverStreamAudioEnabled();
        boolean downloadFirst = privacy.isDownloadBeforePlayingEnabled();
        if (head == null) return new Snapshot("", Availability.EMPTY);
        boolean complete = downloads.lookup(head.getMediaId()).getState() == DownloadLookup.State.COMPLETE;
        Availability availability = complete ? Availability.DOWNLOADED : offline ? Availability.OFFLINE_BLOCKED
                : head.getPodcast() != null && !head.getPodcast().subscribed() ? Availability.UNAVAILABLE
                : downloadFirst ? Availability.DOWNLOAD_FIRST : Availability.STREAM;
        return new Snapshot(head.getTitle(), availability);
    }
}
