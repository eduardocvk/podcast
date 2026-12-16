package com.eduardocvk.podcast

import android.content.Context
import android.content.Intent
import kotlinx.coroutines.*
import org.json.JSONArray
import org.json.JSONObject

internal fun migrationIntent(c:Context):Intent {
    check(SharedEpisodes.endpoint(c)!=null) { "Actualiza primero Total Podcast a 0.46.1 en este móvil." }
    return Intent("com.eduardocvk.podcast.TRANSFER").setClassName(SharedEpisodes.ORIGINAL,SharedEpisodes.ORIGINAL+".MainActivity")
}

internal fun readTransfer(c:Context,ticket:String):JSONObject {
    require(ticket.matches(Regex("[a-f0-9-]{36}")))
    val peer=checkNotNull(SharedEpisodes.endpoint(c))
    val address=peer.buildUpon().path("/transfer/"+ticket).build()
    val data=checkNotNull(c.contentResolver.openInputStream(address)) { "Exportación caducada. Inténtalo otra vez." }
    return JSONObject(String(data.limited(64*1024*1024)))
}

internal fun importLibrary(raw:JSONObject,current:Library):Library {
    val root=JSONObject(raw.str("library").ifBlank { """{"podcasts":[],"playlists":[]}""" })
    val history=JSONArray(raw.str("history").ifBlank { "[]" })
    val progress=(history.objects()+raw.rows("journal")).sortedByDescending { it.optLong("updatedAt") }.distinctBy { it.str("key") }
    root.put("history",JSONArray(progress.take(250)))
    val source=Library.read(root)
    val journal=raw.rows("journal").filter { it.optBoolean("complete") && it==progress.find { p->p.str("key")==it.str("key") } }
    val remote=source.copy(lists=source.lists.map { l ->
        l.copy(entries=l.entries.filterNot { e -> e.local || journal.any { it.str("playlistId")==l.id && it.str("key")==e.key } })
    },history=source.history.filterNot { it.local })
    val local=current.copy(lists=current.lists.filterNot { it.entries.isEmpty() && it.id.startsWith("podcast-default-") })
    val combined=merge(Library(),local,remote).defaults()
    check(combined.lists.size<=150 && combined.shows.size<=150 &&
        combined.lists.all { l -> l.entries.size<=1000 && l.entries.count { !it.local }<=500 }) {
        "La combinación supera el límite de la biblioteca. Revisa las listas antes de continuar."
    }
    return combined
}

internal fun verifyLinks(existing:String,watch:String,key:String,owner:String) {
    check(key.isEmpty() || key.matches(Regex("[23456789ABCDEFGHJKLMNPQRSTUVWXYZ]{26}"))) { "Código de biblioteca no válido." }
    check(owner.isEmpty() || owner.matches(Regex("[a-f0-9]{64}"))) { "Código de Garmin no válido." }
    check(existing.isEmpty() || key==existing) { "Native está vinculada a otra biblioteca. No se ha sustituido." }
    check(watch.isEmpty() || owner.isEmpty() || watch==owner) { "Ya hay otro vínculo de Garmin en Native. Se ha conservado." }
}

internal fun Store.importSettings(data:JSONObject) {
    val rules=JSONObject(data.str("rules").ifBlank { "{}" })
    val nextRates=JSONObject(data.str("rates").ifBlank { "{}" })
    val nextRate=data.optDouble("rate",1.0).toFloat().coerceIn(.5f,2f)
    val nextDark=data.str("theme")=="dark"
    val dest=data.str("destination")
    val editor=prefs.edit().putString("destination",dest).putBoolean("dark",nextDark)
        .putBoolean("alpha",data.str("order")=="title").putFloat("rate",nextRate).putString("rates",nextRates.toString())
    rules.optJSONObject("rules")?.let { feeds ->
        for(feed in feeds.keys()) {
            val rule=feeds.getJSONObject(feed)
            editor.putString("auto:"+feed,rule.str("list")).putLong("since:"+feed,rule.optLong("since",System.currentTimeMillis()))
                .putBoolean("wifi:"+feed,rule.optBoolean("wifiOnly",rules.optBoolean("wifiOnly",true)))
        }
    }
    val owner=data.str("owner")
    if(owner.isNotBlank()) editor.putString("owner",owner)
    editor.apply()
    defaultList=dest
    rate=nextRate
    rates=nextRates
    dark=nextDark
    widgets.setTheme(if(dark)"dark" else "light")
    playback.defaults(rate,rates.toString())
    val floating=data.optJSONObject("floating")
    if(floating!=null) app.getSharedPreferences("floating-player",0).edit().putBoolean("compact",floating.optBoolean("compact"))
        .putFloat("x",floating.optDouble("x",.06).toFloat()).putFloat("y",floating.optDouble("y",.64).toFloat()).apply()
    data.optJSONArray("bluetooth")?.let { devices ->
        for(i in 0 until devices.length()) BluetoothPlayback.select(app,devices.getString(i),true)
    }
    DailyNews.prefs(app).edit().putBoolean("enabled",data.optBoolean("daily")).putInt("minutes",data.optInt("minutes",480)).apply()
}

