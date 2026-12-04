package com.eduardocvk.podcast;

import java.io.IOException;
import java.net.HttpURLConnection;
import java.net.URI;
import java.util.ArrayList;
import java.util.List;

public final class AudioRedirectsTest {
    private static final URI START = URI.create("https://publisher.test/feed/episode.mp3?old=1");

    public static void main(String[] args) throws IOException {
        List<HttpURLConnection> chain = new ArrayList<>();
        URI target = AudioRedirects.resolve(START, uri -> {
            int step = chain.size();
            if (step == 1 && !uri.toString().equals("https://publisher.test/feed/episode.mp3?token=a%2Bb")) {
                throw new AssertionError("Query-only redirect changed the path or signature: " + uri);
            }
            String location = step == 0 ? "?token=a%2Bb" : step == 7 ? "//cdn.test/audio.mp3" : "step" + step;
            HttpURLConnection connection = response(uri, step == 8 ? 206 : step == 7 ? 308 : 302, location);
            chain.add(connection);
            return connection;
        });
        if (chain.size() != 9 || !target.equals(URI.create("https://cdn.test/audio.mp3"))) {
            throw new AssertionError("A long redirect chain should resolve to its HTTPS audio endpoint");
        }
        fails("bucle", uri -> response(uri, 302, "#fragment"));
        fails("HTTPS", uri -> response(uri, 307, "http://cdn.test/audio.mp3"));
        fails("HTTPS", uri -> response(uri, 307, "https://user:pass@cdn.test/audio.mp3"));
        fails("demasiadas", uri -> response(uri, 301, uri + "0"));
        fails("indicó", uri -> response(uri, 302, null));
        fails("no válida", uri -> response(uri, 302, "https://bad host/audio.mp3"));
        fails("403", uri -> response(uri, 403, null));
        System.out.println("AudioRedirects: 8 cases passed");
    }

    private static void fails(String expected, AudioRedirects.ConnectionFactory connections) throws IOException {
        try { AudioRedirects.resolve(START, connections); }
        catch (AudioRedirects.Failure failure) {
            if (!failure.getMessage().contains(expected)) throw new AssertionError(failure);
            return;
        }
        throw new AssertionError("Expected failure: " + expected);
    }

    private static HttpURLConnection response(URI uri, int status, String location) throws IOException {
        return new HttpURLConnection(uri.toURL()) {
            @Override public int getResponseCode() {
                if (getInstanceFollowRedirects() || !"bytes=0-0".equals(getRequestProperty("Range"))) {
                    throw new AssertionError("The resolver must inspect each redirect without downloading the whole audio");
                }
                return status;
            }

            @Override public String getHeaderField(String name) { return "Location".equals(name) ? location : null; }
            @Override public void disconnect() { }
            @Override public boolean usingProxy() { return false; }
            @Override public void connect() { }
        };
    }
}
