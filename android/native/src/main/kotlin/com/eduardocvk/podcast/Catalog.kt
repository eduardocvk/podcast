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

@Composable internal fun LibraryScreen() {
    val u=ui
    val s=u.s
    val show=s.library.shows.find { it.feed==u.feed } ?: u.preview
    if(show!=null) { ShowScreen(show);return }
    var alpha by remember { mutableStateOf(s.prefs.getBoolean("alpha",false)) }
    val local=remember(s.library.shows,u.query,u.searching,alpha) {
        val all=s.library.shows.filter { !u.searching || it.title.contains(u.query,true) }
        if(alpha) all.sortedBy { it.title.lowercase() } else all.sortedByDescending { it.episodes.maxOfOrNull { ep->ep.date } }
    }
    fun find() {
        val input=u.query.trim()
        if(input.length<2) return
        u.loading=true
        s.task {
            try {
                val hits=withContext(Dispatchers.IO) { search(input) }
                if(u.query.trim()==input) u.results=hits
                if(hits.isEmpty()) s.message="Sin resultados. Puedes añadir el RSS."
            } finally { u.loading=false }
        }
    }
    fun preview(source:Show) {
        u.preview=source;u.feed=source.feed;u.loading=true
        s.task {
            try {
                val details=s.load(source)
                if(u.feed==source.feed) u.preview=details
            } finally { u.loading=false }
        }
    }
    Column(Modifier.fillMaxSize()) {
        Header("Biblioteca") {
            if(s.library.shows.isNotEmpty()) Text(if(alpha)"↕ A–Z" else "↕ Recientes",
                Modifier.clip(CircleShape).background(soft).clickable {alpha=!alpha;s.prefs.edit().putBoolean("alpha",alpha).apply()}.padding(10.dp),fontSize=12.sp)
            Tool(if(u.searching)Icons.Rounded.Close else Icons.Rounded.Search,"Buscar podcasts") {
                u.searching=!u.searching;u.query="";u.results=emptyList()
            }
        }
        if(u.searching) Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(6.dp),verticalAlignment=Alignment.CenterVertically) {
            OutlinedTextField(u.query,{u.query=it;u.results=emptyList()},singleLine=true,modifier=Modifier.weight(1f),placeholder={Text("Buscar")},
                keyboardOptions=androidx.compose.foundation.text.KeyboardOptions(imeAction=androidx.compose.ui.text.input.ImeAction.Search),
                keyboardActions=androidx.compose.foundation.text.KeyboardActions(onSearch={find()}),
                trailingIcon={ Tool(Icons.Rounded.Search,"Buscar",enabled=!u.loading) { find() } })
            Tool(Icons.Rounded.RssFeed,"Añadir RSS") {
                u.prompt("Añadir RSS",label="URL del RSS") { url ->
                    if(http(url)) preview(Show(url,url)) else s.message="Introduce una dirección RSS válida."
                }
            }
        }
        if(u.loading || s.refreshing) LinearProgressIndicator(Modifier.fillMaxWidth())
        if(s.library.shows.isEmpty() && !u.searching) {
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(20.dp),horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(16.dp)) {
                Icon(Icons.Rounded.GraphicEq,null,Modifier.size(78.dp),tint=mint)
                Text("Total Podcast Native",fontWeight=FontWeight.Bold,fontSize=21.sp)
                Text("Empieza con una copia de tu biblioteca o busca un podcast. Tus datos de la app habitual se mantienen separados.",color=dim)
                Button({ u.pickFile("json") },Modifier.fillMaxWidth()) { Text("Importar biblioteca JSON") }
                OutlinedButton({ u.searching=true },Modifier.fillMaxWidth()) { Text("Buscar podcasts") }
                TextButton({u.go(Page.Settings)}) { Text("Configuración y sincronización") }
            }
        }
        LazyVerticalGrid(GridCells.Adaptive(97.dp),horizontalArrangement=Arrangement.spacedBy(11.dp),verticalArrangement=Arrangement.spacedBy(14.dp)) {
            if(u.results.isNotEmpty()) {
                item(span={ GridItemSpan(maxLineSpan) }) { Section("Resultados") }
                items(u.results) { hit ->
                    Tile(hit,null) { if(s.library.shows.any { it.feed==hit.feed })u.feed=hit.feed else preview(hit) }
                }
            }
            if(local.isNotEmpty()) {
                item(span={ GridItemSpan(maxLineSpan) }) {
                    val count=local.sumOf { it.episodes.count { e -> s.library.progress[e.key]?.complete!=true } }
                    Section("Mis podcasts",local.size.toString()+" · $count pendientes")
                }
                items(local,key={it.feed}) { p ->
                    Tile(p,p.episodes.count { s.library.progress[it.key]?.complete!=true }) { u.feed=p.feed }
                }
            }
        }
    }
}