internal suspend fun Store.receiveMigration(ticket:String) {
    if(migrating) return
    migrating=true
    migrationStatus="Leyendo la exportación…"
    try {
        initialized()
        val data=withContext(Dispatchers.IO) { readTransfer(app,ticket) }
        val link=JSONObject(data.str("sync").ifBlank { "{}" })
        val key=link.str("key")
        verifyLinks(linked,prefs.getString("owner","").orEmpty(),key,data.str("owner"))
        val report=mutableListOf<String>()
        val pending=mutableListOf<String>()
        val all=data.rows("downloads")
        val audio=all.filter { it.str("state")=="ready" }
        val local=JSONObject(data.str("library").ifBlank { "{}" }).rows("playlists").flatMap { it.rows("entries") }
            .count { it.str("audio").startsWith("https://podcast.local/local-audio/") }
        if(local>0) pending.add("Vuelve a elegir los archivos locales desde sus carpetas ($local).")
        if(all.size>audio.size) pending.add("Hay "+(all.size-audio.size)+" descargas sin terminar en la app anterior.")
        val merged=importLibrary(data,library)
        change(merged,send=false)
        verifySaved()
        importSettings(data)
        val widget=data.str("widget")
        if(widget.isNotEmpty() && !widgets.selectPlaylist(widget)) pending.add("Elige la playlist del widget.")
        if(!DailyNews.schedule(app)) pending.add("Revisa la programación de novedades.")
        withContext(Dispatchers.IO) { ListeningLog.get(app).importTotals(data.getJSONArray("statistics")) }
        report.add("Biblioteca en Native · "+library.shows.size+" podcasts, "+library.lists.size+" listas y "+library.history.size+" registros de escucha.")
        report.add("Ajustes y estadísticas importados.")
        if(key.isNotBlank()) {
            migrationStatus="Comprobando sincronización…"
            try {
                synchronize(key)
                verifySaved()
                report.add("Biblioteca sincronizada.")
            } catch(e:CancellationException) { throw e }
            catch(e:Exception) { pending.add("Sincronización sin confirmar. Revisa la conexión y repite la importación.") }
        } else report.add("La app anterior no tenía sincronización en la nube.")
        if(data.str("owner").isNotBlank() || linked.isNotBlank()) {
            try { watch("GET");report.add(watchInfo) }
            catch(e:CancellationException) { throw e }
            catch(e:Exception) { pending.add("Comprueba Garmin en Configuración → Garmin → Actualizar estado.") }
        }
        var count=0
        for((i,entry) in audio.withIndex()) {
            migrationStatus="Copiando audio "+(i+1)+" de "+audio.size+"…"
            try {
                withContext(Dispatchers.IO) {
                    val downloads=EpisodeDownloads.get(app)
                    val id=EpisodeDownloads.sha256(entry.getString("key"))
                    if(downloads.completedFile(id)==null) downloads.keepShared(Ep.read(entry).json(false),entry.getLong("bytes"))
                    check(downloads.completedFile(id)!=null)
                }
                count++
            } catch(e:CancellationException) { throw e }
            catch(e:Exception) { pending.add("No se copió «"+entry.str("title")+"». Revisa el espacio libre y vuelve a intentarlo.");break }
        }
        report.add("Audios propios verificados · "+count+" de "+audio.size+".")
        pollFiles()
        if(data.optBoolean("daily") || (data.optJSONArray("bluetooth")?.length() ?: 0)>0)
            report.add("Revisa los permisos de notificaciones y Bluetooth en Native.")
        migrationStatus=(report+pending+if(pending.isEmpty()) "Prueba el audio sin conexión antes de borrar la app anterior."
            else "Hay tareas pendientes. Conserva la app anterior.").joinToString("\n\n")
    } catch(e:CancellationException) { throw e }
    catch(e:Exception) {
        migrationStatus=(if(e is IllegalStateException) e.message else null)?.takeIf { it.startsWith("Native ") || it.startsWith("Ya hay ") || it.startsWith("La combinación") }
            ?: "Importación incompleta. Conserva la app anterior y vuelve a intentarlo."
    } finally { migrating=false }
}
