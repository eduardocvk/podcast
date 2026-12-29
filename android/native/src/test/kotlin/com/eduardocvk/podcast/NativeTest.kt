package com.eduardocvk.podcast

import android.os.Looper
import android.view.View
import android.view.MotionEvent
import android.view.ViewGroup
import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.activity.compose.setContent
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.foundation.layout.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.*
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.Duration
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[34],qualifiers="w390dp-h844dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class NativeTest {
    private val feed="https://example.test/rss"
    private val ep=Ep(episodeKey(feed,"one"),"El arte de correr sin prisa","Kilómetros de más","https://example.test/1.mp3","one",duration=3120,description="Una descripción.")
    private val list=Playlist("Global","global",listOf(ep))
    private val show=Show(feed,ep.podcast,episodes=listOf(ep))
    private val source=Library(listOf(show),listOf(list),listOf(ep.copy(position=123.25,updated=17)))
    @Test fun cleanupChecksAllPlaylistsAndOnlyOwnCompletedDownloads() {
        fun file(id:String)=FileItem(ep.copy(key=id,audio="https://example.test/$id.mp3"),id,"ready",100,100,"")
        val kept=file("kept")
        val imported=file("imported")
        val files=listOf(kept,imported,file("free"),file("shared").copy(shared=true),file("partial").copy(state="paused"))
        val library=source.copy(lists=listOf(list.copy(entries=listOf(kept.episode.copy(audio="new"))),
            Playlist("Guardados","saved",listOf(imported.episode.copy(key="different")))))
        assertEquals(setOf("free"),library.unlistedDownloads(files))
        assertTrue(library.unlistedDownloads(listOf(kept,imported)).isEmpty())
        assertEquals(setOf("kept","imported","free"),library.copy(lists=emptyList()).unlistedDownloads(files))
    }
    @Test fun shareOnlyPublicEpisodeAndExplicitStart() {
        assertEquals(3755,shareStart("62","35",4000))
        assertNull(shareStart("1","60",500))
        assertNull(shareStart("2","30",150))
        assertEquals(0,shareStart("0","00",0))
        assertFalse(ep.copy(audio="https://podcast.local/local-audio/abc").canShare())
        val payload=ep.copy(position=19.0).sharePayload(135,500)
        assertEquals(135,payload.getInt("start"))
        assertEquals(setOf("title","audio","podcast","artwork","start","duration"),payload.keys().asSequence().toSet())
    }
    @Test fun rssAndWebKey() {
        val rss="""<rss xmlns:itunes="http://example.test"><channel><title>Mi programa</title>
          <item><guid>one</guid><title>Un episodio</title><enclosure url="https://example.test/1.mp3" type="audio/mpeg"/>
          <itunes:duration>1:02:03</itunes:duration><pubDate>Sat, 03 Jan 2026 10:00:00 GMT</pubDate>
          <description><![CDATA[<p>Texto</p>]]></description></item></channel></rss>"""
        val entry=parseFeed(show,rss.toByteArray()).episodes.single()
        assertEquals(3723,entry.duration)
        assertEquals("Texto",clean(entry.description))
        assertEquals("Mi programa",entry.podcast)
        assertEquals("2026-01-03T10:00:00Z",entry.date)
        assertEquals("""["https://example.test/rss","one"]""",entry.key)
    }
    @Test fun atom() {
        val atom="""<feed xmlns="http://www.w3.org/2005/Atom"><title>Ejemplo</title><entry><id>one</id>
            <title>Título</title><link rel="enclosure" href="https://example.test/1.mp3"/></entry></feed>"""
        assertEquals(ep.key,parseFeed(show,atom.toByteArray()).episodes.single().key)
    }
    @Test fun backupAndHistory() {
        assertEquals(source,Library.read(JSONObject(source.json(true).toString())))
        val restored=Library.read(source.json())
        assertEquals(123.25,restored.history.single().position,0.0)
        assertTrue(restored.shows.single().episodes.isEmpty())
        assertTrue(restored.lists.single().entries.single().description.isEmpty())
    }
    @Test fun playlistTransfers() {
        val original=source.defaults()
        val running=original.lists.first { it.running }
        val copy=original.transfer(setOf(ep.key),list.id,running.id,false)
        assertEquals(2,copy.lists.sumOf { it.entries.size })
        val moved=copy.transfer(setOf(ep.key),list.id,running.id,true)
        assertEquals(1,moved.lists.sumOf { it.entries.size })
        assertTrue(moved.lists.first { it.global }.entries.isEmpty())
    }
    @Test fun syncPreservesConcurrentUpdates() {
        val a=source.copy(history=listOf(ep.copy(position=215.5,updated=22)))
        val b=source.copy(lists=listOf(list.copy(entries=emptyList())))
        val combined=merge(source,a,b)
        assertTrue(combined.lists.single().entries.isEmpty())
        assertEquals(215.5,combined.history.single().position,0.0)
    }
    @Test fun garminAndLocal() {
        val payload=watchPayload(listOf(list))
        assertEquals("mp3",payload.rows("episodes").single().str("format"))
        val local=ep.copy(audio="https://podcast.local/local-audio/one")
        val offline=list.copy(entries=listOf(local))
        assertTrue(runCatching { watchPayload(listOf(offline)) }.isFailure)
        assertTrue(source.copy(lists=listOf(offline)).snapshot().lists.single().entries.isEmpty())
    }
    @Test fun databaseRoundTrip() {
        val app=RuntimeEnvironment.getApplication()
        val huge=source.copy(shows=listOf(show.copy(episodes=List(250) { i->ep.copy(key=episodeKey(feed,"$i"),id="$i",description="á".repeat(9000)) })))
        LibraryDb(app).use { db ->
            db.write(Library(),huge)
            assertEquals(250,db.read().shows.first().episodes.size)
            db.write(huge,source)
            assertEquals(source,db.read())
        }
    }
    private val two=ep.copy(key=episodeKey(feed,"two"),title="Segundo episodio",audio="https://example.test/2.mp3")
    private val three=ep.copy(key=episodeKey(feed,"three"),title="Tercer episodio",audio="https://example.test/3.mp3")
    @Test fun resumeKeepsSourceAndOrder() {
        val running=Playlist("Correr","run",listOf(two,ep,three))
        val db=source.copy(lists=listOf(running,list))
        assertEquals(list,db.resumeList(ep.key,null))
        val selected=db.resumeList(ep.key,"run")!!
        val queue=db.audioItems(selected.entries,selected.id,false)
        assertEquals(listOf(two.key,ep.key,three.key),queue.map { it.str("key") })
        assertEquals(123.25,queue[1].getDouble("resume"),0.001)
        assertEquals("run",queue[2].getString("playlistId"))
        assertNull(db.resumeList("absent","run"))
    }
    @Test fun dragSpeedAndDestination() {
        assertEquals(0f,dragSpeed(300f,600f))
        assertEquals(90f,dragSpeed(562f,600f))
        assertEquals(-90f,dragSpeed(38f,600f))
        assertEquals(180f,dragSpeed(700f,600f))
        assertEquals(-180f,dragSpeed(-100f,600f))
        val rows=(0..12).toList()
        assertEquals(rows,rows.reordered(0,10).reordered(10,0))
        assertEquals(listOf(0,2,3,1),rows.take(4).reordered(1,3))
    }
    @Test fun joiningCastDoesNotReplaceWebAudio() {
        assertTrue(useRemoteControls(true,false,null,false))
        assertTrue(useRemoteControls(false,true,null,false))
        assertTrue(useRemoteControls(false,false,"total-podcast-web",false))
        assertTrue(useRemoteControls(false,false,null,true))
        assertTrue(useRemoteControls(false,false,null,false,statusKnown=false))
        assertFalse(useRemoteControls(false,false,null,false))
    }
    @Test fun speakerGroupUsesSystemPickerOrDynamicDialog() {
        val modern=groupParams(null,33)
        assertTrue(modern.isMediaTransferReceiverEnabled)
        assertTrue(modern.isOutputSwitcherEnabled)
        val legacy=groupParams(modern,31)
        assertFalse(legacy.isOutputSwitcherEnabled)
        assertEquals(androidx.mediarouter.media.MediaRouterParams.DIALOG_TYPE_DYNAMIC_GROUP,legacy.dialogType)
    }
    @Test fun openCastChooserTwice() {
        // Robolectric's MediaRouter2 has no system routes. Check the production declaration,
        // then exercise both AndroidX dialogs using the in-process provider.
        val app = RuntimeEnvironment.getApplication()
        val receiver = androidx.mediarouter.media.MediaTransferReceiver::class.java
        assertTrue(androidx.mediarouter.media.MediaTransferReceiver.isDeclared(app))
        app.packageManager.setComponentEnabledSetting(android.content.ComponentName(app,receiver),
            android.content.pm.PackageManager.COMPONENT_ENABLED_STATE_DISABLED,android.content.pm.PackageManager.DONT_KILL_APP)
        val controller=Robolectric.buildActivity(MainActivity::class.java).setup()
        val activity=controller.get()
        try {
            val manager=activity.supportFragmentManager
            for (theme in listOf(androidx.appcompat.R.style.Theme_AppCompat_Light,androidx.appcompat.R.style.Theme_AppCompat)) {
                val button=androidx.mediarouter.app.MediaRouteButton(android.view.ContextThemeWrapper(activity,theme))
                button.routeSelector=androidx.mediarouter.media.MediaRouteSelector.Builder()
                    .addControlCategory("com.google.android.gms.cast.CATEGORY_CAST/CC1AD845").build()
                activity.setContentView(button)
                repeat(2) { pass ->
                    val router = androidx.mediarouter.media.MediaRouter.getInstance(activity)
                    router.routerParams = if (pass==0) null else groupParams(null,29)
                    button.performClick()
                    manager.executePendingTransactions()
                    val dialog=manager.fragments.filterIsInstance<androidx.mediarouter.app.MediaRouteChooserDialogFragment>().single()
                    assertTrue(dialog.requireDialog().isShowing)
                    dialog.dismiss()
                    manager.executePendingTransactions()
                }
            }
        } finally { controller.pause().stop().destroy() }
    }
    @Test fun castUsesPublisherFormatOrAudioPath() {
        assertEquals("audio/mpeg",castMime(ep.json()))
        assertEquals("audio/mp4",castMime(ep.copy(audio="https://example.test/a.M4A?t=1").json()))
        assertEquals("audio/aac",castMime(ep.copy(mime="audio/aac; codec=x").json()))
    }
    @Test fun castKeepsPositionAndNeverSendsLocalDocuments() {
        val controller=Robolectric.buildService(PlaybackService::class.java).create()
        val service=controller.get()
        fun field(name:String)=PlaybackService::class.java.getDeclaredField(name).apply { isAccessible=true }
        fun set(name:String,value:Any)=field(name).set(service,value)
        val entries=source.audioItems(listOf(ep),list.id,false)
        val calls=mutableListOf<String>()
        var at=90000L
        fun fake()=java.lang.reflect.Proxy.newProxyInstance(EpisodePlayer::class.java.classLoader,arrayOf(EpisodePlayer::class.java)) { _,method,args ->
            calls.add(method.name)
            when(method.name) {
                "getCurrentPosition" -> at
                "getDuration" -> 180000L
                "applyRate" -> 1f
                "seekTo" -> { at=args[0] as Long; null }
                "prepare" -> { assertEquals(ep.audio,args[0].toString()); at=0; null }
                else -> null
            }
        } as EpisodePlayer
        try {
            set("episode",entries.first())
            set("queue",entries)
            set("index",0)
            set("player",fake())
            set("prepared",true)
            set("wantsPlay",true)
            set("speed",1f)
            set("phase",android.media.session.PlaybackState.STATE_PLAYING)
            val remote=fake()
            PlaybackService.route { _,_ -> remote }
            val listener=field("events").get(service) as EpisodePlayer.Listener
            listener.prepared(remote)
            assertEquals(90000L,at)
            listener.sought(remote)
            assertTrue(calls.indexOf("release") in 0 until calls.indexOf("prepare"))
            assertTrue(calls.contains("start"))
            PlaybackService.remoteState(remote,false)
            assertFalse(service.isPlaying)
            val paused=fake()
            PlaybackService.route { _,_ -> paused }
            listener.prepared(paused)
            listener.sought(paused)
            assertEquals(android.media.session.PlaybackState.STATE_PAUSED,field("phase").get(service))
            assertEquals(1,calls.count { it=="start" })
            PlaybackService.remoteState(remote,true)
            assertFalse(service.isPlaying)
            PlaybackService.remoteState(paused,true)
            assertTrue(service.isPlaying)
            entries.first().put("audio","https://podcast.local/local-audio/123")
            PlaybackService.route { _,_ -> error("Local file reached Cast") }
            assertTrue((field("error").get(service) as String).contains("Desconecta Cast"))
            assertEquals(2,calls.count { it=="prepare" })
        } finally {
            controller.destroy()
            PlaybackService.route(null)
        }
    }
    @Test fun pausedPlayerFollowsWebWithoutWritingLocalProgress() {
        val controller=Robolectric.buildService(PlaybackService::class.java).create()
        val service=controller.get()
        fun field(name:String)=PlaybackService::class.java.getDeclaredField(name).apply { isAccessible=true }
        fun set(name:String,value:Any)=field(name).set(service,value)
        val listener=field("events").get(service) as EpisodePlayer.Listener
        val entries=source.audioItems(listOf(ep),list.id,false)
        var at=90000L
        val player=java.lang.reflect.Proxy.newProxyInstance(EpisodePlayer::class.java.classLoader,arrayOf(EpisodePlayer::class.java)) { _,method,args ->
            when(method.name) {
                "getCurrentPosition" -> at
                "getDuration" -> 180000L
                "seekTo" -> { at=args[0] as Long; null }
                else -> null
            }
        } as EpisodePlayer
        try {
            set("episode",entries.first())
            set("queue",entries)
            set("index",0)
            set("player",player)
            set("prepared",true)
            set("position",at)
            set("duration",180000L)
            set("phase",android.media.session.PlaybackState.STATE_PLAYING)
            service.followProgress(ep.key,30000L,100L)
            assertEquals(90000L,at)
            set("phase",android.media.session.PlaybackState.STATE_PAUSED)
            service.followProgress("other",30000L,100L)
            assertEquals(90000L,at)
            service.followProgress(ep.key,31250L,100L)
            assertEquals(31250L,at)
            listener.sought(player)
            assertFalse(PlaybackBridge.journal(service).contains(ep.key))
            assertFalse(service.isPlaying)
            PlaybackBridge.remember(service,entries.first(),42000L,false)
            service.followProgress(ep.key,51000L,101L)
            assertEquals(31250L,at)
        } finally { controller.destroy() }
    }
    @Test fun endUsesUpdatedQueue() {
        val controller=Robolectric.buildService(PlaybackService::class.java).create()
        val service=controller.get()
        fun field(name:String)=PlaybackService::class.java.getDeclaredField(name).apply { isAccessible=true }
        fun set(name:String,value:Any)=field(name).set(service,value)
        val listener=field("events").get(service) as EpisodePlayer.Listener
        val initial=source.audioItems(listOf(ep,two,three),list.id,false)
        val player=ExoEpisodePlayer(service,listener)
        try {
            set("episode",initial.first())
            set("queue",initial)
            set("index",0)
            set("player",player)
            set("prepared",true)
            set("position",1000L)
            val revised=source.audioItems(listOf(two,ep,three),list.id,false)
            service.reviseQueue(revised,1)
            assertSame(player,field("player").get(service))
            assertEquals(1000L,field("position").get(service))
            val warm=ExoEpisodePlayer(service,listener)
            set("preloadedPlayer",warm)
            set("preloadedEpisode",revised.last())
            listener.ended(player)
            assertSame(warm,field("player").get(service))
            assertEquals(2,service.queueIndex())
            assertEquals(three.key,JSONObject(PlaybackService.state).getJSONObject("episode").str("key"))
            assertTrue(service.isPlaying)
            set("prepared",true)
            listener.ended(warm)
            assertFalse(service.isPlaying)
            assertEquals(2,service.queueIndex())
        } finally {
            controller.destroy()
            val writer=ListeningLog::class.java.getDeclaredField("writer").apply { isAccessible=true }.get(null) as java.util.concurrent.ExecutorService
            writer.submit {}.get(5,java.util.concurrent.TimeUnit.SECONDS)
            ListeningLog.get(service).close()
        }
    }
    @Test fun transferIsOneShot() {
        val bytes="local".toByteArray()
        val ticket=SharedEpisodes.authorize(bytes)
        assertTrue(runCatching { SharedEpisodes.consume("invalid") }.isFailure)
        assertArrayEquals(bytes,SharedEpisodes.consume(ticket))
        assertTrue(runCatching { SharedEpisodes.consume(ticket) }.isFailure)
        val provider=Robolectric.buildContentProvider(SharedEpisodes::class.java).create().get()
        assertTrue(runCatching { provider.query(android.net.Uri.parse("content://test/episodes"),null,null,null,null) }.isFailure)
        assertTrue(runCatching { provider.openFile(android.net.Uri.parse("content://test/episodes/invalid"),"rw") }.isFailure)
    }
    @Test fun migrationMergesKeepsLatestAndRejectsOtherLinks() {
        val data=JSONObject().put("library",source.json(true).toString())
            .put("history",source.json(true).getJSONArray("history").toString())
            .put("journal",org.json.JSONArray().put(ep.copy(position=500.0,updated=50).json(false,true)))
        val latest=source.copy(lists=listOf(list.add(listOf(two))))
        val result=importLibrary(data,latest)
        assertEquals(500.0,result.history.single().position,0.0)
        assertEquals(listOf(ep.key,two.key),result.lists.first { it.global }.entries.map { it.key })
        assertEquals(result,importLibrary(data,result))
        val code=newCode()
        verifyLinks("","",code,"")
        assertTrue(runCatching { verifyLinks(code,"",newCode(),"") }.isFailure)
        assertTrue(runCatching { verifyLinks("","a".repeat(64),code,"b".repeat(64)) }.isFailure)
    }
    @Test fun copyVerifiesSizeAndRejectsOverwrite() {
        val d=EpisodeDownloads.get(RuntimeEnvironment.getApplication())
        val raw=ep.json(false)
        val id=EpisodeDownloads.sha256(ep.key)
        val audio=ByteArray(8197) { it.toByte() }
        assertNull(d.completedFile("../test"))
        assertTrue(runCatching { d.saveCopy(raw,9000,audio.inputStream()) }.isFailure)
        assertNull(d.completedFile(id))
        d.saveCopy(raw,audio.size.toLong(),audio.inputStream())
        assertArrayEquals(audio,d.completedFile(id)!!.readBytes())
        assertTrue(runCatching { d.saveCopy(raw,2,byteArrayOf(1,2).inputStream()) }.isFailure)
        assertArrayEquals(audio,d.completedFile(id)!!.readBytes())
        val items=org.json.JSONArray(d.localList())
        assertEquals("ready",items.getJSONObject(0).str("state"))
        assertTrue(JSONObject(d.remove(id)).getBoolean("ok"))
        assertNull(d.completedFile(id))
    }
    @Test fun importingStatisticsTwiceDoesNotDoubleTime() {
        // Robolectric recreates SQLite between cases, while the Java singleton survives.
        val log=ListeningLog::class.java.getDeclaredConstructor(android.content.Context::class.java)
            .apply { isAccessible=true }.newInstance(RuntimeEnvironment.getApplication())
        val entry=JSONObject().put("key",ep.key).put("day","2026-01-02").put("played",50)
            .put("audio",55).put("finished",1).put("updatedAt",100)
        val rows=org.json.JSONArray().put(entry)
        log.importTotals(rows)
        log.importTotals(rows)
        entry.put("played",80)
        log.importTotals(rows)
        val result=org.json.JSONArray(log.read()).getJSONObject(0)
        assertEquals(80,result.getInt("played"))
        assertEquals(1,result.getInt("finished"))
        log.close()
    }
    @Test fun garminSharedSummary() {
        val status=JSONObject().put("progressLinked",true).put("total",3)
            .put("lists",org.json.JSONArray().put(JSONObject().put("name","Correr")))
        val text=watchSummary(status,true)
        assertTrue(text.contains("compartido") && text.contains("Correr") && text.contains("3 episodios"))
    }
    @Test fun privateClipboard() {
        val app=RuntimeEnvironment.getApplication()
        val sample=newCode()
        copyLibraryCode(app,sample.chunked(5).joinToString(" - "))
        val data=app.getSystemService(android.content.ClipboardManager::class.java)!!.primaryClip!!
        assertTrue(sample==data.getItemAt(0).text.toString())
        assertTrue(data.description.extras!!.getBoolean("android.content.extra.IS_SENSITIVE"))
    }
    @Test fun finishedLeavesGlobalAndSourceButKeepsOtherCopies() {
        val running=Playlist("Correr","run",listOf(ep,two))
        val kept=Playlist("Guardados","saved",listOf(ep))
        val old=source.copy(lists=listOf(list.add(listOf(two)),running,kept))
        val done=ep.copy(complete=true,updated=50)
        val remote=old.copy(history=listOf(done))
        val clean=merge(old,old,remote)
        assertEquals(listOf(two),clean.lists.first().entries)
        assertEquals(running,clean.lists[1])
        assertEquals(kept,clean.lists[2])
        assertEquals(listOf(two),running.withoutFinished(done,"run").entries)
        assertEquals(clean,merge(remote,clean,remote))
        val alias=done.copy(key="imported")
        assertTrue(source.copy(history=listOf(alias)).pruneGlobal().lists.first().entries.isEmpty())
        assertEquals(list,source.copy(history=listOf(ep.copy(updated=60),alias)).pruneGlobal().lists.first())
    }
    @Test fun firstLinkCombinesListsAndLatestProgress() {
        val shared=source.snapshot()
        val mobile=shared.copy(lists=listOf(list.add(listOf(two))),history=listOf(ep.copy(updated=30,position=567.0)))
        val result=merge(Library(),mobile,shared)
        assertEquals(listOf(ep.key,two.key),result.lists.single().entries.map { it.key })
        assertEquals(567.0,result.history.single().position,0.0)
        assertEquals(result,merge(result,result,result))
    }
    @Test fun activityAndScreens() {
        val controller=Robolectric.buildActivity(MainActivity::class.java).setup()
        val activity=controller.get()
        val store=Store.get(activity)
        fun tick() { Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(70)) }
        for(i in 0..50) {
            tick()
            if(store.ready) break
            Thread.sleep(20)
        }
        assertTrue(store.error,store.ready)
        assertEquals("com.eduardocvk.podcast.nativeapp",activity.packageName)
        assertEquals("Total Podcast Native",activity.getString(R.string.app_name))
        val dated=ep.copy(date="2026-01-03T10:00:00Z")
        store.change(source.copy(shows=listOf(show.copy(episodes=listOf(dated))),lists=listOf(list.copy(entries=listOf(ep,two,three)))).defaults(),send=false)
        store.prefs.edit().putLong("last",System.currentTimeMillis()).apply()
        val u=Ui(store)
        store.now=Playing(ep,true,2016.0,3120.0,1.2f)
        u.detail(ep)
        u.openWidget(list.id,ep.key)
        assertTrue(u.full && u.modal==null && store.now.playing)
        u.openPlaylist(ep.key,list.id)
        assertTrue(!u.full && u.page==Page.Lists && u.listId==list.id)
        u.full=true
        u.openWidget(list.id,null)
        assertTrue(!u.full && u.page==Page.Lists)
        val root=activity.findViewById<ViewGroup>(android.R.id.content)
        val output=File("build/native-preview").apply { mkdirs() }
        activity.setContent { App(store,false,null,u) {} }
        store.files=listOf(FileItem(ep,"demo","ready",12000000,12000000,""))
        for(page in Page.entries.map { it.name } + "Player") {
            if(page=="Player") u.full=true else u.go(Page.valueOf(page))
            repeat(8) { tick() }
            root.measure(View.MeasureSpec.makeMeasureSpec(390,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(844,View.MeasureSpec.EXACTLY))
            root.layout(0,0,390,844)
            tick()
            assertTrue(root.childCount>0)
            val bitmap=Bitmap.createBitmap(390,844,Bitmap.Config.ARGB_8888)
            root.draw(Canvas(bitmap))
            if(page=="Lists") {
                val down=android.os.SystemClock.uptimeMillis()
                fun touch(action:Int,y:Float) {
                    val motion=MotionEvent.obtain(down,android.os.SystemClock.uptimeMillis(),action,25f,y,0)
                    root.dispatchTouchEvent(motion)
                    motion.recycle()
                    tick()
                }
                touch(MotionEvent.ACTION_DOWN,162f)
                for(i in 1..6) touch(MotionEvent.ACTION_MOVE,162f+16*i)
                repeat(4) { tick() }
                val during=Bitmap.createBitmap(390,844,Bitmap.Config.ARGB_8888)
                root.draw(Canvas(during))
                File(output,"Drag.png").outputStream().use { during.compress(Bitmap.CompressFormat.PNG,100,it) }
                touch(MotionEvent.ACTION_UP,258f)
                assertEquals(listOf(two.key,ep.key,three.key),store.library.lists.first { it.global }.entries.map { it.key })
                val original=store.library
                val items=listOf(ep)+(1..20).map { two.copy(key="drag-"+it,title="Episodio "+it) }
                val global=original.lists.first { it.global }
                store.updateList(global.copy(entries=items))
                repeat(6) { tick() }
                touch(MotionEvent.ACTION_DOWN,162f)
                for(i in 1..11) touch(MotionEvent.ACTION_MOVE,162f+54*i)
                repeat(24) { tick() }
                val scrolled=Bitmap.createBitmap(390,844,Bitmap.Config.ARGB_8888)
                root.draw(Canvas(scrolled))
                File(output,"DragScroll.png").outputStream().use { scrolled.compress(Bitmap.CompressFormat.PNG,100,it) }
                touch(MotionEvent.ACTION_UP,756f)
                val moved=store.library.lists.first { it.global }.entries
                assertTrue("Destino "+moved.indexOf(ep),moved.indexOf(ep)>=8)
                assertEquals(items.drop(1),moved.filterNot { it.key==ep.key })
                repeat(6) { tick() }
                touch(MotionEvent.ACTION_DOWN,684f)
                for(i in 1..12) touch(MotionEvent.ACTION_MOVE,684f-47*i)
                repeat(40) { tick() }
                touch(MotionEvent.ACTION_UP,120f)
                assertEquals(items.map { it.key },store.library.lists.first { it.global }.entries.map { it.key })
                store.change(original,send=false)
            }
            File(output,page+".png").outputStream().use {bitmap.compress(Bitmap.CompressFormat.PNG,100,it)}
        }
        u.full=false
        var scale by mutableFloatStateOf(1f)
        activity.setContent {
            CompositionLocalProvider(LocalDensity provides Density(1f,scale)) {
                Box(Modifier.width(320.dp)) { App(store,false,null,u) {} }
            }
        }
        for(page in listOf(Page.Library,Page.Settings,Page.News)) for(font in listOf(1f,1.5f)) {
            scale=font
            u.go(page)
            repeat(8) { tick() }
            val short=Bitmap.createBitmap(320,844,Bitmap.Config.ARGB_8888)
            root.draw(Canvas(short))
            File(output,page.name+"320-"+font+".png").outputStream().use { short.compress(Bitmap.CompressFormat.PNG,100,it) }
        }
        controller.pause().stop().destroy()
    }
}
