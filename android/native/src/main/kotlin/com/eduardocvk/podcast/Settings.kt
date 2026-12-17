@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class, androidx.compose.material3.ExperimentalMaterial3Api::class)
package com.eduardocvk.podcast

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.*
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.pager.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import androidx.compose.ui.window.Dialog
import coil.compose.AsyncImage
import kotlinx.coroutines.*
import org.json.JSONObject
import org.json.JSONArray
import java.time.*
import java.time.format.DateTimeFormatter
import kotlin.math.*

@Composable internal fun AutoSettings(show:Show) {
    val u=ui
    val s=u.s
    val prefs=s.prefs
    val rule="auto:"+show.feed
    val wifiKey="wifi:"+show.feed
    var dest by remember { mutableStateOf(prefs.getString(rule,null)) }
    var wifi by remember { mutableStateOf(prefs.getBoolean(wifiKey,true)) }
    Text("Velocidad predeterminada",fontWeight=FontWeight.Bold)
    var rate by remember { mutableIntStateOf((s.rates.optDouble(show.feed,s.rate.toDouble())*10).roundToInt()) }
    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceEvenly,verticalAlignment=Alignment.CenterVertically) {
        Tool(Icons.Rounded.Remove,"Reducir",enabled=rate>5) {rate--;s.speed(rate/10f,show.feed)}
        Text(rateLabel(rate/10f),fontSize=22.sp)
        Tool(Icons.Rounded.Add,"Aumentar",enabled=rate<20) {rate++;s.speed(rate/10f,show.feed)}
    }
    Section("Descargas inteligentes")
    Toggle("Descargar nuevos episodios",dest!=null) { enabled ->
        dest=if(enabled)s.destination.id else null
        prefs.edit().putString(rule,dest).putLong("since:"+show.feed,System.currentTimeMillis()).apply()
    }
    if(dest!=null) {
        Caption("Solo se descargarán capítulos publicados tras la activación.")
        Toggle("Solo por wifi",wifi) {wifi=it;prefs.edit().putBoolean(wifiKey,it).apply()}
        s.library.lists.forEach { list ->
            Toggle(list.name,dest==list.id) {dest=list.id;prefs.edit().putString(rule,list.id).apply()}
        }
    }
}
@Composable private fun Toggle(name:String,checked:Boolean,set:(Boolean)->Unit) {
    Row(Modifier.fillMaxWidth().clip(round).clickable { set(!checked) }.padding(start=4.dp,end=4.dp),verticalAlignment=Alignment.CenterVertically) {
        Text(name,Modifier.weight(1f),fontSize=15.sp)
        Switch(checked,set)
    }
}

