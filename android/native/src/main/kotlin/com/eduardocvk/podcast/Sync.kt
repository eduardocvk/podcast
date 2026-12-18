package com.eduardocvk.podcast

import org.json.JSONObject
import org.json.JSONArray
import java.net.URI
import java.security.SecureRandom

private const val baseUrl = "https://odbvjlvjgudvjklnnaym.supabase.co/functions/v1/podcast-"
private const val alphabet = "23456789ABCDEFGHJKLMNPQRSTUVWXYZ"
internal fun newCode():String {
    val random=SecureRandom()
    return (1..26).map { alphabet[random.nextInt(alphabet.length)] }.joinToString("")
}
internal fun code(value:String)=value.uppercase().filterNot { it.isWhitespace() || it=='-' }

private fun <T> mergeItems(old:List<T>, a:List<T>, b:List<T>, key:(T)->String, conflict:(T?,T?,T?)->T?):List<T> {
    val before=old.associateBy(key)
    val local=a.associateBy(key)
    val remote=b.associateBy(key)
    return (remote.keys+local.keys+before.keys).mapNotNull { k ->
        val x=local[k]
        val y=remote[k]
        val z=before[k]
        when {
            x==y || y==z -> x
            x==z -> y
            else -> conflict(z,x,y)
        }
    }
}

internal fun merge(base:Library, local:Library, remote:Library):Library {
    val shows=mergeItems(base.shows,local.shows,remote.shows,{it.feed}) { _,a,b -> if(a!=null) b else null }
    val lists=mergeItems(base.lists,local.lists,remote.lists,{it.id}) { old,a,b ->
        if(a==null || b==null) a ?: b else {
            val entries=mergeItems(old?.entries.orEmpty(),a.entries,b.entries,{it.key}) { _,x,y ->
                if(x==null || y==null) null else y.copy(art=y.art.ifEmpty { x.art },duration=y.duration.takeIf { it>0 } ?: x.duration)
            }.associateBy { it.key }
            val common=old?.entries.orEmpty().map { it.key }.filter { it in entries }
            val ids=common.toSet()
            fun order(l:Playlist)=l.entries.map { it.key }.filter { it in ids }
            val first=if(order(a)!=common && order(b)==common) a else b
            Playlist(if(b.name==old?.name) a.name else b.name,b.id,
                (first.entries.map { it.key }+entries.keys).distinct().mapNotNull { entries[it] })
        }
    }
    val history=mergeItems(base.history,local.history,remote.history,{it.key}) { _,a,b ->
        if((a?.updated ?: -1)>(b?.updated ?: -1)) a else b
    }.sortedByDescending { it.updated }.take(250)
    return Library(shows,lists,history).pruneGlobal()
}

internal fun syncLibrary(key:String,local:Library,base:Library,create:Boolean):Library {
    require(key.length==26 && key.all { it in alphabet }) { "El código debe tener 26 caracteres válidos." }
    fun call(method:String, body:JSONObject?=null)=JSONObject(String(request(baseUrl+"library-sync",method,body,mapOf("X-Podcast-Library" to key))))
    if(create) {
        call("POST",JSONObject().put("snapshot",local.json()))
        return local
    }
    repeat(3) {
        val response=call("GET")
        val remote=Library.read(response.getJSONObject("snapshot"))
        val next=merge(base,local,remote)
        if(next==remote) return remote
        try {
            call("PUT",JSONObject().put("revision",response.getLong("revision")).put("snapshot",next.json()))
            return next
        } catch(e:NetworkError) { if(e.status!=409) throw e }
    }
    error("La biblioteca ha cambiado en otro equipo. Vuelve a sincronizar.")
}

internal fun watchPayload(lists:List<Playlist>):JSONObject {
    val episodes=linkedMapOf<String,JSONObject>()
    val sources=JSONArray()
    require(lists.size in 1..3)
    for (list in lists) {
        val ids=JSONArray()
        for(e in list.entries) {
            require(!e.local && e.audio.startsWith("https://")) { "El reloj necesita una dirección HTTPS pública para cada episodio." }
            val ext=URI(e.audio).path.substringAfterLast('.',"").lowercase()
            val format=when(e.mime) {
                "audio/mpeg","audio/mp3" -> "mp3"
                "audio/mp4","audio/x-m4a" -> "m4a"
                "audio/wav","audio/x-wav" -> "wav"
                else -> when {
                    ext in setOf("mp3","m4a","wav") -> ext
                    ext in setOf("ogg","opus","flac","mp4","m3u8","webm","aac") || e.mime.startsWith("audio/") -> error("Formato incompatible con el reloj.")
                    else -> "mp3"
                }
            }
            val id=EpisodeDownloads.sha256(e.key).take(32)
            ids.put(id)
            val item=e.json(false).put("id",id).put("title",e.title.take(90)).put("podcast",e.podcast.take(65))
                .put("url",e.audio).put("format",format)
            item.remove("audio")
            episodes[id]=item
        }
        if(ids.length()>0) sources.put(JSONObject().put("name",list.name.take(50)).put("ids",ids))
    }
    require(episodes.size<=12) { "Elige hasta doce episodios distintos." }
    return JSONObject().put("lists",sources).put("episodes",JSONArray(episodes.values))
}

internal fun watchSummary(result:JSONObject,shared:Boolean):String {
    val names=result.rows("lists").joinToString(", ") { it.str("name") }
    val status=if(shared && result.optBoolean("progressLinked")) "Garmin compartido con tu biblioteca" else "Garmin vinculado"
    val last=runCatching { java.time.Instant.parse(result.str("lastSyncAt")).atZone(java.time.ZoneId.systemDefault())
        .format(java.time.format.DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm")) }.getOrNull()
    return listOf(status,names,result.optInt("total").toString()+" episodios",
        if(last==null) "Pendiente de sincronizar" else "Última sincronización "+last).filter { it.isNotBlank() }.joinToString(" · ")
}

internal fun watchCall(owner:String,library:String,method:String,body:JSONObject?=null):JSONObject {
    val headers=mutableMapOf<String,String>()
    if(owner.isNotBlank() && method!="POST") headers["X-Podcast-Key"]=owner
    if(library.isNotBlank()) headers["X-Podcast-Library"]=library
    val action=if(method=="POST") "claim" else "owner"
    return JSONObject(String(request(baseUrl+"watch-sync?action="+action,method,body,headers)))
}
