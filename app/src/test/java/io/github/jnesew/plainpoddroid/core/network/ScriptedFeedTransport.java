package io.github.jnesew.plainpoddroid.core.network;

import java.io.IOException;
import java.io.InputStream;
import java.util.*;

public final class ScriptedFeedTransport implements FeedTransport {
    public Runnable onRequest = () -> {};
    private final Map<String, Queue<FakeExchange>> responses = new HashMap<>();
    public final List<String> requested = new ArrayList<>();
    public final List<FeedRequestHeaders> requestHeaders = new ArrayList<>();

    public void add(String url, FakeExchange response) {
        responses.computeIfAbsent(url, ignored -> new ArrayDeque<>()).add(response);
    }

    @Override
    public Exchange execute(CanonicalHttpsUrl url, FeedRequestHeaders headers)
            throws IOException {
        requested.add(url.toString());
        requestHeaders.add(headers);
        onRequest.run();
        Queue<FakeExchange> queue = responses.get(url.toString());
        if (queue == null || queue.isEmpty()) {
            throw new IOException("No fake response for " + url.getOriginForDisplay());
        }
        return queue.remove();
    }

    public static final class FakeExchange implements FeedTransport.Exchange {
        private final int status;
        private final InputStream body;
        public final Map<String, String> headers = new HashMap<>();
        public boolean closed;

        public FakeExchange(InputStream body) {
            this(200, body);
            headers.put("Content-Type", "application/rss+xml");
        }

        public FakeExchange(int status, InputStream body) {
            this.status = status;
            this.body = body;
        }

        @Override
        public int getStatusCode() {
            return status;
        }

        @Override
        public String getHeader(String name) {
            return headers.get(name);
        }

        @Override
        public InputStream getBody() {
            return body;
        }

        @Override
        public void close() throws IOException {
            closed = true;
            body.close();
        }
    }
}
