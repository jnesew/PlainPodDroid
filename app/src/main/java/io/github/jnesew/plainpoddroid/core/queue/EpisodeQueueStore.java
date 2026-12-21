package io.github.jnesew.plainpoddroid.core.queue;

import java.io.IOException;
import java.util.List;

/** App-private durable queue operations whose public inputs contain only opaque media IDs. */
public interface EpisodeQueueStore {
    List<EpisodeQueueEntry> listQueue() throws IOException;

    /** Nonblocking token for deliveries on the player thread. */
    default long revision() { return 0L; }

    default EpisodeQueueEntry headExcluding(String mediaId) throws IOException {
        for (var entry : listQueue()) {
            if (!entry.getMediaId().equals(mediaId)) return entry;
        }
        return null;
    }

    EpisodeQueueMutation append(String mediaId) throws EpisodeQueueException;

    EpisodeQueueMutation playNext(String mediaId) throws EpisodeQueueException;

    EpisodeQueueMutation remove(String mediaId) throws EpisodeQueueException;

    EpisodeQueueMutation move(String mediaId, int targetPosition)
            throws EpisodeQueueException;
}
