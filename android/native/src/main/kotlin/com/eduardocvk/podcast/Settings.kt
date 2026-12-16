@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class, androidx.compose.material3.ExperimentalMaterial3Api::class)
package com.eduardocvk.podcast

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
    var minutes by remember { mutableIntStateOf(daily.getInt("minutes",480)) }
    var enabled by remember { mutableStateOf(daily.getBoolean("enabled",false)) }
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
                Box(Modifier.width(157.dp)) { Chips(listOf("Claro","Oscuro"),if(s.dark)1 else 0) {
                    s.dark=it==1;s.prefs.edit().putBoolean("dark",s.dark).apply();s.widgets.setTheme(if(s.dark)"dark" else "light") }
                }
            }
            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                Box(Modifier.weight(1f)) { Option("Historial",Icons.Rounded.History) {u.show("Historial") { History(false) }} }
                Box(Modifier.weight(1f)) { Option("Estadísticas",Icons.Rounded.BarChart) {u.show("Estadísticas") { History(true) }} }
            }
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
            Caption("Total Podcast Native · 0.1.0 · Media3")
            Spacer(Modifier.height(6.dp))
        }
    }
}

@Composable private fun WatchSettings() {
    val u=ui
    val s=u.s
    Caption(s.watchInfo.ifBlank { "Para compartir la asociación con tu otra app, vincula primero la misma biblioteca. Envía los episodios desde Correr." })
    Option("Actualizar estado") {u.modal=null;s.task { s.watch("GET") }}
    Option("Introducir código del reloj") {
        u.prompt("Vincular Garmin",label="Código del reloj") { raw ->s.task { s.watch("POST",JSONObject().put("code",code(raw))) } }
    }
    Option("Desvincular Garmin") {
        u.confirm("Desvincular Garmin","Se desvinculará el reloj de todos los dispositivos que usen esta biblioteca.") {s.task { s.watch("DELETE") }}
    }
}

@Composable private fun LibrarySettings() {
    val u=ui
    val s=u.s
    if(s.syncing) {LinearProgressIndicator(Modifier.fillMaxWidth());return}
    if(s.linked.isEmpty()) {
        Caption("Para probar Native sin modificar la biblioteca compartida, importa tu copia JSON y deja la sincronización desactivada.")
        Option("Vincular biblioteca existente") {
            u.prompt("Código privado de la biblioteca",label="Código de 26 caracteres") { input ->
                u.confirm("Vincular biblioteca","Se combinarán las listas, suscripciones e historial y se enviarán los cambios a los dispositivos vinculados.") {
                    s.task { s.synchronize(code(input));s.message="Biblioteca vinculada" }
                }
            }
        }
        Option("Crear una biblioteca en la nube") {
            u.confirm("Crear biblioteca","Se enviarán tus listas, suscripciones e historial a la nube.") {
                s.task {s.synchronize(newCode(),true);s.message="Biblioteca creada. Consulta el código en Sincronización."}
            }
        }
    } else {
        Option("Sincronizar ahora") {u.modal=null;s.task {s.synchronize();s.message="Biblioteca sincronizada"}}
        Option("Mostrar código privado") {u.show("Código privado") {
            androidx.compose.foundation.text.selection.SelectionContainer {Text(s.linked.chunked(5).joinToString(" "))}
            Caption("Quien tenga este código puede consultar y modificar tu biblioteca.")
        }}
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
