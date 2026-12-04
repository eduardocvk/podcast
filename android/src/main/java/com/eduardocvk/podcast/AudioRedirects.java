package com.eduardocvk.podcast;

import java.io.IOException;
import java.net.HttpURLConnection;
import java.net.URI;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.TimeUnit;

final class AudioRedirects {
    private static final int MAX_REDIRECTS = 15;

    interface ConnectionFactory {
        HttpURLConnection open(URI uri) throws IOException;
    }

    static final class Failure extends IOException {
        Failure(String message) { super(message); }
    }

    static URI resolve(URI start, ConnectionFactory connections) throws IOException {
        Set<URI> visited = new HashSet<>();
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(20);
        URI current = start;
        for (int hop = 0; hop <= MAX_REDIRECTS; hop++) {
            if (!"https".equalsIgnoreCase(current.getScheme()) || current.getHost() == null || current.getRawUserInfo() != null) {
                throw new Failure("El enlace redirige a una dirección que no admite HTTPS seguro.");
            }
            // Fragments are not sent in HTTP requests and cannot distinguish two redirects.
            String address = current.toString();
            if (current.getRawFragment() != null) current = URI.create(address.substring(0, address.indexOf('#')));
            if (!visited.add(current.normalize())) throw new Failure("El enlace del editor entra en un bucle de redirecciones.");
            long remaining = TimeUnit.NANOSECONDS.toMillis(deadline - System.nanoTime());
            if (remaining <= 0) throw new Failure("El editor tardó demasiado al reenviar la descarga. Puedes reintentar.");
            int timeout = (int) Math.min(remaining, 5000);
            HttpURLConnection connection = connections.open(current);
            try {
                connection.setInstanceFollowRedirects(false);
                connection.setConnectTimeout(timeout);
                connection.setReadTimeout(timeout);
                connection.setRequestProperty("Range", "bytes=0-0");
                int status = connection.getResponseCode();
                if (status == 200 || status == 206) return current;
                if (status != 301 && status != 302 && status != 303 && status != 307 && status != 308) {
                    throw new Failure("El servidor del editor devolvió un error " + status + ".");
                }
                String location = connection.getHeaderField("Location");
                if (location == null || location.trim().isEmpty()) throw new Failure("El editor no indicó adónde redirigir la descarga.");
                try {
                    location = location.trim();
                    if (location.startsWith("?")) {
                        current = URI.create(current.toString().split("\\?", 2)[0] + location);
                    } else current = current.resolve(location);
                }
                catch (IllegalArgumentException exception) { throw new Failure("El enlace redirige a una dirección no válida."); }
            } finally {
                connection.disconnect();
            }
        }
        throw new Failure("El enlace del editor sigue teniendo demasiadas redirecciones.");
    }

    private AudioRedirects() { }
}
