package com.eduardocvk.podcast;

import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;
import android.util.Log;
import java.time.LocalDate;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.json.JSONArray;
import org.json.JSONObject;

/** Device-only daily totals, independent of the synced last-played positions. */
final class ListeningLog extends SQLiteOpenHelper {
    private static final ExecutorService writer = Executors.newSingleThreadExecutor();
    private static ListeningLog instance;
    static synchronized ListeningLog get(Context context) {
        if (instance == null) instance = new ListeningLog(context.getApplicationContext());
        return instance;
    }
    private ListeningLog(Context context) { super(context, "listening.db", null, 1); }
    @Override public void onCreate(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE listening(day TEXT, episode TEXT, showName TEXT, title TEXT, " +
                "played INTEGER, audio INTEGER, finished INTEGER, lastTime INTEGER, PRIMARY KEY(day,episode))");
    }
    @Override public void onUpgrade(SQLiteDatabase db, int oldVersion, int newVersion) {
        throw new IllegalStateException("Unsupported listening database version");
    }
    void add(JSONObject episode, long played, long audio, boolean finished) {
        if (episode == null || (played <= 0 && !finished)) return;
        String key = episode.optString("key"), title = episode.optString("title"), show = episode.optString("podcast");
        long now = System.currentTimeMillis();
        String day = LocalDate.now().toString();
        writer.execute(() -> {
            try {
                SQLiteDatabase db = getWritableDatabase();
                String id = key;
                db.beginTransaction();
                try {
                    db.execSQL("INSERT OR IGNORE INTO listening VALUES(?,?,?,?,0,0,0,?)",
                            new Object[]{day,id,show,title,now});
                    db.execSQL("UPDATE listening SET played=played+?,audio=audio+?,finished=finished+?,lastTime=? WHERE day=? AND episode=?",
                            new Object[]{played,audio,finished ? 1 : 0,now,day,id});
                    db.setTransactionSuccessful();
                } finally { db.endTransaction(); }
            } catch (Exception error) { Log.w("ListeningLog","No se pudo guardar la escucha"); }
        });
    }
    // Only add the delta from previous imports of the same original daily counter.
    void importTotals(JSONArray rows) throws Exception {
        SQLiteDatabase db = getWritableDatabase();
        db.beginTransaction();
        try {
            db.execSQL("CREATE TABLE IF NOT EXISTS imported(day TEXT,episode TEXT,played INTEGER,audio INTEGER,finished INTEGER,PRIMARY KEY(day,episode))");
            for (int i=0; i<rows.length(); i++) {
                JSONObject row = rows.getJSONObject(i);
                String day = row.getString("day"), key = row.getString("key");
                long played = row.getLong("played"), audio = row.getLong("audio"), count = row.getLong("finished");
                db.execSQL("INSERT OR IGNORE INTO listening VALUES(?,?,?,?,0,0,0,?)",
                        new Object[]{day,key,row.optString("podcast"),row.optString("title"),row.getLong("updatedAt")});
                db.execSQL("INSERT OR IGNORE INTO imported VALUES(?,?,0,0,0)",new Object[]{day,key});
                try (Cursor old = db.rawQuery("SELECT played,audio,finished FROM imported WHERE day=? AND episode=?",new String[]{day,key})) {
                    if (!old.moveToFirst()) throw new IllegalStateException();
                    db.execSQL("UPDATE listening SET played=played+?,audio=audio+?,finished=finished+?,lastTime=max(lastTime,?) WHERE day=? AND episode=?",
                        new Object[]{Math.max(0,played-old.getLong(0)),Math.max(0,audio-old.getLong(1)),Math.max(0,count-old.getLong(2)),row.getLong("updatedAt"),day,key});
                }
                db.execSQL("UPDATE imported SET played=max(played,?),audio=max(audio,?),finished=max(finished,?) WHERE day=? AND episode=?",
                    new Object[]{played,audio,count,day,key});
            }
            db.setTransactionSuccessful();
        } finally { db.endTransaction(); }
    }

    String read() {
        JSONArray rows = new JSONArray();
        try (Cursor c = getReadableDatabase().rawQuery("SELECT day,showName,title,played,audio,finished,lastTime,episode FROM listening ORDER BY lastTime DESC", null)) {
            while (c.moveToNext()) rows.put(new JSONObject().put("key",c.getString(7)).put("day",c.getString(0)).put("podcast",c.getString(1))
                    .put("title",c.getString(2)).put("played",c.getLong(3)).put("audio",c.getLong(4))
                    .put("finished",c.getInt(5)).put("updatedAt",c.getLong(6)));
            return rows.toString();
        } catch (Exception error) { return "null"; }
    }
}