@Composable internal fun Section(name:String,extra:String="") {
    Row(Modifier.fillMaxWidth().padding(start=4.dp,end=4.dp,top=10.dp,bottom=3.dp),verticalAlignment=Alignment.CenterVertically) {
        Text(name,Modifier.weight(1f),fontSize=15.sp,fontWeight=FontWeight.Bold)
        if(extra.isNotEmpty()) Caption(extra)
    }
}
@Composable private fun Tile(p:Show,count:Int?,action:()->Unit) {
    Column(Modifier.clip(RoundedCornerShape(15.dp)).clickable(onClick=action)) {
        Art(p.art,Modifier.fillMaxWidth().aspectRatio(1f))
        Text(p.title,Modifier.padding(top=6.dp).heightIn(min=34.dp),fontWeight=FontWeight.Bold,fontSize=13.sp,lineHeight=16.sp,maxLines=2,overflow=TextOverflow.Ellipsis)
        if(count!=null) Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween,verticalAlignment=Alignment.CenterVertically) {
            Text(p.episodes.firstOrNull()?.let { stamp(it).substringBeforeLast(" 20") }.orEmpty(),fontSize=11.sp,color=dim)
            if(count>0) Text(count.toString(),Modifier.background(live,CircleShape).padding(horizontal=6.dp,vertical=2.dp),fontSize=11.sp,color=mint)
        }
    }
}

@Composable private fun ShowScreen(show:Show) {
    val u=ui
    val s=u.s
    val following=s.library.shows.any { it.feed==show.feed }
    var filter by remember(show.feed) { mutableIntStateOf(0) }
    val choices=listOf("Todos","Pendientes","En curso","Escuchados","Descargados")
    val rows=show.episodes.filter { ep ->
        val h=s.library.progress[ep.key]
        when(filter) {
            1 -> h?.complete!=true
            2 -> h!=null && !h.complete && h.position>0
            3 -> h?.complete==true
            4 -> s.files.any { it.ready && it.episode.key==ep.key }
            else -> true
        }
    }
    LaunchedEffect(show.feed) { if(following && show.episodes.isEmpty() && !s.refreshing) s.task { s.refresh(show.feed) } }
    Column(Modifier.fillMaxSize()) {
        Header(show.title,{u.feed=null;u.preview=null}) { Art(show.art,Modifier.size(54.dp)) }
        Row(Modifier.fillMaxWidth().padding(bottom=8.dp),horizontalArrangement=Arrangement.spacedBy(6.dp),verticalAlignment=Alignment.CenterVertically) {
            Text("Mostrar · "+choices[filter],Modifier.weight(1f).clip(CircleShape).background(soft).clickable {
                u.choose("Mostrar",choices) { filter=it }
            }.padding(10.dp),fontSize=13.sp,maxLines=1,overflow=TextOverflow.Ellipsis)
            if(following) {
                Text("Auto",Modifier.clip(CircleShape).background(soft).clickable {u.show("Ajustes del podcast") { AutoSettings(show) }}.padding(9.dp),fontSize=13.sp)
                Tool(Icons.Rounded.Refresh,"Actualizar",enabled=!s.refreshing) { s.task { s.refresh(show.feed) } }
                Tool(Icons.Rounded.NotificationsActive,"Dejar de seguir",true) {
                    u.confirm("Dejar de seguir","¿Quitar este podcast? Se conservan tus playlists.") {
                        s.change(s.library.copy(shows=s.library.shows.filterNot { it.feed==show.feed }))
                        s.prefs.edit().remove("auto:"+show.feed).apply()
                        u.go(Page.Library)
                    }
                }
            } else Button({ s.task {s.subscribe(show);u.preview=null} },enabled=!u.loading) {Text("Suscribirme")}
        }
        if(s.refreshing || u.loading) LinearProgressIndicator(Modifier.fillMaxWidth())
        else if(rows.isEmpty()) Caption("Sin episodios con este filtro.")
        LazyColumn(verticalArrangement=Arrangement.spacedBy(7.dp)) {
            items(rows,key={it.key}) { Story(it,rows) }
        }
    }
}

