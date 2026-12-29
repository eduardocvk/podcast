@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class, androidx.compose.material3.ExperimentalMaterial3Api::class)
package com.eduardocvk.podcast

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.fragment.app.FragmentActivity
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

// Collection widgets share a single pending-intent template. Keep the play
// button independent from navigation without opening a second player window.
class WidgetRowActivity: android.app.Activity() {
    override fun onCreate(savedInstanceState:Bundle?) {
        super.onCreate(savedInstanceState)
        try {
            if(intent.getBooleanExtra("play_only",false)) {
                WidgetActions().onReceive(this,intent)
            } else {
                val list=intent.getStringExtra("playlist_id") ?: return
                val key=intent.getStringExtra("episode_key") ?: return
                startActivity(Intent(this,MainActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                    .putExtra("widget_playlist",list).putExtra("widget_episode",key))
            }
        } finally { finish() }
    }
}

class MainActivity: FragmentActivity() {
    private val store by lazy { Store.get(this) }
    private var target by mutableStateOf<Intent?>(null)
    private var foreground by mutableStateOf(false)
    override fun onCreate(savedInstanceState:Bundle?) {
        super.onCreate(savedInstanceState)
        Speakers.initialize(applicationContext)
        target=intent
        setContent { App(store,foreground,target) { target=null } }
    }
    override fun onNewIntent(intent:Intent) { super.onNewIntent(intent); setIntent(intent); target=intent }
    override fun onStart() { super.onStart(); foreground=true }
    override fun onStop() {
        foreground=false
        if(store.ready) store.task { store.journal() }
        super.onStop()
    }
}

internal enum class Page(val label:String,val icon:ImageVector) {
    Library("Biblioteca",Icons.Rounded.LibraryBooks),News("Novedades",Icons.Rounded.Schedule),
    Lists("Playlists",Icons.Rounded.QueueMusic),Downloads("Descargas",Icons.Rounded.Download),
    Settings("Configuración",Icons.Rounded.Settings)
}
internal class Ui(val s:Store) {
    var page by mutableStateOf(Page.Library)
    var feed by mutableStateOf<String?>(null)
    var preview by mutableStateOf<Show?>(null)
    var listId by mutableStateOf("")
    var full by mutableStateOf(false)
    var modal by mutableStateOf<(@Composable ()->Unit)?>(null)
    var subtitle by mutableStateOf("")
    var chosen by mutableStateOf(emptySet<String>())
    var expanded by mutableStateOf("")
    var query by mutableStateOf("")
    var searching by mutableStateOf(false)
    var results by mutableStateOf(emptyList<Show>())
    var loading by mutableStateOf(false)
    var migrate:()->Unit={}
    var pickFile:(String)->Unit={}
    var permission:()->Unit={}
    var floating:()->Unit={}
    fun go(dest:Page) {
        page=dest; feed=null; preview=null; chosen=emptySet(); expanded=""; modal=null
    }
    fun openPlaylist(key:String?,source:String?) {
        val lists=s.library.lists
        val origin=lists.find { it.id==source }
        listId=(origin ?: key?.let { s.library.resumeList(it,s.prefs.getString("lastList",null)) }
            ?: lists.first { it.global }).id
        full=false
        go(Page.Lists)
    }
    fun openWidget(list:String?,key:String?) {
        openPlaylist(key,list)
        if(key==null) return
        if(s.now.episode?.key!=key) {
            val source=s.library.lists.find { it.id==listId } ?: return
            val episode=source.entries.find { it.key==key } ?: return
            s.play(source.entries,episode,source.id)
        }
        full=true
    }
    fun show(name:String,body:@Composable ()->Unit) { subtitle=name; modal=body }
    fun confirm(name:String,question:String,action:()->Unit)=show(name) {
        Text(question)
        Button(onClick={ modal=null; action() },modifier=Modifier.fillMaxWidth()) { Text("Confirmar") }
    }
    fun prompt(name:String,value:String="",label:String=name,action:(String)->Unit)=show(name) {
        var input by remember { mutableStateOf(value) }
        OutlinedTextField(input,{input=it},label={Text(label)},singleLine=true,modifier=Modifier.fillMaxWidth())
        Button(onClick={modal=null;action(input.trim())},enabled=input.isNotBlank(),modifier=Modifier.fillMaxWidth()) { Text("Aceptar") }
    }
    fun choose(title:String,options:List<String>,action:(Int)->Unit)=show(title) {
        options.forEachIndexed { index,text -> Option(text) { modal=null;action(index) } }
    }
    fun pickList(title:String,exclude:String?=null,action:(Playlist)->Unit) {
        val options=s.library.lists.filter { it.id!=exclude }
        choose(title,options.map { it.name }) { action(options[it]) }
    }
    fun speed(feed:String?=null)=show("Velocidad de reproducción") {
        var value by remember { mutableIntStateOf(((if(feed!=null) s.rates.optDouble(feed,s.rate.toDouble()).toFloat() else s.now.speed)*10).roundToInt()) }
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceEvenly,verticalAlignment=Alignment.CenterVertically) {
            Tool(Icons.Rounded.Remove,"Más lento",enabled=value>5) { value--;s.speed(value/10f,feed) }
            Text(rateLabel(value/10f),fontSize=28.sp,fontWeight=FontWeight.Bold)
            Tool(Icons.Rounded.Add,"Más rápido",enabled=value<20) { value++;s.speed(value/10f,feed) }
        }
        Text("De 0,5× a 2,0×",color=dim)
    }
    fun add(e:Ep) = pickList("Añadir a playlist") { l -> s.task { s.updateList(l.add(listOf(e)));s.message="En «"+l.name+"»" } }
    fun detail(e:Ep,queue:List<Ep> = listOf(e),id:String?=null):Unit = show(e.title) {
        Row(horizontalArrangement=Arrangement.spacedBy(12.dp),verticalAlignment=Alignment.CenterVertically) {
            Art(e.art,Modifier.size(62.dp))
            Column(Modifier.weight(1f)) { Text(e.podcast,fontWeight=FontWeight.Bold); Caption(meta(e)) }
            Play(e,queue,id)
        }
        Row {
            EpisodeActions(e)
            if(e.canShare()) Tool(Icons.Rounded.Share,"Compartir episodio") { share(e) }
            Tool(Icons.Rounded.MoreVert,"Opciones") { options(e,s.library.lists.find { it.id==id }) }
        }
        Description(e)
    }
    fun options(e:Ep,list:Playlist?=null)=show(e.title) {
        Option("Ver ficha completa") { detail(e,list?.entries ?: listOf(e),list?.id) }
        if(e.canShare()) Option("Compartir episodio",Icons.Rounded.Share) { share(e) }
        Option("Añadir a otra playlist") { add(e) }
        if(list!=null) {
            Option("Mover a otra playlist") { transfer(list,setOf(e.key)) }
            Option("Seleccionar") { modal=null;chosen=setOf(e.key) }
            Option("Subir al principio") { modal=null; s.task { s.updateList(list.copy(entries=listOf(e)+(list.entries-e))) } }
            Option("Bajar al final") { modal=null;s.task { s.updateList(list.copy(entries=(list.entries-e)+e)) } }
        }
        val done=s.library.progress[e.key]?.complete==true
        Option(if(done)"Marcar pendiente" else "Marcar escuchado") { modal=null;s.mark(e,!done,list?.id) }
        if(!e.local) {
            val file=s.files.find { it.episode.key==e.key }
            if(file==null || file.state=="error") Option("Descargar") { modal=null;s.task { s.download(e) } }
            if(file?.shared==true) Option("Guardar copia en Native") { keepFiles(listOf(file)) }
            else if(file!=null) Option(if(file.ready)"Eliminar descarga" else "Cancelar descarga") { removeFiles(listOf(file)) }
        }
        if(list!=null) Option("Quitar de "+list.name) {
            confirm("Quitar episodio","¿Quitar este episodio de la playlist?") { remove(list,setOf(e.key)) }
        }
    }
    fun remove(list:Playlist,keys:Set<String>) { s.change(s.library.transfer(keys,list.id,null,true));chosen=emptySet() }
    fun transfer(list:Playlist,keys:Set<String>) = pickList("Mover a otra playlist",list.id) { target ->
        s.task { s.change(s.library.transfer(keys,list.id,target.id,true));chosen=emptySet() }
    }
    fun keepFiles(items:List<FileItem>) = confirm("Guardar en Native","Se copiarán "+items.size+" audios al almacenamiento de Native. Ocuparán espacio adicional y seguirán disponibles si desinstalas Total Podcast. Los originales se conservarán.") {
        s.task { s.keepDownloads(items) }
    }
    fun removeFiles(items:List<FileItem>) = confirm("Eliminar descarga","Se retirarán los archivos de este dispositivo. Los episodios seguirán en tus playlists.") {
        s.task { s.remove(items) }
    }
}

