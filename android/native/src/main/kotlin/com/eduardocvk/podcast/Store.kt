package com.eduardocvk.podcast

import android.app.job.JobParameters
import android.app.job.JobService
import android.content.Context
import android.net.Uri
import android.util.AtomicFile
import androidx.compose.runtime.*
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.time.Instant

internal data class FileItem(val episode:Ep,val id:String,val state:String,val bytes:Long,val total:Long,val error:String,val shared:Boolean=false) {
    val ready get()=state=="ready"
}
internal data class Playing(val episode:Ep?=null,val playing:Boolean=false,val position:Double=0.0,val length:Double=0.0,
                            val speed:Float=1f,val next:Ep?=null,val loading:Boolean=false,val error:String="")

internal fun Library.unlistedDownloads(files:List<FileItem>):Set<String> {
    val keys=hashSetOf<String>()
    val audio=hashSetOf<String>()
    lists.forEach { list ->
        list.entries.forEach { e ->
            if(e.key.isNotBlank()) keys.add(e.key)
            if(e.audio.isNotBlank()) audio.add(e.audio)
        }
    }
    return files.filter { it.ready && !it.shared && it.episode.key !in keys && it.episode.audio !in audio }
        .mapTo(mutableSetOf()) { it.id }
}

internal fun Library.resumeList(key:String,preferred:String?):Playlist? =
    lists.filter { l -> l.entries.any { it.key==key } }.minByOrNull {
        when { it.id==preferred -> 0; it.global -> 1; else -> 2 }
    }

internal fun Library.audioItems(entries:List<Ep>,id:String?,offline:Boolean):List<JSONObject> {
    val h=progress
    return entries.map { item ->
        val record=h[item.key]
        item.json(false).put("resume",if(record?.complete==false) record.position else 0.0)
            .put("speedFeed",item.feed).put("playlistId",id).put("offlineOnly",offline)
            .put("download",EpisodeDownloads.sha256(item.key))
    }
}

