package com.eduardocvk.podcast;

import android.app.DownloadManager;
import android.content.Context;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.net.Uri;
import android.os.Environment;
import android.webkit.JavascriptInterface;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.regex.Pattern;

public final class EpisodeDownloads {
    private static EpisodeDownloads instance;
    private static final Pattern FILE_ID = Pattern.compile("[0-9a-f]{64}");
    private static final long FREE_SPACE = 20L * 1024 * 1024;
    private final Context context;
    private final DownloadManager manager;
    private final SharedPreferences metadata;
    private final ExecutorService redirectResolver = Executors.newFixedThreadPool(2);
    private final Set<Long> resolving = new HashSet<>();

    static synchronized EpisodeDownloads get(Context context) {
        if (instance == null) instance = new EpisodeDownloads(context);
        return instance;
    }

    private EpisodeDownloads(Context context) {
        this.context = context.getApplicationContext();
        manager = this.context.getSystemService(DownloadManager.class);
        metadata = this.context.getSharedPreferences("podcast-downloads", Context.MODE_PRIVATE);
    }

    @JavascriptInterface public synchronized String enqueue(String details) {
        try {
            if (details == null || details.length() > 20000 || manager == null) return result(false, "Descargas no disponibles.");
            JSONObject raw = new JSONObject(details);
            String key = raw.getString("key");
            String url = raw.getString("audio");
            URI remote = new URI(url);
            if ("http".equalsIgnoreCase(remote.getScheme())) remote = new URI("https" + url.substring(4));
            if (key.isEmpty() || key.length() > 12000 || url.length() > 4000 || !"https".equalsIgnoreCase(remote.getScheme()) ||
                    remote.getRawUserInfo() != null || remote.getHost() == null) return result(false, "El editor debe ofrecer el audio por HTTPS.");
            if (remote.getPath() != null && remote.getPath().toLowerCase(Locale.ROOT).endsWith(".m3u8")) {
                return result(false, "Esta emisión no se puede guardar como un archivo de audio.");
            }
            String id = sha256(key);
            if (!metadata.contains(id) && SharedEpisodes.available(context, id) != null) return result(true, null);
            File local = file(id, ".audio");
            if (local == null || local.getParentFile().getUsableSpace() < FREE_SPACE) return result(false, "No hay espacio disponible para la descarga.");
            JSONObject previous = record(id);
            if (previous != null && previous.optBoolean("paused")) return result(false, "Reanuda el episodio desde Descargas.");
            if (previous != null) {
                Job old = job(previous.getLong("job"));
                promote(previous, old);
                if (local.length() > 0 || old != null && old.status != DownloadManager.STATUS_FAILED && old.status != DownloadManager.STATUS_SUCCESSFUL) return result(true, null);
                if (recoverRedirect(previous, old)) return result(true, null);
                manager.remove(previous.getLong("job"));
                if (!discardTransfer(transfer(previous))) return result(false, "No se pudo sustituir la descarga anterior.");
            }
            File partial = file(id, ".transfer");
            if (partial != null && partial.exists() && !partial.delete()) return result(false, "No se pudo sustituir la descarga anterior.");
            if (local.exists() && local.length() == 0 && !local.delete()) return result(false, "No se pudo sustituir la descarga vacía.");
            String title = bounded(raw, "title", 300);
            JSONObject entry = new JSONObject().put("id", id).put("key", key).put("audio", url)
                    .put("title", title).put("podcast", bounded(raw, "podcast", 300))
                    .put("date", bounded(raw, "date", 40)).put("mime", bounded(raw, "mime", 80))
                    .put("duration", raw.optLong("duration", 0)).put("artwork", bounded(raw, "artwork", 2048))
                    .put("wifiOnly", raw.optBoolean("wifiOnly", false)).put("created", System.currentTimeMillis());
            if (!submit(entry, remote)) return result(false, "No se pudo guardar la descarga.");
            return result(true, null);
        } catch (Exception exception) { return result(false, "No se pudo iniciar la descarga."); }
    }

    // Do not hold the download lock across a call to the other app.
    @JavascriptInterface public String list() {
        return SharedEpisodes.combine(context, localList());
    }