@Composable internal fun SettingsScreen() {
    val u=ui
    val s=u.s
    val c=LocalContext.current
    val daily=DailyNews.prefs(c)
    var minutes by remember(s.migrationStatus) { mutableIntStateOf(daily.getInt("minutes",480)) }
    var enabled by remember(s.migrationStatus) { mutableStateOf(daily.getBoolean("enabled",false)) }
    fun schedule(on:Boolean,time:Int) {
        val old=minutes
        val prev=enabled
        daily.edit().putBoolean("enabled",on).putInt("minutes",time).apply()
        if(DailyNews.schedule(c)) {
            minutes=time;enabled=on
            if(on && !DailyNews.notificationsAllowed(c))u.permission()
        } else {
            daily.edit().putBoolean("enabled",prev).putInt("minutes",old).apply()
            s.message="No se pudo programar la actualización."
        }
    }
    Column(Modifier.fillMaxSize()) {
        Header("Configuración")
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(8.dp)) {
            Row(Modifier.fillMaxWidth().background(soft,round).padding(10.dp),verticalAlignment=Alignment.CenterVertically) {
                Text("Tema",Modifier.weight(1f).padding(start=6.dp),fontWeight=FontWeight.Bold)
                Box(Modifier.width((157*LocalDensity.current.fontScale).coerceIn(157f,210f).dp)) { Chips(listOf("Claro","Oscuro"),if(s.dark)1 else 0) {
                    s.dark=it==1;s.prefs.edit().putBoolean("dark",s.dark).apply();s.widgets.setTheme(if(s.dark)"dark" else "light") }
                }
            }
            if (Speakers.ready) {
                Row(Modifier.fillMaxWidth(), verticalAlignment=Alignment.CenterVertically) {
                    Text(Speakers.name ?: "Mando Cast",Modifier.weight(1f),fontWeight=FontWeight.Bold)
                    SpeakerButton(null,s.dark)
                }
                if (Speakers.name == null) Caption("Para controlar la web, elige el altavoz que ya está reproduciendo.")
                else {
                    Caption("Pulsa el icono de varios altavoces para añadir o quitar dispositivos compatibles.")
                    Caption(Speakers.remoteTitle.ifBlank { "Sin contenido en el receptor" })
                    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceEvenly) {
                        Tool(Icons.Rounded.FastRewind,"Retroceder 30 segundos") { Speakers.skipRemote(-30) }
                        Tool(if(Speakers.playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                            if(Speakers.playing) "Pausar" else "Reproducir") { Speakers.toggleRemote() }
                        Tool(Icons.Rounded.FastForward,"Avanzar 30 segundos") { Speakers.skipRemote(30) }
                        if(Speakers.monitoring) Tool(Icons.Rounded.LinkOff,"Salir del mando sin detener el audio") { Speakers.leave() }
                    }
                }
            }
            ListeningShortcuts()
            Section("Preferencias")
            Option("Playlist del widget",Icons.Rounded.Widgets) {
                u.pickList("Widget · "+s.library.lists.find { it.id==s.widgets.selectedPlaylist() }?.name.orEmpty()) {
                    if(!s.widgets.selectPlaylist(it.id))s.message="No se encontró esa playlist."
                }
            }
            Option("Descargas · "+s.destination.name,Icons.Rounded.Download) {
                u.pickList("Destino de las descargas") { l -> s.defaultList=l.id;s.prefs.edit().putString("destination",l.id).apply() }
            }
            Option("Novedades · "+if(enabled)"%02d:%02d".format(minutes/60,minutes%60) else "Manual",Icons.Rounded.Schedule) {
                u.show("Novedades") {
                    Toggle("Actualizar a diario",enabled) {schedule(it,minutes)}
                    Option("Hora · "+"%02d:%02d".format(minutes/60,minutes%60)) {
                        android.app.TimePickerDialog(c,{_,h,m->schedule(true,60*h+m)},minutes/60,minutes%60,true).show()
                    }
                    Caption("Notificación silenciosa con el número de capítulos nuevos. Android puede aplazar la actualización.")
                }
            }
            Section("Dispositivos")
            Option("Bluetooth",Icons.Rounded.Bluetooth) { c.startActivity(Intent(c,BluetoothSettingsActivity::class.java)) }
            Option("Garmin",Icons.Rounded.Watch) { u.show("Garmin") { WatchSettings() } }
            Option("Minirreproductor flotante",Icons.Rounded.PictureInPictureAlt) {
                if(s.now.episode==null) s.message="Inicia primero un episodio." else u.floating()
            }
            Section("Biblioteca")
            Option(if(s.migrationStatus.isBlank()) "Importar de Total Podcast" else "Importación de Total Podcast",Icons.Rounded.MoveToInbox) {
                u.show("Importar de Total Podcast") { MigrationReport() }
            }
            Option("Sincronización · "+if(s.linked.isEmpty())"Sin vincular" else "Vinculada",Icons.Rounded.Sync) {
                u.show("Sincronización") { LibrarySettings() }
            }
            Option("Importar y exportar",Icons.Rounded.FolderOpen) {
                u.show("Importar y exportar") {
                    Caption("La copia incluye suscripciones, listas e historial. Los audios y archivos locales se gestionan por separado.")
                    Option("Importar biblioteca JSON") { u.modal=null;u.pickFile("json") }
                    Option("Exportar biblioteca JSON") { u.modal=null;u.pickFile("export") }
                    Option("Importar de Podcast Addict · OPML o M3U") { u.modal=null;u.pickFile("other") }
                }
            }
            Caption("Total Podcast Native · "+BuildConfig.VERSION_NAME.removeSuffix("-native")+" · Media3")
            Spacer(Modifier.height(6.dp))
        }
    }
}

