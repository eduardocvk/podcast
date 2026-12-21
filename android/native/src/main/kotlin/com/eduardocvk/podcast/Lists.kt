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
import androidx.compose.ui.input.pointer.PointerEventPass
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

internal data class ListDrag(val key:String,val from:Int,val to:Int,val height:Int,val grab:Float,val finger:Float) {
    fun top(viewport:Int)=(finger-grab).coerceIn(0f,(viewport-height).coerceAtLeast(0).toFloat())
}

// Speed in dp per second. A stationary finger keeps scrolling near the edge.
internal fun dragSpeed(y:Float,viewport:Float):Float {
    val edge=min(76f,viewport/4f)
    if(edge<=0f) return 0f
    val depth=(1f-min(y,viewport-y)/edge).coerceIn(0f,1f)
    return (if(y<viewport/2f) -1 else 1)*180f*depth
}

internal fun <T> List<T>.reordered(from:Int,to:Int):List<T> {
    if(from==to || from !in indices || to !in indices) return this
    return toMutableList().apply { add(to,removeAt(from)) }
}

@Composable internal fun Lists() {
    val u=ui
    val s=u.s
    val lists=s.library.lists
    val list=lists.find { it.id==u.listId } ?: lists.first { it.global }
    var offline by remember(list.id) { mutableStateOf(false) }
    val ready=s.files.filter { it.ready }.map { it.episode.key }.toSet()
    val visible=list.entries.filter { !offline || it.key in ready || it.local }
    val state=rememberLazyListState()
    LaunchedEffect(list.id,offline) { u.listId=list.id;state.scrollToItem(0);u.chosen=emptySet() }
    var drag by remember(list.id,offline) { mutableStateOf<ListDrag?>(null) }
    val keys=remember(visible) { visible.map { it.key } }
    LaunchedEffect(keys) { drag=null }
    val total=visible.sumOf { it.duration }
    fun manage()=u.show(list.name) {
        Option("Nueva playlist",Icons.Rounded.Add) {
            u.prompt("Nueva playlist",label="Nombre") { name -> s.task {
                val created=Playlist(name);s.updateList(created);u.listId=created.id
            } }
        }
        Option("Añadir audio local",Icons.Rounded.AudioFile) {u.modal=null;u.pickFile("audio")}
        Option("Añadir carpeta",Icons.Rounded.FolderOpen) {u.modal=null;u.pickFile("folder")}
        if(list.global) Option("Consultar duraciones") { u.modal=null;s.task { s.durations(list.id) } }
        if(!list.global && !list.running) {
            Option("Renombrar") {u.prompt("Renombrar",list.name) { s.task { s.updateList(list.copy(name=it)) } }}
            Option("Eliminar playlist") {u.confirm("Eliminar playlist","¿Eliminar «"+list.name+"» y sus entradas?") {
                s.change(s.library.copy(lists=s.library.lists.filterNot { it.id==list.id }))
            }}
        }
    }
    fun sort()=u.choose("Ordenar episodios",listOf("Título (A–Z)","Más recientes","Más antiguos","Programa","Estado de escucha","Invertir orden")) { choice ->
        val items=when(choice) {
            0 -> list.entries.sortedBy { it.title.lowercase() }
            1 -> list.entries.sortedByDescending { it.date }
            2 -> list.entries.sortedBy { it.date.ifBlank { "z" } }
            3 -> list.entries.sortedBy { it.podcast.lowercase() }
            4 -> list.entries.sortedBy { val h=s.library.progress[it.key]; if(h?.complete==true)2 else if(h!=null)1 else 0 }
            else -> list.entries.reversed()
        }
        s.task { s.updateList(list.copy(entries=items)) }
    }
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(vertical=6.dp).clip(CircleShape).background(soft).padding(4.dp),
            horizontalArrangement=Arrangement.spacedBy(3.dp)) {
            if(lists.size<=3) {
                lists.forEach { option ->
                    val active=option.id==list.id
                    Box(Modifier.weight(1f).clip(CircleShape).background(if(active)mint else Color.Transparent)
                        .clickable {u.listId=option.id;u.expanded=""}.padding(horizontal=5.dp,vertical=9.dp),contentAlignment=Alignment.Center) {
                        Text(option.name,Modifier.basicMarquee(),fontWeight=FontWeight.Bold,maxLines=1,fontSize=14.sp,
                            color=if(active)MaterialTheme.colorScheme.background else LocalContentColor.current)
                    }
                }
            } else Chips(lists.map { it.name },lists.indexOf(list)) {u.listId=lists[it].id;u.expanded=""}
        }
        Row(Modifier.fillMaxWidth().padding(vertical=6.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(6.dp)) {
            if(u.chosen.isNotEmpty()) {
                Text(u.chosen.size.toString()+" elegidos",Modifier.weight(1f),fontSize=13.sp)
                TextButton({u.transfer(list,u.chosen)}) {Text("Mover")}
                TextButton({u.confirm("Quitar","¿Quitar la selección de esta lista?") { u.remove(list,u.chosen) }}) {Text("Quitar")}
                Tool(Icons.Rounded.Close,"Cancelar") {u.chosen=emptySet()}
            } else {
                Column(Modifier.weight(1f)) {
                    if(drag!=null) Caption("Posición "+(drag!!.to+1)+" de "+visible.size,true)
                    else Caption(visible.size.toString()+" episodios · "+clock(total)+if(visible.any { it.duration<=0 })" +" else "")
                }
                Tool(Icons.Rounded.Add,"Gestionar playlist") { manage() }
                Tool(Icons.Rounded.SwapVert,"Ordenar episodios",enabled=list.entries.size>1) { sort() }
                Tool(Icons.Rounded.DownloadForOffline,"Solo descargados",offline) {offline=!offline}
            }
        }
        if(list.running && u.chosen.isEmpty()) Button({
            u.confirm("Sincronizar con Garmin","Se sustituirá la selección del reloj por Correr. ¿Continuar?") {
                s.task {
                    if(s.linked.isNotEmpty()) s.synchronize()
                    val current=s.library.lists.firstOrNull { it.id==list.id } ?: error("No se encontró la playlist.")
                    require(current.entries.isNotEmpty()) { "Añade episodios a Correr." }
                    s.watch("PUT",watchPayload(listOf(current)))
                }
            }
        },Modifier.fillMaxWidth(),enabled=list.entries.isNotEmpty()) {
            Icon(Icons.Rounded.Watch,null);Text("  Sincronizar con el reloj")
        }
        if(visible.isEmpty()) Caption(if(offline)"No hay episodios descargados." else "Añade episodios desde Biblioteca o Novedades.")
        @Composable fun Card(e:Ep,moving:Boolean) {
            val selected=e.key in u.chosen
            val active=s.now.episode?.key==e.key
            val record=s.library.progress[e.key]
            var x by remember { mutableFloatStateOf(0f) }
            val currentList by rememberUpdatedState(list)
            fun select() {u.chosen=if(selected)u.chosen-e.key else u.chosen+e.key}
            Box(Modifier.fillMaxWidth().zIndex(if(moving)2f else 0f)) {
                if(x!=0f) Box(Modifier.matchParentSize().background(if(x<0) Color(0xFFB03843) else live,round).padding(14.dp),
                    contentAlignment=if(x<0)Alignment.CenterEnd else Alignment.CenterStart) {
                    Text(if(x<0)"Quitar de Global" else "A Correr →",color=if(x<0)Color.White else mint,fontWeight=FontWeight.Bold)
                }
                Column(Modifier.fillMaxWidth().offset { IntOffset(x.roundToInt(),0) }
                    .then(if(moving) Modifier.shadow(8.dp,round).border(2.dp,mint,round) else Modifier)
                    .clip(round).background(if(active || selected || moving) live else soft)
                    .pointerInput(e.key,list.global,u.chosen.isEmpty()) {
                        if(!list.global || u.chosen.isNotEmpty()) return@pointerInput
                        detectHorizontalDragGestures(onDragCancel={x=0f},onDragEnd={
                            if(abs(x)>=size.width*.72f) {
                                val right=x>0
                                s.task {
                                    if(right && s.library.lists.none { it.running })s.updateList(Playlist("Correr"))
                                    val to=if(right) s.library.lists.first { it.running }.id else null
                                    s.change(s.library.transfer(setOf(e.key),currentList.id,to,true))
                                    s.message=if(right)"Movido a Correr" else "Quitado de Global"
                                }
                            }
                            x=0f
                        }) {change,delta-> change.consume();x=(x+delta).coerceIn(-size.width.toFloat(),size.width.toFloat())}
                    }.combinedClickable(onLongClick={select()},onClick={
                        if(u.chosen.isNotEmpty())select() else u.expanded=if(u.expanded==e.key)"" else e.key
                    }).padding(horizontal=5.dp,vertical=if(active)13.dp else 10.dp)) {
                    Row(horizontalArrangement=Arrangement.spacedBy(6.dp),verticalAlignment=Alignment.CenterVertically) {
                        if(selected) Icon(Icons.Rounded.Check,"Seleccionado",Modifier.size(20.dp),tint=mint)
                        else Icon(Icons.Rounded.DragIndicator,"Reordenar",Modifier.width(20.dp).height(48.dp),tint=if(moving)mint else dim)
                        Art(e.art,Modifier.size(if(active)59.dp else 52.dp))
                        Column(Modifier.weight(1f)) {
                            if(active) Caption(if(s.now.playing)"▥  En reproducción" else "En pausa",true)
                            Text(e.title,fontWeight=FontWeight.Bold,fontSize=15.sp,lineHeight=18.sp,maxLines=2,overflow=TextOverflow.Ellipsis)
                            Row(verticalAlignment=Alignment.CenterVertically) {
                                Text(e.podcast,Modifier.weight(1f).basicMarquee(iterations=Int.MAX_VALUE,velocity=24.dp),maxLines=1,fontSize=12.sp,color=dim)
                                if(e.key in ready || e.local)Icon(Icons.Rounded.DownloadDone,"Descargado",Modifier.size(15.dp),tint=mint)
                            }
                            if(active && s.now.length>0) Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                                LinearProgressIndicator(progress={ (s.now.position/s.now.length).toFloat().coerceIn(0f,1f) },modifier=Modifier.weight(1f))
                                Caption("−"+clock((s.now.length-s.now.position).toInt()))
                            } else Caption((if(e.duration>0)clock(e.duration) else "Duración desconocida")+
                                when {record?.complete==true -> " · ✓ Escuchado";(record?.position ?: 0.0)>0 -> " · "+clock(record!!.position.toInt());else->""})
                        }
                        if(u.chosen.isEmpty()) {
                            Play(e,visible,list.id,if(active)42 else 36,offline)
                            Icon(Icons.Rounded.MoreVert,"Opciones de "+e.title,Modifier.width(23.dp).height(42.dp).clickable {u.options(e,list)})
                        }
                    }
                    if(u.expanded==e.key) Column(Modifier.padding(10.dp)) {Description(e)}
                }
            }
        }
        val fresh by rememberUpdatedState(list)
        val density=androidx.compose.ui.platform.LocalDensity.current.density
        fun move(d:ListDrag) {
            val layout=state.layoutInfo
            val center=d.top(layout.viewportSize.height)+d.height/2f
            val target=layout.visibleItemsInfo.minByOrNull { abs(it.offset+it.size/2f-center) }
            if(target!=null && target.index!=d.to) {
                // Keep the viewport fixed when the first visible key changes place.
                val first=state.firstVisibleItemIndex
                if(first in min(d.to,target.index)..max(d.to,target.index))
                    state.requestScrollToItem(first,state.firstVisibleItemScrollOffset)
                drag=d.copy(to=target.index)
            } else drag=d
        }
        LaunchedEffect(drag?.key,state,density) {
            if(drag==null) return@LaunchedEffect
            withContext(Dispatchers.Main.immediate) {
                var previous=android.os.SystemClock.uptimeMillis()
                while(isActive) {
                    delay(16)
                    val time=android.os.SystemClock.uptimeMillis()
                    val d=drag ?: break
                    val dt=((time-previous)/1000f).coerceIn(0f,.05f)
                    previous=time
                    val speed=dragSpeed(d.finger/density,state.layoutInfo.viewportSize.height/density)
                    if(speed!=0f && state.scrollBy(speed*density*dt)!=0f) drag?.let { move(it) }
                }
            }
        }
        // The list owns the gesture because LazyColumn recycles off-screen rows.
        Box(Modifier.weight(1f).fillMaxWidth().clipToBounds().pointerInput(keys,list.id,offline,u.chosen.isEmpty()) {
            if(u.chosen.isNotEmpty()) return@pointerInput
            awaitEachGesture {
                val down=awaitFirstDown(requireUnconsumed=false,pass=PointerEventPass.Initial)
                if(down.position.x>32.dp.toPx()) return@awaitEachGesture
                val row=state.layoutInfo.visibleItemsInfo.find { down.position.y>=it.offset && down.position.y<it.offset+it.size }
                    ?: return@awaitEachGesture
                val grab=down.position.y-row.offset
                val key=keys.getOrNull(row.index) ?: return@awaitEachGesture
                try {
                    while(true) {
                        val event=awaitPointerEvent(PointerEventPass.Initial)
                        val point=event.changes.singleOrNull { it.id==down.id } ?: break
                        if(point.isConsumed || event.changes.size>1) break
                        if(!point.pressed) {
                            val d=drag ?: break
                            point.consume()
                            val current=fresh
                            val from=current.entries.indexOfFirst { it.key==key }
                            val to=current.entries.indexOfFirst { it.key==keys.getOrNull(d.to) }
                            if(from>=0 && to>=0 && from!=to) {
                                s.task { s.updateList(current.copy(entries=current.entries.reordered(from,to))) }
                            }
                            break
                        }
                        if(drag==null) {
                            val delta=point.position-down.position
                            if(abs(delta.x)>viewConfiguration.touchSlop && abs(delta.x)>abs(delta.y)) break
                            if(abs(delta.y)<=viewConfiguration.touchSlop) continue
                        }
                        point.consume()
                        val d=drag ?: ListDrag(key,row.index,row.index,row.size,grab,down.position.y)
                        move(d.copy(finger=point.position.y))
                    }
                } finally { drag=null }
            }
        }) {
            val d=drag
            val ordered=remember(visible,d?.from,d?.to) { if(d==null) visible else visible.reordered(d.from,d.to) }
            LazyColumn(Modifier.fillMaxSize(),state=state,verticalArrangement=Arrangement.spacedBy(7.dp)) {
                items(ordered,key={it.key}) { e ->
                    if(d!=null && e.key==d.key) Spacer(Modifier.height(with(androidx.compose.ui.platform.LocalDensity.current) { d.height.toDp() }))
                    else Box(Modifier.animateItem(fadeInSpec=null,placementSpec=tween(145),fadeOutSpec=null)) { Card(e,false) }
                }
            }
            if(d!=null) visible.getOrNull(d.from)?.takeIf { it.key==d.key }?.let { episode ->
                Box(Modifier.offset { IntOffset(0,d.top(state.layoutInfo.viewportSize.height).roundToInt()) }) { Card(episode,true) }
            }
        }
    }
}