internal val LocalUi=staticCompositionLocalOf<Ui> { error("Falta la interfaz") }
internal val ui:Ui @Composable get()=LocalUi.current
internal val mint:Color @Composable get()=MaterialTheme.colorScheme.primary
internal val dim:Color @Composable get()=MaterialTheme.colorScheme.onSurfaceVariant
internal val soft:Color @Composable get()=MaterialTheme.colorScheme.surfaceVariant
internal val live:Color @Composable get()=MaterialTheme.colorScheme.primaryContainer
internal val round=RoundedCornerShape(20.dp)
internal fun clock(n:Int):String {
    val s=n.coerceAtLeast(0)
    return if(s>=3600) "%d:%02d:%02d".format(s/3600,s/60%60,s%60) else "%d:%02d".format(s/60,s%60)
}
internal fun rateLabel(f:Float)="%.1f×".format(java.util.Locale("es"),f)
internal fun day(date:String)=runCatching { Instant.parse(date).atZone(ZoneId.systemDefault()).toLocalDate() }.getOrNull()
internal fun stamp(e:Ep):String {
    val d=day(e.date) ?: return ""
    return when(d) {
        LocalDate.now() -> "Hoy"
        LocalDate.now().minusDays(1) -> "Ayer"
        else -> d.format(DateTimeFormatter.ofPattern("d MMM yyyy",java.util.Locale("es")))
    }
}
internal fun meta(e:Ep)=listOf(stamp(e),if(e.duration>0) clock(e.duration) else "").filter { it.isNotBlank() }.joinToString(" · ")