@Composable internal fun MigrationReport() {
    val u=ui
    val s=u.s
    if(s.migrationStatus.isNotEmpty()) Text(s.migrationStatus,fontSize=14.sp)
    if(s.migrating) LinearProgressIndicator(Modifier.fillMaxWidth())
    else {
        Text("Actualiza la app anterior a 0.46.1 y pausa la reproducción. Se combinarán las bibliotecas, se importarán los ajustes y vínculos de sincronización y Garmin y se copiarán los audios terminados. Se necesita espacio para otra copia. Los originales se conservan.",fontSize=14.sp)
        Button(onClick={u.modal=null;u.migrate()},modifier=Modifier.fillMaxWidth(),enabled=!s.syncing && s.copying.isEmpty()) {
            Text("Importar desde la otra app")
        }
    }
}

@Composable private fun WatchSettings() {
    val u=ui
    val s=u.s
    var checking by remember { mutableStateOf(false) }
    fun checkWatch() {
        if(checking) return
        checking=true
        s.task {
            try { s.watch("GET") }
            catch(e:NetworkError) {
                s.watchInfo=if(e.status==404 && s.linked.isNotEmpty())
                    "Abre Configuración → Reloj Garmin → Actualizar estado en la app anterior con la misma biblioteca y vuelve a comprobar aquí."
                    else e.message ?: "No se pudo consultar el reloj."
            } catch(e:java.io.IOException) { s.watchInfo="No se pudo consultar Garmin. Comprueba la conexión." }
            finally { checking=false }
        }
    }
    LaunchedEffect(s.linked) { if(s.linked.isNotEmpty()) checkWatch() }
    if(checking) LinearProgressIndicator(Modifier.fillMaxWidth())
    else Text(s.watchInfo.ifBlank { "Vincula la misma biblioteca en ambas apps para compartir Garmin. Envía los episodios desde Correr." },fontSize=14.sp)
    Option("Actualizar estado") {checkWatch()}
    Option("Introducir código del reloj") {
        u.prompt("Vincular Garmin",label="Código del reloj") { raw ->s.task { s.watch("POST",JSONObject().put("code",code(raw))) } }
    }
    Option("Desvincular Garmin") {
        u.confirm("Desvincular Garmin","Se desvinculará el reloj de todos los dispositivos que usen esta biblioteca.") {s.task { s.watch("DELETE") }}
    }
}

@Composable private fun ListeningShortcuts() {
    val u=ui
    val style=MaterialTheme.typography.labelLarge.copy(fontSize=14.sp,letterSpacing=0.sp)
    val measure=rememberTextMeasurer()
    val labelWidth=with(LocalDensity.current) { measure.measure("Estadísticas",style).size.width.toDp() }
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val stack=(maxWidth-8.dp)/2 < labelWidth+48.dp
        @Composable fun shortcut(stats:Boolean,mod:Modifier) {
            val label=if(stats)"Estadísticas" else "Historial"
            Row(mod.heightIn(min=48.dp).clip(round).background(soft)
                .clickable {u.show(label) { History(stats) }}.padding(horizontal=8.dp,vertical=8.dp),
                horizontalArrangement=Arrangement.spacedBy(7.dp,Alignment.CenterHorizontally),
                verticalAlignment=Alignment.CenterVertically) {
                Icon(if(stats)Icons.Rounded.BarChart else Icons.Rounded.History,null,Modifier.size(19.dp),tint=mint)
                Text(label,style=style,maxLines=1)
            }
        }
        if(stack) Column(verticalArrangement=Arrangement.spacedBy(6.dp)) {
            shortcut(false,Modifier.fillMaxWidth())
            shortcut(true,Modifier.fillMaxWidth())
        } else Row(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
            shortcut(false,Modifier.weight(1f))
            shortcut(true,Modifier.weight(1f))
        }
    }
}

internal fun copyLibraryCode(context:Context,value:String) {
    val clip=ClipData.newPlainText("Código privado de Total Podcast",code(value))
    if(android.os.Build.VERSION.SDK_INT>=android.os.Build.VERSION_CODES.N)
        clip.description.extras=android.os.PersistableBundle().apply { putBoolean("android.content.extra.IS_SENSITIVE",true) }
    checkNotNull(context.getSystemService(ClipboardManager::class.java)).setPrimaryClip(clip)
}

