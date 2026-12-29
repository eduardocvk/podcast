package com.eduardocvk.podcast

import android.content.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.*
import org.json.JSONObject

private const val shareEndpoint="https://odbvjlvjgudvjklnnaym.supabase.co/functions/v1/podcast-episode-share"
private const val listenUrl="https://eduardocvk.github.io/podcast/escuchar/?e="

internal fun Ep.canShare() = !local && audio.startsWith("https://") && http(audio)
internal fun shareStart(minutes:String,seconds:String,duration:Int):Int? {
    val m=minutes.toIntOrNull() ?: return null
    val s=seconds.toIntOrNull() ?: return null
    if(m !in 0..5999 || s !in 0..59) return null
    return (m*60+s).takeIf { duration<=0 || it<duration }
}
internal fun Ep.sharePayload(start:Int,length:Int):JSONObject {
    require(canShare() && start in 0..359999 && (length<=0 || start<length))
    return JSONObject().put("audio",audio).put("title",title).put("podcast",podcast)
        .put("artwork",art).put("duration",length).put("start",start)
}

internal fun Ui.share(e:Ep) {
    val current=s.now.takeIf { it.episode?.key==e.key }
    val start=(current?.position ?: s.library.progress[e.key]?.position ?: 0.0).toInt().coerceAtLeast(0)
    val length=current?.length?.toInt()?.takeIf { it>0 } ?: e.duration
    show("Compartir episodio") { SharePanel(e,start,length) }
}

@Composable private fun SharePanel(e:Ep,point:Int,length:Int) {
    val c=LocalContext.current
    val prefs=remember { c.getSharedPreferences("episode-links",0) }
    val scope=rememberCoroutineScope()
    val key=remember(e.audio) { EpisodeDownloads.sha256(e.audio) }
    var links by remember(key) { mutableStateOf(JSONObject(prefs.getString(key,"{}")!!)) }
    var minutes by remember { mutableStateOf((point/60).toString()) }
    var seconds by remember { mutableStateOf((point%60).toString()) }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf("") }
    val start=shareStart(minutes,seconds,length)
    fun setTime(at:Int) { minutes=(at/60).toString();seconds=(at%60).toString();message="" }
    fun change(at:Int,remove:Boolean) {
        if(busy) return
        busy=true
        message=""
        scope.launch {
            try {
                links=withContext(Dispatchers.IO) {
                    val updated=JSONObject(links.toString())
                    val item=updated.optJSONObject(at.toString())
                    val owner=item?.getString("owner") ?: newCode()
                    val headers=mapOf("X-Link-Owner" to owner)
                    if(remove) {
                        request(shareEndpoint+"?e="+requireNotNull(item).getString("id"),"DELETE",null,headers)
                        updated.remove(at.toString())
                    } else {
                        val response=JSONObject(String(request(shareEndpoint,"POST",e.sharePayload(at,length),headers)))
                        updated.put(at.toString(),JSONObject().put("owner",owner).put("id",response.getString("id")))
                    }
                    check(prefs.edit().putString(key,updated.toString()).commit())
                    updated
                }
                if(remove) message="Enlace desactivado."
            } catch (ex:NetworkError) { message=ex.message.orEmpty() }
            catch (_:Exception) { message="No se pudo gestionar el enlace. Comprueba la conexión." }
            finally { busy=false }
        }
    }
    Text(e.title,maxLines=2)
    Caption("Empezar en"+if(length>0)" · Duración "+clock(length) else "")
    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(minutes,{ if(it.length<=4 && it.all(Char::isDigit)) minutes=it },
            Modifier.weight(1f),label={Text("Minutos")},singleLine=true,enabled=!busy,keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Number))
        OutlinedTextField(seconds,{ if(it.length<=2 && it.all(Char::isDigit)) seconds=it },
            Modifier.weight(1f),label={Text("Segundos")},singleLine=true,enabled=!busy,keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Number))
    }
    Row {
        TextButton({setTime(0)},enabled=!busy) { Text("Inicio") }
        if(point>0) TextButton({setTime(point)},enabled=!busy) { Text(clock(point)) }
    }
    val link=links.optJSONObject(start.toString())
    if(busy) LinearProgressIndicator(Modifier.fillMaxWidth())
    else if(start==null) Caption("Elige un momento anterior al final, con segundos entre 0 y 59.")
    else if(link==null) {
        Caption("Solo para audios públicos. Cualquiera que reciba el enlace podrá escuchar este episodio.")
        Button({change(start,false)},Modifier.fillMaxWidth()) { Text("Crear enlace desde "+clock(start)) }
    } else {
        val url=listenUrl+link.getString("id")
        val text=e.title+" · "+e.podcast+"\nEscuchar desde "+clock(start)+"\n"+url
        fun send(whatsapp:Boolean) {
            val intent=Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT,text)
            if(whatsapp) intent.setPackage("com.whatsapp")
            try { c.startActivity(if(whatsapp) intent else Intent.createChooser(intent,"Compartir episodio")) }
            catch (_:ActivityNotFoundException) { message="WhatsApp no está disponible. Usa Compartir o Copiar." }
        }
        Option("WhatsApp",Icons.Rounded.Send) { send(true) }
        Option("Copiar enlace",Icons.Rounded.ContentCopy) {
            c.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("Total Podcast",url))
            message="Enlace copiado."
        }
        Option("Compartir",Icons.Rounded.Share) { send(false) }
        var confirm by remember(start) { mutableStateOf(false) }
        TextButton({if(confirm) change(start,true) else confirm=true}) { Text(if(confirm)"Confirmar desactivación" else "Desactivar enlace") }
    }
    if(message.isNotEmpty()) Text(message)
    val others=links.keys().asSequence().mapNotNull { it.toIntOrNull() }.filter { it!=start }.sorted().toList()
    if(others.isNotEmpty()) Caption("Otros enlaces de este episodio")
    others.forEach { at -> TextButton({setTime(at)},enabled=!busy) { Text("Desde "+clock(at)) } }
}