@Composable internal fun News() {
    val u=ui
    val s=u.s
    var filter by remember { mutableIntStateOf(0) }
    val recent=remember(s.library) { s.library.shows.flatMap { it.episodes }
        .filter { it.date.isNotBlank() && s.library.progress[it.key]?.complete!=true }.sortedByDescending { it.date }.take(50) }
    val groups=recent.filter { ep ->
        when(filter) { 1 -> ep.key in s.newKeys; 2 -> s.files.any { it.ready && it.episode.key==ep.key }; else -> true }
    }.groupBy { stamp(it) }
    LaunchedEffect(Unit) {
        if(!s.refreshing && System.currentTimeMillis()-s.prefs.getLong("last",0)>3600000L && s.library.shows.isNotEmpty()) s.task { s.refresh() }
    }
    Column {
        Header("Novedades") {
            val rotation=if(s.refreshing) rememberInfiniteTransition(label="actualizar").animateFloat(0f,360f,
                infiniteRepeatable(tween(950,easing=LinearEasing)),label="giro").value else 0f
            Box(Modifier.rotate(rotation)) {
                Tool(Icons.Rounded.Refresh,"Actualizar",true,!s.refreshing) { s.task { s.refresh() } }
            }
        }
        Chips(listOf("Todas","Nuevas · "+recent.count { it.key in s.newKeys },"Descargadas"),filter) { filter=it }
        if(groups.isEmpty()) Caption("No hay episodios pendientes con este filtro.")
        val state=rememberLazyListState()
        var drag by remember { mutableFloatStateOf(0f) }
        LazyColumn(Modifier.fillMaxSize().pointerInput(state) {
            awaitEachGesture {
                val start=awaitFirstDown(false)
                if(!state.canScrollBackward) {
                    do {
                        val change=awaitPointerEvent().changes.first()
                        drag=(change.position.y-start.position.y).coerceAtLeast(0f)
                    } while(change.pressed)
                    if(drag>84.dp.toPx() && !s.refreshing) s.task { s.refresh() }
                    drag=0f
                }
            }
        },state=state,verticalArrangement=Arrangement.spacedBy(7.dp)) {
            groups.forEach { (d,eps) ->
                item { Section(d,eps.size.toString()) }
                items(eps,key={it.key}) { Story(it,listOf(it)) }
            }
        }
    }
}

@Composable private fun Story(e:Ep,queue:List<Ep>) {
    val u=ui
    val s=u.s
    val fresh=e.key in s.newKeys
    val h=s.library.progress[e.key]
    Row(Modifier.fillMaxWidth().clip(round).background(if(fresh)live else soft).clickable { u.detail(e,queue) }.padding(start=10.dp,end=2.dp),
        horizontalArrangement=Arrangement.spacedBy(7.dp),verticalAlignment=Alignment.CenterVertically) {
        Art(e.art,Modifier.padding(vertical=10.dp).size(58.dp))
        Column(Modifier.weight(1f).padding(vertical=10.dp)) {
            Caption(e.podcast,true)
            Text(e.title,fontWeight=FontWeight.Bold,fontSize=15.sp,maxLines=3,lineHeight=18.sp,overflow=TextOverflow.Ellipsis)
            Caption(meta(e)+when { h?.complete==true -> " · ✓ Escuchado";fresh -> " · Nuevo";(h?.position ?: 0.0)>0 -> " · En curso";else -> "" })
        }
        Column { EpisodeActions(e) }
    }
}
// Keep the status disc inside the touch target so adjacent actions never merge.
@Composable private fun EpisodeButton(icon:ImageVector,label:String,active:Boolean,action:()->Unit) {
    IconButton(onClick=action,modifier=Modifier.size(48.dp)) {
        Box(Modifier.size(30.dp).background(if(active) mint else Color.Transparent,CircleShape),
            contentAlignment=Alignment.Center) {
            Icon(icon,label,Modifier.size(19.dp),tint=if(active) MaterialTheme.colorScheme.background else LocalContentColor.current)
        }
    }
}

@Composable internal fun EpisodeActions(e:Ep) {
    val u=ui
    val s=u.s
    val added=s.library.lists.any { l->l.entries.any { it.key==e.key || it.audio==e.audio } }
    EpisodeButton(if(added) Icons.Rounded.Check else Icons.Rounded.Add,if(added)"Añadido" else "Añadir",added) { u.add(e) }
    val file=s.files.find { it.episode.key==e.key }
    if(!e.local) EpisodeButton(when(file?.state) {
        "ready" -> Icons.Rounded.DownloadDone
        "error" -> Icons.Rounded.Refresh
        null -> Icons.Rounded.Download
        else -> Icons.Rounded.HourglassTop
    },when(file?.state) { null -> "Descargar"; "ready" -> "Descargado"; "error" -> "Reintentar descarga"; else -> "Descarga en curso" },file?.ready==true) {
        if(file==null || file.state=="error") {u.modal=null;s.task { s.download(e) }}
        else if(file.shared) u.keepFiles(listOf(file))
        else if(file.ready) u.removeFiles(listOf(file)) else u.go(Page.Downloads)
    }
}
