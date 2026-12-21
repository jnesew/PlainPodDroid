package io.github.jnesew.plainpoddroid.core.download;

import java.io.IOException;

public interface EpisodeDownloadCatalog {
    EpisodeDownloadTarget findEpisodeDownloadTarget(String mediaId) throws IOException;

    /** Local deletion also applies to downloads retained in an archive. */
    default EpisodeDownloadTarget findEpisodeDeletionTarget(String mediaId)
            throws IOException {
        return findEpisodeDownloadTarget(mediaId);
    }

    @FunctionalInterface
    interface CommitGuard {
        void check() throws IOException;
    }

    /** Serialize the final eligibility check with cancellation and replacement. */
    default boolean commitDownload(EpisodeDownloadTarget target, long bytes, CommitGuard guard)
            throws IOException {
        synchronized (this) {
            guard.check();
            return markEpisodeDownloadComplete(target, bytes);
        }
    }

    boolean markEpisodeDownloadComplete(EpisodeDownloadTarget target, long downloadedBytes)
            throws IOException;

    void markEpisodeDownloadAbsent(String mediaId) throws IOException;
}
