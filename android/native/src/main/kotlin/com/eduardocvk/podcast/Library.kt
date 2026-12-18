package com.eduardocvk.podcast

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import org.json.JSONArray
import org.json.JSONObject
import java.net.URI
import java.util.UUID

internal fun JSONArray.objects() = List(length()) { getJSONObject(it) }
internal fun JSONObject.rows(key: String) = optJSONArray(key)?.objects().orEmpty()
internal fun JSONObject.str(key: String) = if (isNull(key)) "" else optString(key)
internal fun http(s: String) = runCatching {
    val url = URI(s)
    url.scheme in listOf("https", "http") && !url.host.isNullOrEmpty() && url.rawUserInfo == null
}.getOrDefault(false)

internal fun episodeKey(feed: String, id: String) =
    JSONArray().put(feed).put(id).toString().replace("\\/", "/")

internal data class Ep(
    val key: String, val title: String, val podcast: String, val audio: String,
    val id: String = key, val art: String = "", val date: String = "", val mime: String = "",
    val duration: Int = 0, val description: String = "", val position: Double = 0.0,
    val complete: Boolean = false, val updated: Long = 0
) {
    val feed get() = runCatching { JSONArray(key).getString(0) }.getOrDefault("")
    val local get() = LocalAudio.isLocal(audio)
    fun json(cache: Boolean = true, history: Boolean = false): JSONObject {
        val j = JSONObject().put("key",key).put("id",id.take(2048)).put("title",title.take(300))
            .put("podcast",podcast.take(300)).put("audio",audio).put("date",date.take(40)).put("mime",mime.take(80))
        if (duration > 0) j.put("duration",duration)
        if (http(art)) j.put("artwork",art)
        if (cache && description.isNotBlank()) j.put("description",description.take(12000))
        if (history) j.put("position",position).put("complete",complete).put("updatedAt",updated)
        return j
    }
    companion object {
        fun read(j: JSONObject, show: Show? = null): Ep {
            val audio = j.str("audio")
            require(http(audio)) { "Dirección de audio incorrecta" }
            val id = j.str("id").ifBlank { audio }
            val key = show?.let { episodeKey(it.feed,id) } ?: j.str("key").ifBlank { id }
            return Ep(key,j.str("title").ifBlank { "Episodio" },show?.title ?: j.str("podcast"),audio,id,
                j.str("artwork").ifBlank { show?.art.orEmpty() },j.str("date"),j.str("mime"),j.optInt("duration"),
                j.str("description"),j.optDouble("position",0.0),j.optBoolean("complete"),j.optLong("updatedAt"))
        }
    }
}

internal data class Show(val feed: String, val title: String, val art: String = "", val author: String = "",
                         val catalogue: String = "", val episodes: List<Ep> = emptyList()) {
    fun json(cache: Boolean): JSONObject {
        val j = JSONObject().put("feed",feed).put("title",title).put("author",author).put("catalogueId",catalogue)
        if (http(art)) j.put("artwork",art)
        if (cache) j.put("episodes",JSONArray(episodes.map { it.json() }))
        return j
    }
    companion object {
        fun read(j: JSONObject): Show {
            val s = Show(j.getString("feed"),j.getString("title"),j.str("artwork"),j.str("author"),j.str("catalogueId"))
            require(http(s.feed)) { "Dirección RSS incorrecta" }
            return s.copy(episodes=j.rows("episodes").take(250).map { Ep.read(it,s) }.distinctBy { it.key })
        }
    }
}

internal data class Playlist(val name: String, val id: String = UUID.randomUUID().toString(),val entries: List<Ep> = emptyList()) {
    val running get() = name.trim().equals("Correr",true)
    val global get() = name.trim().equals("Global",true)
    fun json(cache: Boolean) = JSONObject().put("id",id).put("name",name)
        .put("entries",JSONArray(entries.filter { cache || !it.local }.map { it.json(cache) }))
    fun withoutFinished(e:Ep,sourceId:String?):Playlist =
        if(id!=sourceId || global) this else copy(entries=entries.filterNot { it.key==e.key })
    fun add(items: List<Ep>): Playlist {
        val next = (entries + items).distinctBy { it.key }
        require(next.size <= 1000 && next.count { !it.local } <= 500) { "La playlist está llena." }
        return copy(entries=next)
    }
}

