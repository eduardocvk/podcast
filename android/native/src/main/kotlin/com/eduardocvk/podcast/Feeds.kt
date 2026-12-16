package com.eduardocvk.podcast

import android.net.Uri
import android.text.Html
import android.util.Xml
import org.json.JSONObject
import org.xmlpull.v1.XmlPullParser
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.time.Instant
import java.util.Locale

internal fun InputStream.limited(max: Int = 32*1024*1024): ByteArray = use { input ->
    val out=java.io.ByteArrayOutputStream()
    val buffer=ByteArray(16384)
    while(true) {
        val n=input.read(buffer)
        if(n<0) break
        require(out.size()+n<=max) { "El archivo supera el límite de lectura." }
        out.write(buffer,0,n)
    }
    out.toByteArray()
}

internal class NetworkError(val status:Int, message:String):Exception(message)
internal fun request(address: String, method:String="GET", body:JSONObject?=null, headers:Map<String,String> = emptyMap()): ByteArray {
    require(http(address)) { "Enlace no válido" }
    val connection=URL(address.replaceFirst(Regex("^http:"),"https:")).openConnection() as HttpURLConnection
    try {
        connection.connectTimeout=12000
        connection.readTimeout=20000
        connection.requestMethod=method
        connection.instanceFollowRedirects=headers.isEmpty()
        connection.setRequestProperty("User-Agent","TotalPodcastNative/0.1 Android")
        headers.forEach { (k,v) -> connection.setRequestProperty(k,v) }
        if(body!=null) {
            connection.doOutput=true
            connection.setRequestProperty("Content-Type","application/json")
            connection.outputStream.use { it.write(body.toString().toByteArray()) }
        }
        val status=connection.responseCode
        if(status !in 200..299) {
            val text=runCatching { JSONObject(String(connection.errorStream.limited(16384))).str("error") }.getOrNull()
            throw NetworkError(status,text?.takeIf { it.isNotBlank() } ?: "El servidor respondió con el código $status.")
        }
        return connection.inputStream.limited()
    } finally { connection.disconnect() }
}

internal fun search(term:String):List<Show> {
    val result=JSONObject(String(request("https://itunes.apple.com/search?media=podcast&entity=podcast&country=es&limit=24&term="+Uri.encode(term))))
    return result.rows("results").filter { http(it.str("feedUrl")) }.map {
        Show(it.str("feedUrl"),it.str("collectionName"),it.str("artworkUrl600").ifEmpty { it.str("artworkUrl100") },it.str("artistName"),it.str("collectionId"))
    }.distinctBy { it.feed }
}
internal fun duration(s:String):Int = runCatching {
    s.trim().split(':').fold(0.0) { total,v -> total*60+v.toDouble() }.toInt().coerceIn(0,2000000)
}.getOrDefault(0)

internal fun clean(s:String):String = Html.fromHtml(s,Html.FROM_HTML_MODE_COMPACT).toString().trim()

private fun date(s:String):String {
    if(s.isBlank()) return ""
    runCatching { return Instant.parse(s).toString() }
    for(pattern in listOf("EEE, dd MMM yyyy HH:mm:ss Z","dd MMM yyyy HH:mm:ss Z","yyyy-MM-dd'T'HH:mm:ssXXX","yyyy-MM-dd")) {
        val d=runCatching { SimpleDateFormat(pattern,Locale.US).parse(s) }.getOrNull()
        if(d!=null) return d.toInstant().toString()
    }
    return ""
}