    File completedFile(String id) {
        if (id == null || !FILE_ID.matcher(id).matches() || !metadata.contains(id)) return null;
        File audio = file(id, ".audio");
        return audio != null && audio.isFile() && audio.length() > 0 ? audio : null;
    }

    void completedRows(android.database.MatrixCursor result) {
        for (String id : metadata.getAll().keySet()) {
            File audio = completedFile(id);
            if (audio == null) continue;
            JSONObject item = record(id);
            if (item == null || !id.equals(item.optString("id"))) continue;
            try {
                JSONObject safe = new JSONObject(item, new String[]{"id","key","title","audio","mime","date","podcast","artwork","duration","created"});
                result.addRow(new Object[]{safe.put("state","ready").put("bytes",audio.length()).put("total",audio.length()).toString()});
            } catch (JSONException invalid) { android.util.Log.w("EpisodeDownloads", "Registro incompleto."); }
        }
    }

    // Copy to a temporary file before publishing a local download. Never modify the peer.
    void keepShared(JSONObject episode, long expected) throws Exception {
        String id = sha256(episode.getString("key"));
        Uri source = SharedEpisodes.available(context, id);
        if (source == null) throw new IOException("Missing shared episode");
        try (InputStream input = context.getContentResolver().openInputStream(source)) {
            if (input == null) throw new IOException("Missing audio stream");
            saveCopy(episode, expected, input);
        }
    }

    void saveCopy(JSONObject episode, long expected, InputStream input) throws Exception {
        String id = sha256(episode.getString("key"));
        File target = file(id, ".audio");
        if (target == null || expected <= 0 || target.getParentFile().getUsableSpace() - FREE_SPACE < expected)
            throw new IllegalStateException("No hay espacio suficiente para la copia.");
        File part = File.createTempFile("shared-", ".tmp", target.getParentFile());
        try {
            try (java.io.FileOutputStream output = new java.io.FileOutputStream(part)) {
                byte[] buffer = new byte[65536];
                int n;
                while ((n = input.read(buffer)) != -1) output.write(buffer,0,n);
                output.getFD().sync();
            }
            if (part.length() != expected) throw new IOException("Incomplete audio");
            JSONObject item = new JSONObject(episode.toString()).put("id",id).put("job",-1)
                    .put("created",System.currentTimeMillis());
            synchronized (this) {
                if (metadata.contains(id) || target.exists() || !part.renameTo(target))
                    throw new IOException("Cannot publish audio");
                if (!metadata.edit().putString(id,item.toString()).commit()) {
                    metadata.edit().remove(id).apply();
                    if (!target.delete()) android.util.Log.w("EpisodeDownloads", "No se pudo retirar la copia incompleta.");
                    throw new IOException("Cannot save download");
                }
            }
        } finally {
            if (part.exists() && !part.delete()) android.util.Log.w("EpisodeDownloads", "No se pudo retirar el temporal.");
        }
    }

    synchronized String localList() {
        List<JSONObject> entries = new ArrayList<>();
        for (String id : metadata.getAll().keySet()) {
            JSONObject value = record(id);
            if (value != null) entries.add(value);
        }
        entries.sort(Comparator.comparingLong((JSONObject entry) -> entry.optLong("created")).reversed());
        Map<Long, Job> jobs = new HashMap<>();
        if (!entries.isEmpty() && manager != null) {
            long[] ids = new long[entries.size()];
            for (int i = 0; i < entries.size(); i++) ids[i] = entries.get(i).optLong("job");
            try (Cursor cursor = manager.query(new DownloadManager.Query().setFilterById(ids))) {
                while (cursor != null && cursor.moveToNext()) jobs.put(number(cursor, DownloadManager.COLUMN_ID), read(cursor));
            } catch (RuntimeException ignored) { /* A missing job is shown as retryable. */ }
        }
        JSONArray out = new JSONArray();
        for (JSONObject entry : entries) {
            Job job = jobs.get(entry.optLong("job"));
            promote(entry, job);
            File file = file(entry.optString("id"), ".audio");
            try {
                String state = entry.optBoolean("paused") ? "paused" : state(job, file);
                if ("error".equals(state) && recoverRedirect(entry, job)) state = "waiting";
                String redirectError = entry.optString("redirectError");
                entry.remove("redirectError");
                entry.remove("redirectRetried");
                entry.remove("job");
                long downloaded = "ready".equals(state) ? file.length() : job == null ? 0 : job.bytes;
                entry.put("state", state).put("bytes", downloaded)
                        .put("total", "ready".equals(state) ? downloaded : job == null ? -1 : job.total);
                if ("error".equals(state)) entry.put("error", redirectError.isEmpty() ? errorText(job) : redirectError);
                out.put(entry);
            } catch (JSONException ignored) { /* Ignore corrupt metadata. */ }
        }
        return out.toString();
    }