internal data class Library(val shows: List<Show> = emptyList(), val lists: List<Playlist> = emptyList(),
                            val history: List<Ep> = emptyList()) {
    val progress by lazy { history.associateBy { it.key } }
    // Global holds pending episodes. Other lists keep their copies unless
    // playback finished there. Imported episodes may have a different key.
    fun pruneGlobal(): Library {
        if(history.none { it.complete }) return this
        val audio=history.filter { it.audio.isNotBlank() }.sortedBy { it.updated }.associateBy { it.audio }
        return copy(lists=lists.map { list ->
            if(!list.global) list else list.copy(entries=list.entries.filterNot { entry ->
                val direct=progress[entry.key]
                val alias=audio[entry.audio]
                val latest=if(alias!=null && (direct==null || alias.updated>direct.updated)) alias else direct
                latest?.complete==true
            })
        })
    }
    fun defaults(): Library {
        val missing = listOf("Global","Correr","Guardados").filter { name -> lists.none { it.name.trim().equals(name,true) } }
        return copy(lists=lists + missing.map { Playlist(it,("podcast-default-"+it.lowercase()).takeUnless { id -> lists.any { l -> l.id==id } } ?: UUID.randomUUID().toString()) })
    }
    fun transfer(keys: Set<String>, from: String, to: String?, move: Boolean): Library {
        val items = lists.first { it.id==from }.entries.filter { it.key in keys }
        require(to == null || to != from && lists.any { it.id==to })
        return copy(lists=lists.map { l ->
            when {
                l.id==to -> l.add(items)
                move && l.id==from -> l.copy(entries=l.entries.filterNot { it.key in keys })
                else -> l
            }
        })
    }
    fun json(cache: Boolean = false) = JSONObject().put("podcasts",JSONArray(shows.map { it.json(cache) }))
        .put("playlists",JSONArray(lists.map { it.json(cache) }))
        .put("history",JSONArray(history.filter { cache || !it.local }.map { it.json(cache,true) }))
    fun snapshot() = Library(shows.map { it.copy(episodes=emptyList()) },
        lists.map { l -> l.copy(entries=l.entries.filterNot { it.local }.map { it.copy(description="",position=0.0,complete=false,updated=0) }) },
        history.filterNot { it.local }.map { it.copy(description="") })
    fun withCache(local: Library): Library {
        val feeds = local.shows.associateBy { it.feed }
        return copy(shows=shows.map { s -> s.copy(episodes=feeds[s.feed]?.episodes.orEmpty(),art=s.art.ifEmpty { feeds[s.feed]?.art.orEmpty() }) },
            lists=lists.map { l ->
                val entries=l.entries.toMutableList()
                local.lists.find { it.id==l.id }?.entries?.forEachIndexed { index,e -> if(e.local) entries.add(index.coerceAtMost(entries.size),e) }
                l.copy(entries=entries)
            },history=(history+local.history.filter { it.local }).sortedByDescending { it.updated }.take(250))
    }
    companion object {
        fun read(j: JSONObject): Library {
            val shows=j.getJSONArray("podcasts").objects().map { Show.read(it) }
            val lists=j.getJSONArray("playlists").objects().map { l ->
                Playlist(l.getString("name"),l.getString("id")).add(l.getJSONArray("entries").objects().map { Ep.read(it) })
            }
            require(shows.size<=150 && lists.size<=150 && lists.distinctBy { it.id }.size==lists.size)
            return Library(shows.distinctBy { it.feed },lists,j.rows("history").map { Ep.read(it) }.sortedByDescending { it.updated }.take(250))
        }
    }
}

// Separate rows for each feed, playlist and history item avoid rewriting RSS data on playback ticks.
internal class LibraryDb(context: Context): SQLiteOpenHelper(context,"native-library.db",null,1) {
    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE library(kind TEXT, id TEXT, ordinal INTEGER, part INTEGER, data BLOB, PRIMARY KEY(kind,id,part))")
    }
    override fun onUpgrade(db: SQLiteDatabase, oldVersion:Int, newVersion:Int) = error("Versión de biblioteca incompatible")
    fun read(): Library {
        val root = JSONObject()
        for (kind in listOf("podcasts","playlists","history")) {
            val result=JSONArray()
            val bytes = java.io.ByteArrayOutputStream()
            readableDatabase.rawQuery("SELECT part,data FROM library WHERE kind=? ORDER BY ordinal,part",arrayOf(kind)).use { c ->
                while(c.moveToNext()) {
                    if(c.getInt(0)==0 && bytes.size()>0) {
                        result.put(JSONObject(bytes.toString("UTF-8")))
                        bytes.reset()
                    }
                    bytes.write(c.getBlob(1))
                }
            }
            if(bytes.size()>0) result.put(JSONObject(bytes.toString("UTF-8")))
            root.put(kind,result)
        }
        return Library.read(root)
    }
    fun write(old: Library, next: Library) {
        val db=writableDatabase
        fun <T> update(kind:String, before:List<T>, after:List<T>, id:(T)->String, data:(T)->JSONObject) {
            if(before===after) return
            val existing=before.associateBy(id)
            val keys=after.map(id).toSet()
            for(key in existing.keys - keys) db.delete("library","kind=? AND id=?",arrayOf(kind,key))
            after.forEachIndexed { i,item ->
                val key=id(item)
                if(existing[key]!=item) {
                    // Android CursorWindow cannot return a whole large feed in one row.
                    db.delete("library","kind=? AND id=?",arrayOf(kind,key))
                    val bytes=data(item).toString().toByteArray()
                    val step=256*1024
                    for(offset in bytes.indices step step) {
                        val part=bytes.copyOfRange(offset,minOf(bytes.size,offset+step))
                        db.execSQL("INSERT INTO library VALUES(?,?,?,?,?)",arrayOf<Any>(kind,key,i,offset/step,part))
                    }
                }
                else if(before.getOrNull(i)!=item) db.execSQL("UPDATE library SET ordinal=? WHERE kind=? AND id=?",arrayOf<Any>(i,kind,key))
            }
        }
        db.beginTransaction()
        try {
            update("podcasts",old.shows,next.shows,{it.feed},{it.json(true)})
            update("playlists",old.lists,next.lists,{it.id},{it.json(true)})
            update("history",old.history,next.history,{it.key},{it.json(true,true)})
            db.setTransactionSuccessful()
        } finally { db.endTransaction() }
    }
}