@Composable internal fun Tool(icon:ImageVector,label:String,active:Boolean=false,enabled:Boolean=true,size:Int=38,action:()->Unit) {
    IconButton(onClick=action,enabled=enabled,modifier=Modifier.size(size.dp).background(if(active) mint else soft,CircleShape)) {
        Icon(icon,label,Modifier.size((size*.54f).dp),tint=if(!enabled)dim.copy(alpha=.45f) else if(active)MaterialTheme.colorScheme.background else LocalContentColor.current)
    }
}
@Composable internal fun Caption(text:String,highlight:Boolean=false) {
    Text(text,fontSize=12.sp,lineHeight=16.sp,color=if(highlight) mint else dim,overflow=TextOverflow.Ellipsis,maxLines=2)
}
@Composable internal fun Option(text:String,icon:ImageVector?=null,action:()->Unit) {
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(15.dp)).background(soft).clickable(onClick=action).padding(14.dp),
        verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)) {
        if(icon!=null) Icon(icon,null,Modifier.size(21.dp),tint=mint)
        Text(text,Modifier.weight(1f),fontWeight=FontWeight.Medium,fontSize=15.sp)
        Icon(Icons.Rounded.ChevronRight,null,Modifier.size(18.dp),tint=dim)
    }
}
@Composable internal fun Art(url:String,mod:Modifier,rounded:Boolean=false) {
    Box(mod.clip(if(rounded)CircleShape else RoundedCornerShape(15.dp)).background(live),contentAlignment=Alignment.Center) {
        Icon(Icons.Rounded.GraphicEq,null,Modifier.fillMaxSize(.52f),tint=mint)
        if(url.startsWith("https://")) AsyncImage(url,null,Modifier.fillMaxSize(),contentScale=ContentScale.Crop)
    }
}
@Composable internal fun Header(title:String,back:(()->Unit)?=null,tools:@Composable RowScope.()->Unit={}) {
    Row(Modifier.fillMaxWidth().padding(horizontal=5.dp,vertical=8.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(6.dp)) {
        if(back!=null) Tool(Icons.Rounded.ArrowBack,"Atrás",action=back)
        Text(title,Modifier.weight(1f),fontSize=if(back==null)25.sp else 18.sp,lineHeight=26.sp,letterSpacing=(-.6).sp,fontWeight=FontWeight.Bold,maxLines=2,overflow=TextOverflow.Ellipsis)
        tools()
    }
}
@Composable internal fun Chips(labels:List<String>,current:Int,select:(Int)->Unit) {
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(vertical=5.dp),horizontalArrangement=Arrangement.spacedBy(6.dp)) {
        labels.forEachIndexed { i,name ->
            Text(name,Modifier.clip(CircleShape).background(if(i==current) mint else soft).clickable { select(i) }.padding(horizontal=14.dp,vertical=9.dp),
                fontSize=13.sp,fontWeight=FontWeight.SemiBold,color=if(i==current)MaterialTheme.colorScheme.background else LocalContentColor.current)
        }
    }
}
@Composable internal fun Play(e:Ep,queue:List<Ep>,id:String?,size:Int=40,offline:Boolean=false) {
    val s=ui.s
    val current=s.now.episode?.key==e.key
    val pause=current && s.now.playing
    Tool(if(pause)Icons.Rounded.Pause else Icons.Rounded.PlayArrow,if(pause)"Pausar" else "Reproducir",current,size=size) { s.play(queue,e,id,offline) }
}
@Composable internal fun Description(e:Ep) {
    val s=ui.s
    val description=produceState("",e.key,e.description) {
        var text=e.description
        if(text.isBlank()) {
            val source=s.library.shows.find { it.feed==e.feed } ?: if(http(e.feed)) Show(e.feed,e.podcast) else null
            text=source?.episodes?.find { it.key==e.key }?.description.orEmpty()
            if(text.isBlank() && source!=null) text=runCatching { s.load(source).episodes.find { it.key==e.key }?.description }.getOrNull().orEmpty()
        }
        value=withContext(Dispatchers.Default) { clean(text).ifBlank { "Descripción no disponible." } }
    }
    Text(description.value.ifBlank { "Buscando descripción…" },fontSize=15.sp,lineHeight=23.sp,color=dim)
}

