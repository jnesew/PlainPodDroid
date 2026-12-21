package io.github.jnesew.plainpoddroid.core.network;

import java.io.IOException;
import java.io.InputStream;

public interface FeedTransport {
    Exchange execute(CanonicalHttpsUrl url, FeedRequestHeaders headers) throws IOException;

    default Exchange execute(CanonicalHttpsUrl url, FeedRequestHeaders headers,
            io.github.jnesew.plainpoddroid.core.auth.LoginAttempt attempt) throws IOException {
        return execute(url, headers);
    }

    interface Exchange extends AutoCloseable {
        int getStatusCode();

        String getHeader(String name);

        InputStream getBody();

        @Override
        void close() throws IOException;
    }
}
