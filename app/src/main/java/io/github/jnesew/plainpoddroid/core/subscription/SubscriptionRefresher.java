package io.github.jnesew.plainpoddroid.core.subscription;

public interface SubscriptionRefresher {
    interface Batch extends SubscriptionRefresher, AutoCloseable {
        @Override default void close() { }
    }

    default Batch beginBatch() { return this::refresh; }

    void refresh(long subscriptionId) throws SubscriptionRefreshException;
}
