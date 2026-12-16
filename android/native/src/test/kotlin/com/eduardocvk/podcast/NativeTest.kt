package com.eduardocvk.podcast

import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.activity.compose.setContent
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.foundation.layout.*
import androidx.compose.ui.Modifier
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
        store.change(source.defaults(),send=false)
        store.prefs.edit().putLong("last",System.currentTimeMillis()).apply()
        val u=Ui(store)
        store.now=Playing(ep,true,2016.0,3120.0,1.2f)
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
            File(output,page+".png").outputStream().use {bitmap.compress(Bitmap.CompressFormat.PNG,100,it)}
        }
        controller.pause().stop().destroy()
    }
}