internal fun parseFeed(source:Show,bytes:ByteArray):Show {
    val x=Xml.newPullParser()
    x.setInput(bytes.inputStream(),null)
    val items=mutableListOf<Map<String,String>>()
    val channel=mutableMapOf<String,String>()
    var entry:MutableMap<String,String>?=null
    val stack=mutableListOf<String>()
    val text=StringBuilder()
    var root=false
    while(x.eventType!=XmlPullParser.END_DOCUMENT && items.size<250) {
        when(x.eventType) {
            XmlPullParser.DOCDECL -> error("El RSS contiene una declaración no admitida.")
            XmlPullParser.START_TAG -> {
                val name=x.name.lowercase()
                val parent=stack.lastOrNull()
                stack.add(name)
                if(name=="channel" || name=="feed") root=true
                if(name=="item" || name=="entry") entry=mutableMapOf()
                val fields=entry ?: channel
                fun attr(k:String)=x.getAttributeValue(null,k).orEmpty().trim()
                if(name=="enclosure" || name=="link" && attr("rel")=="enclosure" ||
                    name=="content" && attr("type").startsWith("audio/")) {
                    val url=attr("url").ifEmpty { attr("href") }
                    if(http(url)) {
                        fields["audio"]=url
                        fields["mime"]=attr("type").substringBefore(';')
                    }
                }
                if(name=="image" || name=="thumbnail") {
                    val url=attr("href").ifEmpty { attr("url") }
                    if(http(url)) fields["art"]=url
                }
                if(parent in listOf("channel","feed","item","entry","image","author")) text.clear()
            }
            XmlPullParser.TEXT -> if(text.length<16000) text.append(x.text)
            XmlPullParser.END_TAG -> {
                val name=stack.removeAt(stack.lastIndex)
                val parent=stack.lastOrNull()
                val value=text.toString().trim()
                val fields=entry ?: channel
                if(value.isNotEmpty()) {
                    if(parent in listOf("item","entry","channel","feed")) fields.putIfAbsent(name,value.take(12000))
                    if(name=="url" && parent=="image" && http(value)) fields.putIfAbsent("art",value)
                    if(name=="logo" && http(value)) fields.putIfAbsent("art",value)
                    if(name=="name" && parent=="author") fields.putIfAbsent("author",value)
                }
                if(name=="item" || name=="entry") {
                    if("audio" in fields) items.add(fields)
                    entry=null
                }
            }
        }
        x.next()
    }
    require(root) { "No se encontró un RSS o Atom válido." }
    val show=source.copy(title=channel["title"]?.take(300) ?: source.title,art=channel["art"] ?: source.art,author=channel["author"]?.take(300) ?: source.author)
    return show.copy(episodes=items.map { m ->
        val audio=m.getValue("audio")
        val id=(m["guid"] ?: m["id"] ?: audio).take(2048)
        Ep(episodeKey(show.feed,id),m["title"]?.take(300) ?: "Episodio",show.title,audio,id,m["art"] ?: show.art,
            date(m["pubdate"] ?: m["published"] ?: m["updated"] ?: ""),m["mime"].orEmpty(),
            duration(m["duration"].orEmpty()),m["encoded"] ?: m["description"] ?: m["summary"] ?: m["content"] ?: "")
    }.distinctBy { it.key })
}

internal fun importOther(text:String, library:Library, name:String):Library {
    if(text.trimStart().startsWith("<")) {
        val x=Xml.newPullParser()
        x.setInput(text.reader())
        val shows=mutableListOf<Show>()
        while(x.eventType!=XmlPullParser.END_DOCUMENT) {
            if(x.eventType==XmlPullParser.START_TAG && x.name=="outline") {
                val feed=x.getAttributeValue(null,"xmlUrl").orEmpty()
                if(http(feed)) shows.add(Show(feed,x.getAttributeValue(null,"title") ?: x.getAttributeValue(null,"text") ?: feed))
            }
            x.next()
        }
        require(shows.isNotEmpty()) { "El OPML no incluye podcasts." }
        val all=(library.shows+shows).distinctBy { it.feed }
        require(all.size<=150) { "Se superaría el límite de 150 suscripciones." }
        return library.copy(shows=all)
    }
    val known=library.shows.flatMap { it.episodes }.associateBy { it.audio }
    var title=""
    val items=mutableListOf<Ep>()
    for(line in text.lines().map { it.trim() }) {
        if(line.startsWith("#EXTINF")) title=line.substringAfter(',')
        if(http(line)) {
            items.add(known[line] ?: Ep(line,title.ifBlank { line.substringAfterLast('/') },"Playlist importada",line))
            title=""
        }
    }
    require(items.isNotEmpty()) { "El M3U no contiene audios por HTTP o HTTPS." }
    return library.copy(lists=library.lists+Playlist(name.ifBlank { "Importada" }).add(items))
}
