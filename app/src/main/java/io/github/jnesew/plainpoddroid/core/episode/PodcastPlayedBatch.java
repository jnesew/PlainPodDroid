package io.github.jnesew.plainpoddroid.core.episode;
import io.github.jnesew.plainpoddroid.core.catalog.EpisodeIdentity;
import io.github.jnesew.plainpoddroid.core.security.SecurityLimits;
import java.util.List;

/** Previewed backlog scope; a later feed refresh cannot add targets to confirmation. */
public record PodcastPlayedBatch(long subscriptionId, long generation, long beforePublishedAtMillis,
        List<String> mediaIds) {
    public int count() { return mediaIds.size(); }

    public PodcastPlayedBatch {
        if (subscriptionId < 1 || generation < 1 || beforePublishedAtMillis < 0
                || mediaIds.size() > SecurityLimits.MAX_EPISODES_PER_SUBSCRIPTION)
            throw new IllegalArgumentException("Invalid backlog scope.");
        mediaIds = List.copyOf(mediaIds);
        for (String id : mediaIds) {
            if (!EpisodeIdentity.isValid(id)) throw new IllegalArgumentException("Invalid backlog identity.");
        }
    }
}