@Composable private fun PrivateCode() {
    val s=ui.s
    val context=LocalContext.current
    var feedback by remember(s.linked) { mutableStateOf("") }
    androidx.compose.foundation.text.selection.SelectionContainer {Text(s.linked.chunked(5).joinToString(" "))}
    Button(onClick={
        feedback=try {
            copyLibraryCode(context,s.linked)
            "Código copiado."
        } catch(e:RuntimeException) { "No se pudo copiar. Mantén pulsado el código para seleccionarlo." }
    },modifier=Modifier.fillMaxWidth(),enabled=s.linked.isNotEmpty()) {
        Icon(Icons.Rounded.ContentCopy,null,Modifier.size(18.dp))
        Spacer(Modifier.width(8.dp))
        Text("Copiar código")
    }
    if(feedback.isNotEmpty()) Caption(feedback)
    Text("Quien tenga este código puede consultar y modificar tu biblioteca.",fontSize=13.sp)
}

@Composable private fun LibrarySettings() {
    val u=ui
    val s=u.s
    if(s.syncing) {LinearProgressIndicator(Modifier.fillMaxWidth());return}
    if(s.linked.isEmpty()) {
        Text("Si ya usas Total Podcast, copia el código privado de Configuración → Sincronización en la otra app y vincula aquí esa biblioteca.",fontSize=14.sp)
        Option("Vincular biblioteca existente") {
            u.prompt("Código privado de la biblioteca",label="Código de 26 caracteres") { input ->
                u.confirm("Vincular biblioteca","Se combinarán las listas, suscripciones e historial y se enviarán los cambios a los dispositivos vinculados.") {
                    s.task { s.synchronize(code(input));s.message="Biblioteca vinculada" }
                }
            }
        }
        Option("Crear una biblioteca en la nube") {
            u.confirm("Crear biblioteca","Se enviarán tus listas, suscripciones e historial a la nube.") {
                s.task {s.synchronize(newCode(),true);u.show("Código privado") { PrivateCode() }}
            }
        }
    } else {
        Option("Sincronizar ahora") {u.modal=null;s.task {s.synchronize();s.message="Biblioteca sincronizada"}}
        Option("Mostrar código privado") {u.show("Código privado") { PrivateCode() }}
        Option("Desvincular este dispositivo") {u.confirm("Desvincular","La biblioteca local y la compartida se conservarán.") {s.unlink()}}
    }
}

@Composable private fun History(stats:Boolean) {
    val u=ui
    val s=u.s
    val entries by produceState<List<JSONObject>?>(null) {
        value=withContext(Dispatchers.IO) { runCatching { JSONArray(s.playback.statistics()).objects() }.getOrNull() }
    }
    val rows=entries
    if(rows==null) {Caption("Consultando actividad…");return}
    if(stats) {
        var period by remember { mutableIntStateOf(1) }
        Chips(listOf("7 días","30 días","Todo"),period) {period=it}
        val start=LocalDate.now().minusDays(if(period==0)6 else 29).toString()
        val selected=rows.filter {period==2 || it.str("day")>=start}
        fun total(items:List<JSONObject>,field:String)=clock((items.sumOf {it.optLong(field)}/1000).toInt())
        Text(total(selected,"played"),fontSize=30.sp,fontWeight=FontWeight.Bold,color=mint)
        Caption("Tiempo de escucha · "+total(selected,"audio")+" de audio")
        Text("Completados · "+selected.sumOf {it.optInt("finished")})
        Text("Días de escucha · "+selected.distinctBy { it.str("day") }.size)
        selected.groupBy {it.str("podcast")}.entries.sortedByDescending { it.value.sumOf { r->r.optLong("played") } }.forEach {
            Section(it.key,total(it.value,"played"))
        }
    } else {
        var date by remember { mutableStateOf("") }
        val c=LocalContext.current
        Option(date.ifEmpty { "Filtrar por día" }) {
            val today=LocalDate.now()
            android.app.DatePickerDialog(c,{_,y,m,d-> date=LocalDate.of(y,m+1,d).toString()},today.year,today.monthValue-1,today.dayOfMonth).show()
        }
        if(date.isNotEmpty()) TextButton({date=""}) {Text("Todos los días")}
        val records=s.library.history.filter { e-> date.isEmpty() || rows.any { it.str("day")==date && it.str("key")==e.key } ||
            Instant.ofEpochMilli(e.updated).atZone(ZoneId.systemDefault()).toLocalDate().toString()==date }
        if(records.isEmpty()) Caption("Sin escuchas en este periodo.")
        records.forEach { e ->
            Option(e.title+" · "+if(e.complete)"Escuchado" else clock(e.position.toInt())) {u.detail(e)}
        }
    }
}
