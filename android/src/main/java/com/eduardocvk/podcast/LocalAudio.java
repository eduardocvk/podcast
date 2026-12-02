package com.eduardocvk.podcast;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.net.Uri;
import android.media.MediaMetadataRetriever;
import android.provider.OpenableColumns;
import android.provider.DocumentsContract;
import android.provider.DocumentsContract.Document;
import java.nio.charset.StandardCharsets;
import java.text.Collator;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

final class LocalAudio {
    private static final String PREFIX = "https://podcast.local/local-audio/";

    static JSONObject register(Context context, Uri uri) throws JSONException {
        if (!"content".equals(uri.getScheme())) throw new IllegalArgumentException("Expected a document URI");
        String title = "Archivo de audio";
        try (Cursor cursor = context.getContentResolver().query(uri,
                new String[]{OpenableColumns.DISPLAY_NAME}, null, null, null)) {
            if (cursor != null && cursor.moveToFirst() && !cursor.isNull(0)) title = cursor.getString(0);
        }
        String mime = context.getContentResolver().getType(uri);
        context.getContentResolver().takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION);
        SharedPreferences.Editor changes = files(context).edit();
        JSONObject entry = record(changes, uri, title, mime);
        save(changes);
        return entry;
    }

    static JSONArray registerFolder(Context context, Uri tree) throws JSONException {
        if (!DocumentsContract.isTreeUri(tree)) throw new IllegalArgumentException("Expected a document tree");
        boolean hasAccess = context.getContentResolver().getPersistedUriPermissions().stream()
                .anyMatch(permission -> permission.isReadPermission() && tree.equals(permission.getUri()));
        if (!hasAccess) context.getContentResolver().takePersistableUriPermission(tree, Intent.FLAG_GRANT_READ_URI_PERMISSION);
        Uri children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree));
        List<JSONObject> entries = new ArrayList<>();
        SharedPreferences.Editor changes = files(context).edit();
        try (Cursor cursor = context.getContentResolver().query(children, new String[]{
                Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME, Document.COLUMN_MIME_TYPE
        }, null, null, null)) {
            if (cursor == null) throw new IllegalStateException("Folder unavailable");
            while (cursor.moveToNext()) {
                String title = cursor.getString(1);
                String mime = cursor.getString(2);
                if (Document.MIME_TYPE_DIR.equals(mime) || !isAudio(title, mime)) continue;
                Uri child = DocumentsContract.buildDocumentUriUsingTree(tree, cursor.getString(0));
                entries.add(record(changes, child, title, mime));
            }
        }
        Collator order = Collator.getInstance();
        entries.sort(Comparator.comparing(item -> item.optString("title"), order));
        save(changes);
        return new JSONArray(entries);
    }

    private static boolean isAudio(String title, String mime) {
        if (mime != null && mime.startsWith("audio/")) return true;
        return title != null && title.toLowerCase(Locale.ROOT).matches(".*\\.(mp3|m4a|m4b|aac|wav|flac|ogg|opus|amr|aiff)");
    }

    private static JSONObject record(SharedPreferences.Editor changes, Uri uri, String title, String mime) throws JSONException {
        if (title == null || title.trim().isEmpty()) title = "Archivo de audio";
        if (title.length() > 300) title = title.substring(0, 300);
        String identity = DocumentsContract.isTreeUri(uri)
                ? DocumentsContract.buildDocumentUri(uri.getAuthority(), DocumentsContract.getDocumentId(uri)).toString()
                : uri.toString();
        String id = UUID.nameUUIDFromBytes(identity.getBytes(StandardCharsets.UTF_8)).toString();
        changes.putString(id, uri.toString());
        return new JSONObject().put("id", id).put("key", "local:" + id).put("title", title)
                .put("audio", PREFIX + id).put("date", "").put("mime", mime == null ? "" : mime)
                .put("podcast", "Archivo local");
    }

    private static void save(SharedPreferences.Editor changes) {
        if (!changes.commit()) {
            throw new IllegalStateException("Could not save document access");
        }
    }

    static long duration(Context context, String audio) {
        if (audio == null || !isLocal(audio)) return 0;
        Uri uri = resolve(context, audio);
        if (uri == null) return 0;
        MediaMetadataRetriever retriever = new MediaMetadataRetriever();
        try {
            retriever.setDataSource(context, uri);
            return Long.parseLong(retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)) / 1000;
        } catch (RuntimeException exception) {
            return 0;
        } finally {
            try { retriever.release(); }
            catch (Exception ignored) { /* Algunos proveedores revocan el acceso al archivo. */ }
        }
    }

    static boolean isLocal(String audio) { return audio.startsWith(PREFIX); }

    static Uri resolve(Context context, String audio) {
        String id = audio.substring(PREFIX.length());
        String uri = files(context).getString(id, null);
        return uri == null ? null : Uri.parse(uri);
    }

    private static SharedPreferences files(Context context) {
        return context.getSharedPreferences("podcast-local-audio", Context.MODE_PRIVATE);
    }
}