private fun mb(n:Long)="%.1f MB".format(java.util.Locale("es"),n/1048576.0)
@Composable internal fun Downloads() {
    val u=ui
    val s=u.s
    val files=s.files
    val ready=files.filter { it.ready && !it.shared }
    val shared=files.filter { it.shared }
    var filter by remember { mutableIntStateOf(0) }
    var sort by remember { mutableIntStateOf(0) }
    val orders=listOf("Recientes","Mayor tamaño","Por podcast")
    val rows=files.filter { filter==0 || if(filter==1) !it.ready && it.state!="error" else it.ready }
        .sortedWith(compareBy<FileItem> { it.ready }.thenComparator { a,b -> when(sort) {
            1 -> b.bytes.compareTo(a.bytes)
            2 -> a.episode.podcast.compareTo(b.episode.podcast,true)
            else -> 0
        } })
    Column(verticalArrangement=Arrangement.spacedBy(7.dp)) {
        Header("Descargas") {
            Text("↕ "+orders[sort],Modifier.clip(CircleShape).background(soft).clickable {
                u.choose("Ordenar descargas",orders) {sort=it}
            }.padding(10.dp),fontSize=12.sp)
        }
        Chips(listOf("Todas","En curso","Descargadas"),filter) {filter=it}
        Row(Modifier.fillMaxWidth().background(live,round).padding(12.dp),horizontalArrangement=Arrangement.spacedBy(9.dp),verticalAlignment=Alignment.CenterVertically) {
            Icon(Icons.Rounded.FolderOpen,null,tint=mint)
            Column(Modifier.weight(1f)) {
                Text(mb(ready.sumOf { it.bytes })+" ocupados",fontSize=14.sp,fontWeight=FontWeight.Bold)
                Caption(ready.size.toString()+" episodios"+if(ready.isNotEmpty() && ready.all { it.episode.duration>0 }) " · "+clock(ready.sumOf { it.episode.duration }) else "")
            }
            if(ready.isNotEmpty()) Text("Liberar espacio",Modifier.clip(CircleShape).background(soft).clickable {
                val unlisted=s.library.unlistedDownloads(ready)
                val ordered=ready.sortedBy { it.id !in unlisted }
                u.show("Liberar espacio") {
                    var selected by remember { mutableStateOf(unlisted) }
                    Caption(if(unlisted.isEmpty()) "Todas las descargas están en alguna playlist."
                        else "Se han marcado los episodios que no están en ninguna playlist.")
                    val items=ready.filter { it.id in selected }
                    Button({ u.removeFiles(items) },enabled=items.isNotEmpty()) {Text("Eliminar · "+mb(items.sumOf {it.bytes}))}
                    ordered.forEach { f ->
                        Row(Modifier.fillMaxWidth().clickable { selected=if(f.id in selected)selected-f.id else selected+f.id },
                            verticalAlignment=Alignment.CenterVertically) {
                            Checkbox(f.id in selected,null)
                            Text(f.episode.title,Modifier.weight(1f).padding(6.dp),maxLines=2,overflow=TextOverflow.Ellipsis)
                            Caption(mb(f.bytes))
                        }
                    }
                }
            }.padding(9.dp),fontSize=12.sp,color=mint)
        }
        if(s.copying.isNotEmpty()) Caption(s.copying,true)
        else if(shared.isNotEmpty() && filter!=1) Text("Copiar a Native · "+shared.size+" compartidos · "+mb(shared.sumOf { it.bytes }),
            Modifier.fillMaxWidth().clip(round).background(soft).clickable { u.keepFiles(shared) }.padding(12.dp),fontSize=14.sp,color=mint)
        if(rows.isEmpty()) Caption("No hay descargas en esta sección.")
        LazyColumn(verticalArrangement=Arrangement.spacedBy(7.dp)) {
            items(rows,key={it.id}) { f ->
                val e=f.episode
                val current=s.now.episode?.key==e.key
                Row(Modifier.fillMaxWidth().clip(round).background(if(current)live else soft).clickable { u.detail(e) }.padding(10.dp),
                    horizontalArrangement=Arrangement.spacedBy(8.dp),verticalAlignment=Alignment.CenterVertically) {
                    Art(e.art,Modifier.size(53.dp))
                    Column(Modifier.weight(1f)) {
                        if(current)Caption(if(s.now.playing)"En reproducción" else "En pausa",true)
                        Text(e.title,fontSize=15.sp,fontWeight=FontWeight.Bold,lineHeight=18.sp,maxLines=2,overflow=TextOverflow.Ellipsis)
                        Caption(e.podcast)
                        when(f.state) {
                            "ready" -> Caption(mb(f.bytes)+if(f.shared)" · Compartido" else "")
                            "error" -> Caption(f.error.ifBlank { "Reintentar descarga" })
                            "paused" -> Caption("En pausa",true)
                            "waiting" -> Caption("En espera",true)
                            else -> if(f.total>0) {
                                Caption("Descargando · "+100*f.bytes/f.total+" %",true)
                                LinearProgressIndicator(progress={ f.bytes.toFloat()/f.total },modifier=Modifier.fillMaxWidth())
                            } else LinearProgressIndicator(Modifier.fillMaxWidth())
                        }
                    }
                    when(f.state) {
                        "ready" -> Play(e,rows.filter { it.ready }.map { it.episode },null,36,true)
                        "error" -> Tool(Icons.Rounded.Refresh,"Reintentar") {s.task {s.download(e)}}
                        "paused" -> Tool(Icons.Rounded.PlayArrow,"Reanudar") {s.task {s.pause(f)}}
                        else -> Tool(Icons.Rounded.Pause,"Pausar") {
                            u.confirm("Pausar descarga","Al reanudar, Android volverá a empezar desde cero.") {s.task {s.pause(f)}}
                        }
                    }
                    Icon(Icons.Rounded.MoreVert,"Opciones",Modifier.width(22.dp).height(42.dp).clickable {u.options(e)})
                }
            }
        }
    }
}
