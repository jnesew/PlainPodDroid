package io.github.jnesew.plainpoddroid;

import android.app.job.JobParameters;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.NetworkRequest;
import io.github.jnesew.plainpoddroid.network.PolicyNetworkStack;
import java.io.IOException;
import java.util.function.BooleanSupplier;

/** One JobScheduler route, with no fallback to the default network on loss. */
final class JobNetwork implements AutoCloseable {
    private final JobParameters parameters;
    private final Network selected;
    private volatile boolean revoked;
    private volatile PolicyNetworkStack stack;
    private ConnectivityManager connectivity;
    private BooleanSupplier unmetered;
    private volatile boolean metered;
    private boolean registered;
    private final ConnectivityManager.NetworkCallback monitor = new ConnectivityManager.NetworkCallback() {
        @Override public void onLost(Network network) {
            if (network.equals(selected)) revoke();
        }
        @Override public void onCapabilitiesChanged(Network network, NetworkCapabilities caps) {
            if (network.equals(selected)) update(caps);
        }
    };

    JobNetwork(JobParameters parameters) {
        this.parameters = parameters;
        selected = parameters.getNetwork();
    }

    PolicyNetworkStack open(PlainPodDroidApplication app, BooleanSupplier requiresUnmetered)
            throws IOException {
        connectivity = app.getSystemService(ConnectivityManager.class);
        unmetered = requiresUnmetered;
        if (selected == null || revoked) throw new IOException("Job network unavailable.");
        // Observe the selected network including VPNs. No request for an alternate route.
        var request = new NetworkRequest.Builder()
                .removeCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)
                .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET).build();
        connectivity.registerNetworkCallback(request, monitor);
        registered = true;
        synchronized (this) {
            update(connectivity.getNetworkCapabilities(selected));
        }
        if (unavailable()) throw new IOException("Job network unavailable.");
        stack = app.getPlaybackNetworkStack().forNetwork(selected, this::unavailable);
        return stack;
    }

    private synchronized void update(NetworkCapabilities caps) {
        if (caps == null || !caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)) {
            revoke();
            return;
        }
        metered = !caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED);
        if (metered && unmetered.getAsBoolean()) revoke();
    }

    // Called on every body read. Avoid a ConnectivityManager IPC for every buffer.
    boolean unavailable() {
        return revoked || selected == null || !selected.equals(parameters.getNetwork())
                || (metered && unmetered.getAsBoolean());
    }

    void changed(JobParameters update) {
        if (!java.util.Objects.equals(selected, update.getNetwork())) revoke();
    }

    void revoke() {
        revoked = true;
        var current = stack;
        if (current != null) current.onOfflineModeChanged();
    }

    @Override public void close() {
        revoke();
        if (registered) connectivity.unregisterNetworkCallback(monitor);
    }
}
