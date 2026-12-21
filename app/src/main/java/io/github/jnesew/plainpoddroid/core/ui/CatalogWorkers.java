package io.github.jnesew.plainpoddroid.core.ui;

import io.github.jnesew.plainpoddroid.core.catalog.CatalogBrowserController;
import io.github.jnesew.plainpoddroid.core.catalog.CatalogBrowserStore;
import io.github.jnesew.plainpoddroid.core.subscription.SubscriptionRefreshController;
import io.github.jnesew.plainpoddroid.core.subscription.SubscriptionRefresher;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Activity-owned lanes. Feed acquisition must never block local catalog browsing. */
public final class CatalogWorkers implements AutoCloseable {
    private final ExecutorService local = Executors.newSingleThreadExecutor(
            task -> new Thread(task, "catalog-screen-worker"));
    private final ExecutorService feed = Executors.newSingleThreadExecutor(
            task -> new Thread(task, "feed-acquisition-worker"));

    public ExecutorService local() { return local; }
    public ExecutorService feed() { return feed; }

    public CatalogBrowserController browser(CatalogBrowserStore store, Executor callbacks,
            CatalogBrowserController.Listener listener) {
        return new CatalogBrowserController(store, local, callbacks, listener);
    }

    public SubscriptionRefreshController refresh(SubscriptionRefresher refresher, Executor callbacks,
            SubscriptionRefreshController.Listener listener) {
        return new SubscriptionRefreshController(refresher, feed, callbacks, listener);
    }

    @Override public void close() {
        local.shutdownNow();
        feed.shutdownNow();
    }
}