@Composable internal fun App(s:Store,foreground:Boolean,target:Intent?,u:Ui=remember { Ui(s) },consumed:()->Unit) {
    val c=LocalContext.current
    val snacks=remember { SnackbarHostState() }
    val blue=Color(0xFF9AEFDA)
    val colors=if(s.dark) darkColorScheme(primary=blue,onPrimary=Color(0xFF11392F),primaryContainer=Color(0xFF204740),
        background=Color(0xFF111F22),surface=Color(0xFF111F22),surfaceVariant=Color(0xFF202E31),onSurfaceVariant=Color(0xFFB3C9C7),
        onBackground=Color(0xFFF4FAF9),onSurface=Color(0xFFF4FAF9))
        else lightColorScheme(primary=Color(0xFF006658),primaryContainer=Color(0xFFD1F2E7),background=Color(0xFFF8FFFC),
            surface=Color(0xFFF8FFFC),surfaceVariant=Color(0xFFE9F4F1),onSurfaceVariant=Color(0xFF476361),onBackground=Color(0xFF132928))
    val request=rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { if(!it) s.message="Las notificaciones están desactivadas." }
    u.permission={ if(android.os.Build.VERSION.SDK_INT>=33) request.launch(android.Manifest.permission.POST_NOTIFICATIONS) }
    val overlay=rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        if(android.provider.Settings.canDrawOverlays(c)) PlaybackService.showFloating(c)
    }
    u.floating={
        if(android.provider.Settings.canDrawOverlays(c)) PlaybackService.showFloating(c)
        else u.confirm("Minirreproductor","Para mostrar los controles encima de otras apps, habilita este permiso en Ajustes.") {
            s.task { overlay.launch(Intent(android.provider.Settings.ACTION_MANAGE_OVERLAY_PERMISSION,Uri.parse("package:"+c.packageName))) }
        }
    }
    var mode by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf("") }
    var listId by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf("") }
    val create=rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if(uri!=null) s.task { s.export(uri) }
    }
    val file=rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if(uri!=null) when(mode) {
            "audio" -> s.task { s.local(uri,false,listId) }
            "json" -> u.confirm("Importar biblioteca","Se sustituirán las listas, suscripciones e historial de Native. La app habitual no cambia.") { s.task { s.restore(uri,true,"") } }
            else -> u.prompt("Importar OPML o M3U","Importada","Nombre para M3U") { s.task { s.restore(uri,false,it.take(80)) } }
        }
    }
    val folder=rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { if(it!=null)s.task { s.local(it,true,listId) } }
    val migrate=rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val ticket=result.data?.getStringExtra("ticket")
        if(result.resultCode==android.app.Activity.RESULT_OK && !ticket.isNullOrBlank()) {
            s.task { s.receiveMigration(ticket) }
            u.show("Importar de Total Podcast") { MigrationReport() }
        } else s.message=if(result.resultCode==android.app.Activity.RESULT_CANCELED) "Exportación cancelada." else "No se pudo leer Total Podcast. Abre la app anterior y vuelve a intentarlo."
    }
    u.migrate={ s.task { migrate.launch(migrationIntent(c)) } }
    u.pickFile={ type ->
        mode=type;listId=u.listId
        when(type) {
            "export" -> create.launch("Total-Podcast-Native.json")
            "folder" -> folder.launch(null)
            else -> file.launch(arrayOf(if(type=="audio") "audio/*" else "*/*"))
        }
    }
    LaunchedEffect(s.ready,foreground,s.migrating) {
        if(s.ready && foreground && !s.migrating) {
            if(s.library.shows.isNotEmpty() && !s.refreshing && System.currentTimeMillis()-s.prefs.getLong("last",0)>86400000L) s.task { s.refresh() }
            launch {
                while(isActive) {
                    if(s.linked.isNotEmpty()) s.task { s.synchronize() }.join()
                    delay(45000)
                }
            }
            launch {
                while(isActive) {
                    s.task { s.journal(); s.pollFiles() }.join()
                    delay(2500)
                }
            }
            while(isActive) { s.poll();delay(500) }
        }
    }
    LaunchedEffect(s.ready,target) {
        if(s.ready && target!=null) {
            s.poll()
            if(target.hasExtra("widget_playlist")) {
                u.openWidget(target.getStringExtra("widget_playlist"),target.getStringExtra("widget_episode"))
            }
            if(target.action==DailyNews.OPEN) u.go(Page.News)
            if(target.action==PlayerWidget.OPEN) { u.modal=null; u.full=s.now.episode!=null }
            consumed()
        }
    }
    LaunchedEffect(s.message) {
        if(s.message.isNotEmpty()) { snacks.showSnackbar(s.message);s.message="" }
    }
    BackHandler(u.full || u.feed!=null || u.chosen.isNotEmpty() || u.searching || u.page!=Page.Library) {
        when {
            u.full -> u.full=false
            u.chosen.isNotEmpty() -> u.chosen=emptySet()
            u.feed!=null -> {u.feed=null;u.preview=null}
            u.page!=Page.Library -> u.go(Page.Library)
            else -> u.searching=false
        }
    }
    CompositionLocalProvider(LocalUi provides u) {
        MaterialTheme(colorScheme=colors) {
            Surface(Modifier.fillMaxSize(),color=colors.background) {
                Box(Modifier.fillMaxSize().safeDrawingPadding()) {
                    if(!s.ready) {
                        if(s.error.isEmpty()) CircularProgressIndicator(Modifier.align(Alignment.Center))
                        else Text(s.error,Modifier.align(Alignment.Center).padding(20.dp))
                    } else {
                        Column(Modifier.fillMaxSize().padding(horizontal=10.dp)) {
                            Box(Modifier.weight(1f)) {
                                when(u.page) {
                                    Page.Library -> LibraryScreen()
                                    Page.News -> News()
                                    Page.Lists -> Lists()
                                    Page.Downloads -> Downloads()
                                    Page.Settings -> SettingsScreen()
                                }
                            }
                            Dock()
                        }
                        AnimatedVisibility(u.full && s.now.episode!=null,enter=slideInVertically { it },exit=slideOutVertically { it }) {
                            PlayerScreen()
                        }
                    }
                    SnackbarHost(snacks,Modifier.align(Alignment.BottomCenter).padding(bottom=74.dp))
                    u.modal?.let { content ->
                        Dialog(onDismissRequest={u.modal=null}) {
                            Surface(shape=RoundedCornerShape(24.dp)) {
                                Column(Modifier.padding(16.dp),verticalArrangement=Arrangement.spacedBy(10.dp)) {
                                    Row(verticalAlignment=Alignment.CenterVertically) {
                                        Text(u.subtitle,Modifier.weight(1f),fontSize=18.sp,fontWeight=FontWeight.Bold,maxLines=3,overflow=TextOverflow.Ellipsis)
                                        Tool(Icons.Rounded.Close,"Cerrar") {u.modal=null}
                                    }
                                    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(8.dp)) {
                                        key(content) { content() }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable private fun Dock() {
    val u=ui
    val s=u.s
    val now=s.now
    val ep=now.episode ?: s.library.history.firstOrNull { !it.complete && it.position>0 }
    Row(Modifier.fillMaxWidth().padding(vertical=9.dp).clip(CircleShape).background(soft).padding(6.dp),
        verticalAlignment=Alignment.CenterVertically) {
        if(ep!=null) {
            Row(Modifier.clip(CircleShape).background(mint).pointerInput(ep.key) {
                detectVerticalDragGestures { _,delta -> if(delta< -4 && s.now.episode!=null)u.full=true }
            }.padding(start=4.dp,end=7.dp,top=4.dp,bottom=4.dp),horizontalArrangement=Arrangement.spacedBy(10.dp),verticalAlignment=Alignment.CenterVertically) {
                Art(ep.art,Modifier.size(35.dp).clickable { if(now.episode==null) s.play(listOf(ep),ep);u.full=true },true)
                Box(Modifier.size(38.dp).clip(CircleShape).clickable {
                    if(now.episode==null) s.play(listOf(ep),ep) else s.playback.toggle()
                },contentAlignment=Alignment.Center) {
                    Icon(if(now.playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,if(now.playing)"Pausar" else "Reproducir",Modifier.size(22.dp),tint=MaterialTheme.colorScheme.background)
                }
            }
            Spacer(Modifier.width(9.dp))
        }
        Page.entries.forEach { page ->
            Box(Modifier.weight(1f).height(44.dp).clipToBounds()
                .clickable(role=androidx.compose.ui.semantics.Role.Button) { u.go(page) },contentAlignment=Alignment.Center) {
                Box(Modifier.size(39.dp).clip(CircleShape).background(if(u.page==page)live else Color.Transparent),contentAlignment=Alignment.Center) {
                    Icon(page.icon,page.label,tint=if(u.page==page)mint else dim,modifier=Modifier.size(21.dp))
                }
            }
        }
    }
}

@Composable private fun PlayerScreen() {
    val u=ui
    val s=u.s
    val now=s.now
    val e=now.episode ?: return
    val pager=rememberPagerState(pageCount={2})
    LaunchedEffect(e.key) { pager.scrollToPage(0) }
    Surface(Modifier.fillMaxSize(),color=MaterialTheme.colorScheme.background) {
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val landscape=maxWidth>maxHeight
            val h=maxHeight
            val cover: @Composable (Modifier)->Unit = { mod ->
                Column(mod, horizontalAlignment=Alignment.CenterHorizontally) {
                    HorizontalPager(pager,Modifier.weight(1f).fillMaxWidth()) { i ->
                        if(i==0) Box(Modifier.fillMaxSize().pointerInput(Unit) {
                            var dy=0f
                            detectVerticalDragGestures(onDragStart={dy=0f},onDragEnd={if(dy>52.dp.toPx())u.full=false}) { _,d->dy+=d }
                        },contentAlignment=Alignment.Center) { Art(e.art,Modifier.fillMaxHeight().aspectRatio(1f)) }
                        else Column(Modifier.fillMaxSize().clip(round).background(soft).verticalScroll(rememberScrollState()).padding(16.dp)) { Description(e) }
                    }
                    Row(Modifier.padding(9.dp),horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                        repeat(2) { Box(Modifier.size(7.dp).background(if(it==pager.currentPage)mint else dim.copy(.3f),CircleShape)) }
                    }
                }
            }
            val controls: @Composable (Modifier)->Unit = { mod ->
                Column(mod.verticalScroll(rememberScrollState()),horizontalAlignment=Alignment.CenterHorizontally) {
                    Text(e.title,fontWeight=FontWeight.Bold,fontSize=21.sp,maxLines=2,lineHeight=25.sp,overflow=TextOverflow.Ellipsis)
                    Text(e.podcast,Modifier.padding(vertical=4.dp).basicMarquee(iterations=Int.MAX_VALUE),color=mint,maxLines=1)
                    if(now.error.isNotBlank()) Text(now.error,color=MaterialTheme.colorScheme.error)
                    if(now.loading) LinearProgressIndicator(Modifier.fillMaxWidth())
                    var seek by remember(e.key) { mutableFloatStateOf(-1f) }
                    val end=now.length.toFloat().coerceAtLeast(1f)
                    Slider(if(seek>=0)seek else now.position.toFloat(),{seek=it},valueRange=0f..end,enabled=now.length>0,
                        onValueChangeFinished={ if(seek>=0)s.playback.seek(seek.toDouble());seek=-1f })
                    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween) {
                        Caption(clock(if(seek>=0)seek.toInt() else now.position.toInt()))
                        Caption("−"+clock((now.length-now.position).toInt()))
                    }
                    Row(Modifier.fillMaxWidth().padding(vertical=10.dp),horizontalArrangement=Arrangement.SpaceEvenly,verticalAlignment=Alignment.CenterVertically) {
                        Tool(Icons.Rounded.QueueMusic,"Abrir playlist") {
                            val session=PlaybackService.widgetSession()
                            val current=session?.widgetQueue()?.getOrNull(session.queueIndex())
                            u.openPlaylist(e.key,current?.takeIf { it.str("key")==e.key }?.str("playlistId"))
                        }
                        Tool(Icons.Rounded.FastRewind,"Retroceder 30 segundos",size=44) { s.playback.skip(-30) }
                        Play(e,listOf(e),null,64)
                        Tool(Icons.Rounded.FastForward,"Avanzar 30 segundos",size=44) { s.playback.skip(30) }
                        Text(rateLabel(now.speed),Modifier.clip(CircleShape).background(soft).clickable { u.speed() }.padding(10.dp),fontWeight=FontWeight.Bold,fontSize=14.sp)
                    }
                    now.next?.let { next ->
                        Row(Modifier.fillMaxWidth().clip(round).background(soft).clickable { s.playback.playNext(next.key) }.padding(10.dp),
                            horizontalArrangement=Arrangement.spacedBy(10.dp),verticalAlignment=Alignment.CenterVertically) {
                            Art(next.art,Modifier.size(44.dp))
                            Column(Modifier.weight(1f)) { Caption("A continuación",true);Text(next.title,maxLines=1,overflow=TextOverflow.Ellipsis) }
                            Icon(Icons.Rounded.SkipNext,"Siguiente")
                        }
                    }
                }
            }
            Column(Modifier.fillMaxSize().padding(horizontal=19.dp)) {
                Row(Modifier.fillMaxWidth().pointerInput(Unit) { detectVerticalDragGestures { _,d->if(d>4)u.full=false } }.padding(vertical=6.dp),
                    horizontalArrangement=Arrangement.SpaceBetween,verticalAlignment=Alignment.CenterVertically) {
                    Box(Modifier.size(40.dp).clickable { u.full=false },contentAlignment=Alignment.Center) { Box(Modifier.size(31.dp,4.dp).background(dim,CircleShape)) }
                    Text(if (Speakers.monitoring) "Mando Cast" else Speakers.name ?: "Total Podcast",
                        Modifier.weight(1f).clickable(enabled=Speakers.monitoring) { u.full=false;u.go(Page.Settings) },maxLines=1,
                        overflow=androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                        textAlign=androidx.compose.ui.text.style.TextAlign.Center,fontWeight=FontWeight.Bold)
                    if(e.canShare()) Tool(Icons.Rounded.Share,"Compartir episodio") { u.share(e) }
                    SpeakerButton(e,s.dark)
                    Tool(Icons.Rounded.PictureInPictureAlt,"Ventana flotante") { u.floating() }
                }
                if(landscape) Row(Modifier.fillMaxSize(),horizontalArrangement=Arrangement.spacedBy(16.dp)) {
                    cover(Modifier.weight(1f));controls(Modifier.weight(1.3f))
                } else {
                    cover(Modifier.weight(1f));controls(Modifier.heightIn(max=h*.54f))
                }
            }
        }
    }
}