internal class Store private constructor(val app:Context) {
    companion object {
        private var instance: Store?=null
        @Synchronized fun get(c:Context)=instance ?: Store(c.applicationContext).also { instance=it }
    }
    val scope=CoroutineScope(SupervisorJob()+Dispatchers.Main.immediate)
    val prefs=app.getSharedPreferences("native",0)
    val widgets=WidgetBridge(app)
    val playback=PlaybackBridge(app)
    private val downloads=EpisodeDownloads.get(app)
    private val db=LibraryDb(app)
    @OptIn(ExperimentalCoroutinesApi::class)
    private val io=Dispatchers.IO.limitedParallelism(1)
    private val syncFile=AtomicFile(File(app.filesDir,"sync-state.json"))
    private var persisted=Library()
    private var lastState=""
    private var scheduled:Job?=null
    // The service can be paused from headphones while the activity is stopped.
    private val progressListener=android.content.SharedPreferences.OnSharedPreferenceChangeListener { _,key ->
        if(key!=null && ready && !migrating) task { journal() }
    }
    private val refreshLock=Mutex()
    private val syncLock=Mutex()
    var library by mutableStateOf(Library())
        private set
    var ready by mutableStateOf(false)
    var error by mutableStateOf("")
    var message by mutableStateOf("")
    var refreshing by mutableStateOf(false)
    var syncing by mutableStateOf(false)
    var dark by mutableStateOf(prefs.getBoolean("dark",true))
    var linked by mutableStateOf(prefs.getString("linked","").orEmpty())
    var watchInfo by mutableStateOf("")
    var newKeys by mutableStateOf(emptySet<String>())
    var files by mutableStateOf(emptyList<FileItem>())
    var now by mutableStateOf(Playing())
    var defaultList by mutableStateOf(prefs.getString("destination","").orEmpty())
    var rate by mutableFloatStateOf(prefs.getFloat("rate",1f))
    var rates by mutableStateOf(JSONObject(prefs.getString("rates","{}")!!))
    val destination get()=library.lists.find { it.id==defaultList } ?: library.lists.first { it.global }
    private val init=scope.async {
        try {
            persisted=withContext(io) { db.read() }
            library=(if(persisted.lists.any { it.global }) persisted else persisted.defaults()).pruneGlobal()
            widgets.setTheme(if(dark) "dark" else "light")
            playback.defaults(rate,rates.toString())
            PlaybackBridge.journal(app).registerOnSharedPreferenceChangeListener(progressListener)
            ready=true
            save()
            pollFiles()
        } catch(e:Exception) { error="No se pudo iniciar la biblioteca. "+explain(e) }
    }
    suspend fun initialized() { init.await(); check(ready) }
    private fun explain(e:Throwable) = when(e) {
        is NoSuchElementException -> "La lista o el episodio ya no está disponible."
        is NetworkError, is IllegalStateException, is IllegalArgumentException -> e.message ?: "Operación no disponible"
        is org.json.JSONException -> "Datos no válidos. Comprueba el archivo o el RSS."
        is java.io.IOException -> "No se pudo leer el archivo o conectar con el servidor."
        else -> "No se pudo completar la operación."
    }
    fun task(block:suspend ()->Unit)=scope.launch {
        try { block() } catch(e:CancellationException) { throw e } catch(e:Exception) { message=explain(e) }
    }
    private fun save(ack:String?=null) {
        val snapshot=library
        task {
            withContext(io) {
                db.write(persisted,snapshot)
                persisted=snapshot
                if(ack!=null) playback.acknowledge(ack)
                val lists=JSONArray()
                snapshot.lists.forEach { list ->
                    val entries=JSONArray()
                    list.entries.forEach { e ->
                        val h=snapshot.progress[e.key]
                        entries.put(e.json(false).put("resume",if(h?.complete==false) h.position else 0.0)
                            .put("resumeAt",h?.updated ?: 0L))
                    }
                    lists.put(JSONObject().put("id",list.id).put("name",list.name).put("entries",entries))
                }
                widgets.savePlaylists(lists.toString())
            }
        }
    }
    fun change(next:Library,ack:String?=null,send:Boolean=true) {
        check(ready)
        val previous=library
        library=next
        if(previous.lists!=next.lists) {
            PlaybackService.widgetSession()?.let { session ->
                val playing=session.widgetQueue()[session.queueIndex()]
                val id=playing.str("playlistId")
                val list=next.lists.find { it.id==id }
                if(list!=null && previous.lists.find { it.id==id }?.entries!=list.entries) {
                    val entries=if(playing.optBoolean("offlineOnly")) list.entries.filter { item ->
                        item.local || files.any { it.ready && it.episode.key==item.key }
                    } else list.entries
                    revise(session,entries,playing.str("key"),id,playing.optBoolean("offlineOnly"))
                }
            }
        }
        save(ack)
        if(send && linked.isNotBlank() && scheduled?.isActive!=true) scheduled=task {
            delay(if(ack!=null) 350L else 3000L)
            scheduled=null
            if(linked.isNotBlank()) synchronize()
        }
    }
    fun updateList(list:Playlist) {
        require(list.name.isNotBlank() && list.name.length<=80)
        require(library.lists.none { it.id!=list.id && it.name.equals(list.name,true) }) { "Ese nombre ya existe." }
        val found=library.lists.any { it.id==list.id }
        require(found || library.lists.size<150)
        change(library.copy(lists=if(found) library.lists.map { if(it.id==list.id) list else it } else library.lists+list))
    }
    fun mark(e:Ep,done:Boolean,sourceId:String?=null) {
        val record=e.copy(complete=done,position=0.0,updated=System.currentTimeMillis())
        val lists=if(done) library.lists.map { it.withoutFinished(e,sourceId) } else library.lists
        change(library.copy(lists=lists,history=(listOf(record)+library.history.filterNot { it.key==e.key }).take(250)).pruneGlobal())
    }
    fun subscribe(s:Show) {
        require(library.shows.size<150) { "Máximo de 150 suscripciones." }
        change(library.copy(shows=(library.shows+s).distinctBy { it.feed }))
        message="Suscripción añadida"
    }
    suspend fun load(show:Show) = withContext(Dispatchers.IO) { parseFeed(show,request(show.feed)) }
    suspend fun refresh(only:String?=null,background:Boolean=false) = refreshLock.withLock {
        refreshing=true
        try {
            val shows=library.shows.filter { only==null || it.feed==only }
            val fresh=mutableListOf<Show>()
            shows.chunked(4).forEach { group ->
                fresh+=coroutineScope { group.map { show -> async {
                    try { load(show) } catch(e:CancellationException) { throw e } catch(e:Exception) { null }
                } }.awaitAll().filterNotNull() }
            }
            if(only==null && fresh.isNotEmpty()) prefs.edit().putLong("last",System.currentTimeMillis()).apply()
            val updates=fresh.associateBy { it.feed }
            val additions=mutableListOf<Ep>()
            val changed=library.shows.map { s ->
                val feed=updates[s.feed] ?: return@map s
                val known=s.episodes.flatMap { listOf(it.id,it.audio) }.toSet()
                if(known.isNotEmpty()) additions+=feed.episodes.filter { it.id !in known && it.audio !in known && it.date.isNotBlank() }
                feed.copy(episodes=(feed.episodes+s.episodes).distinctBy { it.id }.sortedByDescending { it.date }.take(250))
            }
            newKeys=newKeys+additions.map { it.key }
            val known=changed.flatMap { it.episodes }.associateBy { it.key }
            val lists=library.lists.map { list -> list.copy(entries=list.entries.map { e ->
                val meta=known[e.key] ?: return@map e
                e.copy(art=e.art.ifBlank { meta.art },podcast=meta.podcast,duration=if(e.duration>0)e.duration else meta.duration)
            }) }
            change(library.copy(shows=changed,lists=lists))
            var failed=0
            for(e in additions) {
                val id=prefs.getString("auto:"+e.feed,null) ?: continue
                val since=prefs.getLong("since:"+e.feed,Long.MAX_VALUE)
                if((runCatching { Instant.parse(e.date).toEpochMilli() }.getOrNull() ?: 0L)<since ||
                    library.history.any { it.complete && (it.key==e.key || it.audio==e.audio) }) continue
                try { download(e,id,prefs.getBoolean("wifi:"+e.feed,true)) }
                catch(ex:CancellationException) { throw ex } catch(ex:Exception) { failed++ }
            }
            if(background) DailyNews.notify(app,additions.size,fresh.size,shows.size)
            else message=when {
                failed>0 -> "$failed descargas automáticas pendientes de revisión."
                fresh.size<shows.size -> "Se actualizaron "+fresh.size+" de "+shows.size+" podcasts."
                else -> "Nuevos episodios · "+additions.size
            }
        } finally { refreshing=false }
    }
    private fun revise(session:PlaybackService,entries:List<Ep>,key:String,id:String,offline:Boolean) {
        val at=entries.indexOfFirst { it.key==key }
        if(at<0) return
        val old=session.widgetQueue()
        if(old.size==entries.size && old.indices.all { old[it].str("key")==entries[it].key }
            && old[at].str("playlistId")==id && old[at].optBoolean("offlineOnly")==offline) return
        session.reviseQueue(library.audioItems(entries,id,offline),at)
    }
    fun play(queue:List<Ep>,e:Ep,playlist:String?=null,offline:Boolean=false) {
        if(now.episode?.key==e.key) {
            if(playlist!=null) PlaybackService.widgetSession()?.let { revise(it,queue,e.key,playlist,offline) }
            playback.toggle()
            return
        }
        val snapshot=library
        val source=if(!offline && playlist==null && queue.size==1) snapshot.resumeList(e.key,prefs.getString("lastList",null)) else null
        val entries=source?.entries ?: queue
        val id=source?.id ?: playlist
        task {
            val payload=withContext(Dispatchers.Default) { JSONArray(snapshot.audioItems(entries,id,offline)).toString() }
            check(playback.load(payload,entries.indexOfFirst { it.key==e.key },rates.optDouble(e.feed,rate.toDouble()).toFloat())) { "No se pudo iniciar el audio." }
            prefs.edit().putString("lastList",id).apply()
        }
    }
    fun speed(value:Float,feed:String?=null) {
        val v=value.coerceIn(.5f,2f)
        if(feed==null) {
            if(!rates.has(now.episode?.feed.orEmpty())) {
                rate=v
                prefs.edit().putFloat("rate",v).apply()
            }
        }
        else {
            rates=JSONObject(rates.toString()).put(feed,v.toDouble())
            prefs.edit().putString("rates",rates.toString()).apply()
        }
        playback.defaults(rate,rates.toString())
        if(feed==null || now.episode?.feed==feed) playback.speed(v)
    }
    fun poll() {
        val raw=playback.state()
        if(raw==lastState) return
        lastState=raw
        val s=JSONObject(raw)
        fun media(key:String):Ep? = s.optJSONObject(key)?.let { j ->
            val e=runCatching { Ep.read(j) }.getOrNull() ?: return@let null
            library.shows.find { it.feed==e.feed }?.episodes?.find { it.key==e.key } ?: e
        }
        now=Playing(media("episode"),s.optBoolean("playing"),s.optDouble("position",0.0),s.optDouble("duration",0.0),
            s.optDouble("speed",1.0).toFloat(),media("next"),s.optBoolean("loading"),s.str("error"))
    }
    suspend fun journal(send:Boolean=true) {
        val records=withContext(io) { JSONArray(playback.progress()).objects() }
        if(records.isEmpty()) return
        val ack=JSONObject()
        var lists=library.lists
        val history=library.progress.toMutableMap()
        for(record in records) {
            val e=Ep.read(record)
            ack.put(e.key,e.updated)
            if(e.updated <= (history[e.key]?.updated ?: 0L)) continue
            history[e.key]=e
            if(e.complete) lists=lists.map { it.withoutFinished(e,record.str("playlistId")) }
        }
        val next=library.copy(lists=lists,history=history.values.sortedByDescending { it.updated }.take(250)).pruneGlobal()
        if(next!=library) change(next,ack.toString(),send)
        else withContext(io) { playback.acknowledge(ack.toString()) }
    }
    suspend fun pollFiles() {
        val items=withContext(io) { JSONArray(downloads.list()).objects() }
        files=items.map { j ->
            val key=j.getString("key")
            val ep=library.lists.firstNotNullOfOrNull { it.entries.find { e->e.key==key } }
                ?: library.shows.firstNotNullOfOrNull { it.episodes.find { e->e.key==key } } ?: Ep.read(j).copy(id=runCatching { JSONArray(key).getString(1) }.getOrDefault(key))
            FileItem(ep,j.getString("id"),j.str("state"),j.optLong("bytes"),j.optLong("total"),j.str("error"),j.optBoolean("shared"))
        }
    }
    private fun result(raw:String) {
        val j=JSONObject(raw)
        check(j.optBoolean("ok")) { j.str("error").ifBlank { "Revisa las descargas." } }
    }
    suspend fun download(e:Ep,id:String=destination.id,wifi:Boolean=false) {
        require(!e.local)
        val list=library.lists.firstOrNull { it.id==id } ?: error("Revisa la playlist de destino.")
        list.add(listOf(e))
        withContext(io) { result(downloads.enqueue(e.json(false).put("wifiOnly",wifi).toString())) }
        library.lists.find { it.id==id }?.let { l -> if(l.entries.none { it.audio==e.audio }) updateList(l.add(listOf(e))) }
        pollFiles()
    }
    suspend fun pause(file:FileItem) {
        withContext(io) { result(downloads.pause(file.id,file.state!="paused")) }
        pollFiles()
    }
    var migrating by mutableStateOf(false)
    var migrationStatus by mutableStateOf("")
    suspend fun verifySaved() {
        val expected=library
        withContext(io) {
            val saved=db.read()
            check(saved.shows.map { it.feed }==expected.shows.map { it.feed } &&
                saved.lists.map { it.id to it.entries.map { e -> e.key } }==expected.lists.map { it.id to it.entries.map { e -> e.key } } &&
                saved.history.map { it.key }==expected.history.map { it.key })
        }
    }
    var copying by mutableStateOf("")
    suspend fun keepDownloads(items:List<FileItem>) {
        if(copying.isNotEmpty()) return
        try {
            items.forEachIndexed { index,f ->
                require(f.shared && f.ready)
                copying="Copiando "+(index+1)+" de "+items.size
                withContext(Dispatchers.IO) { downloads.keepShared(f.episode.json(false),f.bytes) }
            }
            message="Copias guardadas en Native · "+items.size
        } finally {
            copying=""
            pollFiles()
        }
    }
    suspend fun remove(items:List<FileItem>) {
        require(items.none { it.shared }) { "Elimina el original desde Total Podcast." }
        try {
            for(f in items) {
                if(now.episode?.key==f.episode.key) playback.close(true)
                withContext(io) { result(downloads.remove(f.id)) }
            }
        } finally { pollFiles() }
    }
    suspend fun synchronize(key:String=linked,create:Boolean=false) = syncLock.withLock {
        require(key.isNotBlank())
        syncing=true
        try {
            journal(send=false)
            val first=linked!=key
            val start=library.snapshot()
            val sent=withContext(Dispatchers.IO) {
                val base=if(first) Library() else Library.read(JSONObject(String(syncFile.readFully())))
                val local=if(first && !create) start.copy(lists=start.lists.filterNot { it.entries.isEmpty() && it.id.startsWith("podcast-default-") }) else start
                val result=syncLibrary(key,local,base,create)
                val out=syncFile.startWrite()
                try { out.write(result.json().toString().toByteArray()); syncFile.finishWrite(out) }
                catch(e:Exception) { syncFile.failWrite(out); throw e }
                result
            }
            if(first) watchInfo=""
            linked=key
            prefs.edit().putString("linked",key).apply()
            val latest=library.snapshot()
            val merged=if(start==latest) sent else merge(start,latest,sent)
            val attached=merged.withCache(library)
            val next=if(attached.lists.none { it.global }) attached.defaults() else attached
            if(next!=library) {
                val previous=library.progress
                change(next,send=false)
                PlaybackService.widgetSession()?.let { session ->
                    val current=session.queueIndex()
                    session.widgetQueue().forEachIndexed { index,item ->
                        val id=item.str("key")
                        val record=next.progress[id] ?: return@forEachIndexed
                        if(record.updated <= (previous[id]?.updated ?: 0L)) return@forEachIndexed
                        if(index!=current) item.put("resume",if(record.complete) 0.0 else record.position)
                        else if(!record.complete) session.followProgress(id,Math.round(record.position*1000),record.updated)
                    }
                    poll()
                }
            }
            if((first || next.shows.size>latest.shows.size) && next.shows.any { it.episodes.isEmpty() }) task { refresh() }
        } finally { syncing=false }
    }
    fun unlink() {
        check(!syncing)
        scheduled?.cancel()
        prefs.edit().remove("linked").apply()
        linked=""
        watchInfo=""
        syncFile.delete()
    }
    suspend fun watch(method:String,payload:JSONObject?=null) {
        val result=withContext(Dispatchers.IO) { watchCall(prefs.getString("owner","").orEmpty(),linked,method,payload) }
        watchInfo=when(method) {
            "POST" -> { prefs.edit().putString("owner",result.getString("key")).apply(); "Garmin vinculado" }
            "DELETE" -> { prefs.edit().remove("owner").apply(); "Garmin desvinculado" }
            "PUT" -> "Lista enviada. Inicia la sincronización en Garmin."
            else -> watchSummary(result,linked.isNotBlank())
        }
        message=watchInfo
    }
    suspend fun restore(uri:Uri,json:Boolean,name:String) {
        val old=library
        val data=withContext(Dispatchers.IO) {
            val text=String(requireNotNull(app.contentResolver.openInputStream(uri)).limited()).removePrefix("\uFEFF")
            if(json) Library.read(JSONObject(text)).defaults() else importOther(text,old,name)
        }
        if(json) {
            check(linked.isEmpty()) { "Desvincula antes de sustituir la biblioteca local." }
            change(data)
        } else change(merge(old,library,data))
        message="Biblioteca importada"
        if(library.shows.any { it.episodes.isEmpty() }) task { refresh() }
    }
    suspend fun export(uri:Uri) {
        val data=library
        withContext(Dispatchers.IO) {
            val snapshot=data.json()
            snapshot.put("podcasts",JSONArray(data.shows.map { it.json(true) }))
            requireNotNull(app.contentResolver.openOutputStream(uri,"wt")).bufferedWriter().use { it.write(snapshot.toString()) }
        }
        message="Biblioteca exportada"
    }
    suspend fun local(uri:Uri,folder:Boolean,id:String) {
        val entries=withContext(Dispatchers.IO) {
            val rows=if(folder) LocalAudio.registerFolder(app,uri).objects() else listOf(LocalAudio.register(app,uri))
            rows.map { Ep.read(it) }
        }
        updateList(library.lists.first { it.id==id }.add(entries))
    }
    suspend fun durations(id:String) {
        val l=library.lists.first { it.id==id }
        val values=mutableMapOf<String,Int>()
        for(e in l.entries.filter { it.duration==0 }) {
            val seconds=withContext(Dispatchers.IO) {
                if(e.local) LocalAudio.duration(app,e.audio).toInt() else {
                    val reader=android.media.MediaMetadataRetriever()
                    try {
                        reader.setDataSource(e.audio,emptyMap<String,String>())
                        (reader.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull()?.div(1000) ?: 0).toInt()
                    } catch(_:Exception) { 0 } finally { reader.release() }
                }
            }
            if(seconds>0) values[e.key]=seconds
        }
        library.lists.find { it.id==id }?.let { current ->
            updateList(current.copy(entries=current.entries.map { e -> e.copy(duration=values[e.key] ?: e.duration) }))
        }
        message="Duraciones recuperadas · "+values.size
    }
}

class DailyNewsJob: JobService() {
    private var running:Job?=null
    override fun onStartJob(params:JobParameters):Boolean {
        if(!DailyNews.prefs(this).getBoolean("enabled",false)) return false
        val store=Store.get(this)
        running=store.task {
            try { store.initialized(); store.refresh(background=true) }
            finally {
                if(currentCoroutineContext().isActive) { jobFinished(params,false); DailyNews.schedule(this@DailyNewsJob) }
            }
        }
        return true
    }
    override fun onStopJob(params:JobParameters):Boolean { running?.cancel(); return true }
}