    // DownloadManager cannot suspend an individual request. Keep its metadata for a fresh request.
    @JavascriptInterface public synchronized String pause(String id, boolean paused) {
        JSONObject entry = record(id);
        if (entry == null || manager == null) return result(false, "Descarga no disponible.");
        if (entry.optBoolean("paused") == paused) return result(true, null);
        try {
            if (paused) {
                Job active = job(entry.getLong("job"));
                if (active == null || active.status == DownloadManager.STATUS_SUCCESSFUL) return result(false, "La descarga ya ha terminado.");
                entry.put("paused", true);
                if (!metadata.edit().putString(id, entry.toString()).commit()) return result(false, "No se pudo guardar la pausa.");
                if (manager.remove(entry.getLong("job")) == 0) {
                    entry.remove("paused");
                    metadata.edit().putString(id, entry.toString()).commit();
                    return result(false, "La descarga ya no está activa.");
                }
            } else {
                if (!discardTransfer(transfer(entry))) return result(false, "No se pudo reiniciar la descarga.");
                entry.remove("paused");
                entry.remove("redirectError");
                entry.remove("redirectRetried");
                URI remote = new URI(entry.getString("audio").replaceFirst("(?i)^http:", "https:"));
                if (!submit(entry, remote)) return result(false, "No se pudo iniciar la descarga.");
            }
            return result(true, null);
        } catch (Exception problem) {
            return result(false, "No se pudo cambiar el estado de la descarga.");
        }
    }

    @JavascriptInterface public synchronized String remove(String id) {
        JSONObject entry = record(id);
        if (entry == null) return result(true, null);
        try {
            if (manager != null && entry.optLong("job") > 0) manager.remove(entry.getLong("job"));
            for (String extension : new String[]{ ".audio", ".transfer", ".resolved.transfer" }) {
                File local = file(id, extension);
                if (local != null && local.exists() && !local.delete()) return result(false, "No se pudo borrar el archivo.");
            }
            PlaylistWidget.refreshRows(context);
            if (!metadata.edit().remove(id).commit()) return result(false, "No se pudo actualizar la lista de descargas.");
            return result(true, null);
        } catch (JSONException | RuntimeException exception) { return result(false, "No se pudo quitar la descarga."); }
    }

    synchronized void removeFinishedEpisode(String key) {
        if (key.isEmpty()) return;
        try {
            String id = sha256(key);
            if (readyFile(id) == null) return;
            if (new JSONObject(remove(id)).optBoolean("ok")) return;
        } catch (JSONException | NoSuchAlgorithmException ignored) { }
        android.util.Log.w("EpisodeDownloads", "Could not remove the finished episode download.");
    }

    synchronized WebResourceResponse serve(String id, WebResourceRequest request) {
        ReadyAudio audio = readyAudio(id);
        if (audio == null) return status(404, "Not Found", new HashMap<>());
        return serveFile(audio.file, audio.mime, request);
    }

    boolean downloaded(String key) {
        try {
            File audio = file(sha256(key), ".audio");
            return audio != null && audio.length() > 0;
        } catch (NoSuchAlgorithmException unavailable) { return false; }
    }

    synchronized File readyFile(String id) {
        ReadyAudio audio = readyAudio(id);
        return audio == null ? null : audio.file;
    }

    private ReadyAudio readyAudio(String id) {
        JSONObject entry = record(id);
        File local = entry == null ? null : file(id, ".audio");
        Job job = entry == null ? null : job(entry.optLong("job"));
        if (entry != null) promote(entry, job);
        if (!"ready".equals(state(job, local))) return null;
        return new ReadyAudio(local, audioType(entry, job == null ? null : job.mime));
    }

