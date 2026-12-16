package com.eduardocvk.podcast;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.content.pm.PackageManager;
import android.content.pm.ProviderInfo;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.Binder;
import android.os.ParcelFileDescriptor;
import java.io.File;
import java.io.IOException;
import java.io.FileNotFoundException;
import java.util.HashSet;
import java.util.Set;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/** Read-only access between the two installed editions. Never accept a path from another app. */
public final class SharedEpisodes extends ContentProvider {
    static final String ORIGINAL = "com.eduardocvk.podcast";
    static final String NATIVE = ORIGINAL + ".nativeapp";
    private static final String SUFFIX = ".completed";
    private static String peer(Context c) {
        String own = c.getPackageName();
        return ORIGINAL.equals(own) ? NATIVE : NATIVE.equals(own) ? ORIGINAL : null;
    }

    static Uri endpoint(Context c) {
        String other = peer(c);
        if (other == null) return null;
        PackageManager pm = c.getPackageManager();
        String authority = other + SUFFIX;
        ProviderInfo info = pm.resolveContentProvider(authority, 0);
        if (info == null || !other.equals(info.packageName)
                || pm.checkSignatures(c.getPackageName(), other) != PackageManager.SIGNATURE_MATCH) return null;
        return Uri.parse("content://" + authority + "/episodes");
    }

    private Context verified() {
        Context c = getContext();
        String other = peer(c);
        if (other != null && other.equals(getCallingPackage())) {
            PackageManager pm = c.getPackageManager();
            try {
                if (pm.getApplicationInfo(other, 0).uid == Binder.getCallingUid()
                        && pm.checkSignatures(c.getPackageName(), other) == PackageManager.SIGNATURE_MATCH) return c;
            } catch (PackageManager.NameNotFoundException ignored) { /* Removed during request. */ }
        }
        throw new SecurityException("Acceso reservado a la otra edición de Total Podcast.");
    }

    // Only an explicit confirmation in the original app can create this in-memory handoff.
    private static byte[] transfer;
    private static String ticket;
    private static long expiry;
    static synchronized String authorize(byte[] data) {
        transfer = data;
        ticket = java.util.UUID.randomUUID().toString();
        expiry = android.os.SystemClock.elapsedRealtime() + 90000;
        String issued = ticket;
        new android.os.Handler(android.os.Looper.getMainLooper()).postDelayed(() -> {
            synchronized (SharedEpisodes.class) {
                if (issued.equals(ticket)) { transfer = null; ticket = null; }
            }
        }, 90000);
        return issued;
    }

    static synchronized byte[] consume(String value) throws FileNotFoundException {
        if (ticket == null || !ticket.equals(value) || android.os.SystemClock.elapsedRealtime() >= expiry)
            throw new FileNotFoundException();
        byte[] result = transfer;
        transfer = null;
        ticket = null;
        return result;
    }

    @Override public boolean onCreate() { return true; }
    @Override public Cursor query(Uri uri, String[] columns, String where, String[] args, String order) {
        Context c = verified();
        if (!"/episodes".equals(uri.getPath())) throw new IllegalArgumentException("Invalid route");
        MatrixCursor out = new MatrixCursor(new String[]{"entry"});
        EpisodeDownloads.get(c).completedRows(out);
        return out;
    }

    @Override public ParcelFileDescriptor openFile(Uri uri, String mode) throws FileNotFoundException {
        Context c = verified();
        String id = uri.getLastPathSegment();
        if (ORIGINAL.equals(c.getPackageName()) && "r".equals(mode) && ("/transfer/" + id).equals(uri.getPath())) {
            return openPipeHelper(uri, "application/octet-stream", null, consume(id), (out, address, mime, opts, data) -> {
                try (java.io.OutputStream stream = new ParcelFileDescriptor.AutoCloseOutputStream(out)) {
                    stream.write(data);
                } catch (IOException ignored) { /* Receiver closed the one-shot stream. */ }
            });
        }
        if (!"r".equals(mode) || id == null || !("/episodes/" + id).equals(uri.getPath())) throw new FileNotFoundException();
        File file = EpisodeDownloads.get(c).completedFile(id);
        if (file == null) throw new FileNotFoundException();
        return ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY);
    }

    @Override public String getType(Uri uri) { return "audio/*"; }
    @Override public Uri insert(Uri uri, ContentValues values) { throw new UnsupportedOperationException(); }
    @Override public int update(Uri uri, ContentValues values, String where, String[] args) { throw new UnsupportedOperationException(); }
    @Override public int delete(Uri uri, String where, String[] args) { throw new UnsupportedOperationException(); }

    static String combine(Context c, String local) {
        try {
            Uri root = endpoint(c);
            if (root == null) return local;
            JSONArray all = new JSONArray(local);
            Set<String> seen = new HashSet<>();
            for (int i=0; i<all.length(); i++) seen.add(all.getJSONObject(i).getString("id"));
            try (Cursor cursor = c.getContentResolver().query(root, null, null, null, null)) {
                while (cursor != null && cursor.moveToNext()) {
                    JSONObject row = new JSONObject(cursor.getString(0));
                    if (seen.add(row.getString("id"))) all.put(row.put("shared", true));
                }
            }
            return all.toString();
        } catch (RuntimeException | JSONException unavailable) {
            android.util.Log.w("SharedEpisodes", "No se pudieron consultar las descargas compartidas.");
            return local;
        }
    }

    static Uri available(Context c, String id) {
        if (id == null || !id.matches("[0-9a-f]{64}")) return null;
        try {
            Uri root = endpoint(c);
            if (root == null) return null;
            Uri uri = Uri.withAppendedPath(root, id);
            try (ParcelFileDescriptor file = c.getContentResolver().openFileDescriptor(uri, "r")) {
                return file != null && file.getStatSize() > 0 ? uri : null;
            }
        } catch (java.io.IOException | RuntimeException unavailable) { return null; }
    }
}
