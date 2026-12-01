package com.eduardocvk.podcast;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.net.Uri;
import android.provider.OpenableColumns;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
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
        if (title.trim().isEmpty()) title = "Archivo de audio";
        String mime = context.getContentResolver().getType(uri);
        String id = UUID.nameUUIDFromBytes(uri.toString().getBytes(StandardCharsets.UTF_8)).toString();
        context.getContentResolver().takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION);
        if (!files(context).edit().putString(id, uri.toString()).commit()) {
            throw new IllegalStateException("Could not save document access");
        }
        return new JSONObject().put("id", id).put("key", "local:" + id).put("title", title)
                .put("audio", PREFIX + id).put("date", "").put("mime", mime == null ? "" : mime)
                .put("podcast", "Archivo local");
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