    private static final class ReadyAudio {
        final File file;
        final String mime;

        ReadyAudio(File file, String mime) {
            this.file = file;
            this.mime = mime;
        }
    }

    private WebResourceResponse serveFile(File local, String mime, WebResourceRequest request) {
        boolean head = "HEAD".equals(request.getMethod());
        if (!head && !"GET".equals(request.getMethod())) return status(405, "Method Not Allowed", new HashMap<>());
        String range = null;
        for (Map.Entry<String, String> header : request.getRequestHeaders().entrySet()) {
            if ("Range".equalsIgnoreCase(header.getKey())) { range = header.getValue(); break; }
        }
        Map<String, String> headers = new HashMap<>();
        headers.put("Accept-Ranges", "bytes");
        headers.put("Cache-Control", "no-store");
        long length = local.length();
        MediaByteRange slice = MediaByteRange.parse(range, length);
        if (slice == null) {
            headers.put("Content-Range", "bytes */" + length);
            return status(416, "Range Not Satisfiable", headers);
        }
        headers.put("Content-Length", Long.toString(slice.length));
        if (slice.partial) headers.put("Content-Range", "bytes " + slice.start + "-" + (slice.start + slice.length - 1) + "/" + length);
        try {
            InputStream data = head ? new ByteArrayInputStream(new byte[0]) : open(local, slice);
            return new WebResourceResponse(mime, null, slice.partial ? 206 : 200,
                    slice.partial ? "Partial Content" : "OK", headers, data);
        } catch (IOException exception) { return status(404, "Not Found", new HashMap<>()); }
    }

    private Job job(long id) {
        if (manager == null || id <= 0) return null;
        try (Cursor cursor = manager.query(new DownloadManager.Query().setFilterById(id))) {
            return cursor != null && cursor.moveToFirst() ? read(cursor) : null;
        } catch (RuntimeException exception) { return null; }
    }

    private JSONObject record(String id) {
        if (id == null || !FILE_ID.matcher(id).matches()) return null;
        try {
            String stored = metadata.getString(id, null);
            return stored == null ? null : new JSONObject(stored);
        } catch (JSONException | ClassCastException exception) { return null; }
    }

    synchronized void complete(long completedId) {
        Job job = job(completedId);
        if (job == null || (job.status != DownloadManager.STATUS_SUCCESSFUL && job.reason != DownloadManager.ERROR_TOO_MANY_REDIRECTS)) return;
        for (String id : metadata.getAll().keySet()) {
            JSONObject entry = record(id);
            if (entry != null && entry.optLong("job") == completedId) {
                if (job.status == DownloadManager.STATUS_SUCCESSFUL) promote(entry, job);
                else recoverRedirect(entry, job);
                return;
            }
        }
    }

    private boolean submit(JSONObject entry, URI remote) throws JSONException {
        File part = transfer(entry);
        if (part == null) return false;
        DownloadManager.Request request = new DownloadManager.Request(Uri.parse(remote.toString()))
                .setTitle(entry.optString("title"))
                .setDescription("Podcast")
                .setNotificationVisibility(DownloadManager.Request.VISIBILITY_HIDDEN)
                .setDestinationInExternalFilesDir(context, Environment.DIRECTORY_PODCASTS, part.getName());
        if (entry.optBoolean("wifiOnly")) request.setAllowedNetworkTypes(DownloadManager.Request.NETWORK_WIFI);
        long job = manager.enqueue(request);
        entry.put("job", job);
        if (metadata.edit().putString(entry.optString("id"), entry.toString()).commit()) return true;
        manager.remove(job);
        return false;
    }

    private boolean recoverRedirect(JSONObject entry, Job job) {
        if (job == null || job.status != DownloadManager.STATUS_FAILED || job.reason != DownloadManager.ERROR_TOO_MANY_REDIRECTS
                || entry.optBoolean("redirectRetried") || entry.has("redirectError")) return false;
        long failedId = entry.optLong("job");
        if (resolving.add(failedId)) {
            String id = entry.optString("id"), audio = entry.optString("audio");
            redirectResolver.execute(() -> resolveRedirect(id, failedId, audio));
        }
        return true;
    }

    private void resolveRedirect(String id, long failedId, String audio) {
        URI remote = null;
        String error = "No se pudo encontrar el audio tras las redirecciones. Puedes reintentar.";
        try {
            URI start = URI.create(audio);
            if ("http".equalsIgnoreCase(start.getScheme())) start = URI.create("https" + audio.substring(4));
            URI resolved = AudioRedirects.resolve(start, url -> (HttpURLConnection) url.toURL().openConnection());
            if (resolved.getPath().toLowerCase(Locale.ROOT).endsWith(".m3u8")) {
                error = "Esta emisión no se puede guardar como un archivo de audio.";
            } else remote = resolved;
        } catch (AudioRedirects.Failure failure) {
            error = failure.getMessage();
        } catch (IOException | RuntimeException ignored) { /* Show a retryable error without exposing the audio URL. */ }
        finishRedirect(id, failedId, remote, error);
    }

    private synchronized void finishRedirect(String id, long failedId, URI remote, String error) {
        resolving.remove(failedId);
        JSONObject entry = record(id);
        // The user may have removed the download or started another one while resolving the URL.
        if (entry == null || entry.optBoolean("paused") || entry.optLong("job") != failedId) return;
        if (remote != null) {
            File oldTransfer = transfer(entry);
            boolean submitted = false;
            try {
                entry.put("redirectRetried", true);
                submitted = discardTransfer(transfer(entry)) && submit(entry, remote);
            } catch (JSONException | RuntimeException ignored) { /* Preserve the failed download for a manual retry. */ }
            if (submitted) {
                try { manager.remove(failedId); }
                catch (RuntimeException ignored) { /* The new job is already stored. */ }
                discardTransfer(oldTransfer);
                return;
            }
            entry.remove("redirectRetried");
            error = "No se pudo reiniciar la descarga. Puedes reintentar.";
        }
        try {
            entry.put("job", failedId).put("redirectError", error);
            metadata.edit().putString(id, entry.toString()).commit();
        } catch (JSONException ignored) { }
    }

    private void promote(JSONObject entry, Job job) {
        if (job == null || job.status != DownloadManager.STATUS_SUCCESSFUL || isNonAudio(job.mime)) return;
        String id = entry.optString("id");
        File source = transfer(entry);
        File target = file(id, ".audio");
        // Android can purge DownloadManager's non-public destinations. Keep the final file at a different path.
        if (source != null && target != null && !target.exists() && source.length() > 0 && source.renameTo(target)) {
            PlaylistWidget.refreshRows(context);
            if (job.mime != null && job.mime.startsWith("audio/")) {
                try { entry.put("mime", job.mime); metadata.edit().putString(id, entry.toString()).commit(); }
                catch (JSONException ignored) { /* The original feed or file extension can still supply the MIME type. */ }
            }
        }
    }

    private File file(String id, String extension) {
        File directory = context.getExternalFilesDir(Environment.DIRECTORY_PODCASTS);
        return directory == null ? null : new File(directory, id + extension);
    }

    private File transfer(JSONObject entry) {
        return file(entry.optString("id"), entry.optBoolean("redirectRetried") ? ".resolved.transfer" : ".transfer");
    }

    private static boolean discardTransfer(File part) {
        return part == null || !part.exists() || part.delete();
    }

    private static String state(Job job, File file) {
        if (file != null && file.length() > 0) return "ready";
        if (job == null || job.status == DownloadManager.STATUS_FAILED) return "error";
        if (job.status == DownloadManager.STATUS_SUCCESSFUL) return "error";
        if (job.status == DownloadManager.STATUS_RUNNING) return "running";
        return "waiting";
    }

    private static String errorText(Job job) {
        if (job == null) return "Android ya no encuentra esta descarga. Puedes reintentar.";
        if (isNonAudio(job.mime)) return "El editor no devolvió un archivo de audio descargable.";
        if (job.status == DownloadManager.STATUS_SUCCESSFUL) return "Android no pudo guardar el audio. Puedes reintentar.";
        if (job.reason == DownloadManager.ERROR_INSUFFICIENT_SPACE) return "No hay espacio suficiente.";
        if (job.reason == DownloadManager.ERROR_TOO_MANY_REDIRECTS) return "El enlace del editor tiene demasiadas redirecciones.";
        if (job.reason == DownloadManager.ERROR_CANNOT_RESUME) return "El servidor no permite continuar la descarga interrumpida. Puedes reiniciarla.";
        if (job.reason >= 400 && job.reason < 600) return "El servidor del editor devolvió un error " + job.reason + ".";
        return "Android no pudo descargar el audio (código " + job.reason + ").";
    }

    private static boolean isNonAudio(String mime) {
        if (mime == null) return false;
        String type = mime.toLowerCase(Locale.ROOT);
        return type.startsWith("text/html") || type.startsWith("application/json") ||
                type.startsWith("application/vnd.apple.mpegurl") || type.startsWith("audio/mpegurl") ||
                type.startsWith("audio/x-mpegurl") || type.startsWith("application/x-mpegurl");
    }

    private static Job read(Cursor cursor) {
        return new Job(number(cursor, DownloadManager.COLUMN_STATUS), number(cursor, DownloadManager.COLUMN_REASON),
                number(cursor, DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR), number(cursor, DownloadManager.COLUMN_TOTAL_SIZE_BYTES),
                cursor.getString(cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_MEDIA_TYPE)));
    }

    private static long number(Cursor cursor, String name) { return cursor.getLong(cursor.getColumnIndexOrThrow(name)); }

    private static final class Job {
        final long status, reason, bytes, total;
        final String mime;
        Job(long status, long reason, long bytes, long total, String mime) {
            this.status = status; this.reason = reason; this.bytes = bytes; this.total = total; this.mime = mime;
        }
    }

    private static WebResourceResponse status(int code, String label, Map<String, String> headers) {
        return new WebResourceResponse("text/plain", "UTF-8", code, label, headers, new ByteArrayInputStream(new byte[0]));
    }

    private static InputStream open(File local, MediaByteRange slice) throws IOException {
        FileInputStream input = new FileInputStream(local);
        try { input.getChannel().position(slice.start); }
        catch (IOException exception) { input.close(); throw exception; }
        return new FilterInputStream(input) {
            private long remaining = slice.length;
            @Override public int read() throws IOException {
                if (remaining == 0) return -1;
                int value = super.read();
                if (value >= 0) remaining--;
                return value;
            }
            @Override public int read(byte[] buffer, int start, int count) throws IOException {
                if (count == 0) return 0;
                if (remaining == 0) return -1;
                int read = in.read(buffer, start, (int) Math.min(count, remaining));
                if (read > 0) remaining -= read;
                return read;
            }
            @Override public long skip(long count) throws IOException {
                long skipped = in.skip(Math.max(0, Math.min(count, remaining)));
                remaining -= skipped;
                return skipped;
            }
            @Override public int available() throws IOException { return (int) Math.min(in.available(), remaining); }
        };
    }

    private static String audioType(JSONObject entry, String downloaded) {
        String source = downloaded != null && downloaded.startsWith("audio/") ? downloaded : entry.optString("mime");
        if (source.startsWith("audio/")) return source.split(";", 2)[0].trim();
        String path = Uri.parse(entry.optString("audio")).getPath();
        path = path == null ? "" : path.toLowerCase(Locale.ROOT);
        if (path.endsWith(".m4a") || path.endsWith(".mp4")) return "audio/mp4";
        if (path.endsWith(".aac")) return "audio/aac";
        if (path.endsWith(".ogg") || path.endsWith(".opus")) return "audio/ogg";
        if (path.endsWith(".wav")) return "audio/wav";
        return "audio/mpeg";
    }

    private static String bounded(JSONObject object, String field, int max) {
        String value = object.optString(field, "");
        return value.substring(0, Math.min(value.length(), max));
    }

    static String sha256(String value) throws NoSuchAlgorithmException {
        byte[] source = MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8));
        StringBuilder id = new StringBuilder(64);
        for (byte item : source) id.append(Character.forDigit((item & 255) >>> 4, 16)).append(Character.forDigit(item & 15, 16));
        return id.toString();
    }

    private static String result(boolean ok, String error) {
        try { return new JSONObject().put("ok", ok).put("error", error).toString(); }
        catch (JSONException impossible) { return "{\"ok\":false}"; }
    }
}

