import Toybox.Application;
import Toybox.Communications;
import Toybox.Graphics;
import Toybox.Lang;
import Toybox.Media;
import Toybox.System;
import Toybox.Time;
import Toybox.WatchUi;

const SYNC_URL = "https://odbvjlvjgudvjklnnaym.supabase.co/functions/v1/podcast-watch-sync";

function storedArray(key as String) as Array {
    var value = Storage.getValue(key);
    return value instanceof Array ? value : [];
}

function savedEpisode(id as String) as Dictionary or Null {
    return Storage.getValue("episode-" + id) as Dictionary or Null;
}

function storedProgress() as Dictionary {
    var value = Storage.getValue("watch-progress");
    return value instanceof Dictionary ? value : {};
}

function progressLink() as String {
    var value = Storage.getValue("watch-progress-link");
    return value instanceof String ? value : "";
}

function visiblePairCode() as String or Null {
    var code = Storage.getValue("pair-code");
    var expiry = Storage.getValue("pair-expires");
    if (!(code instanceof String) || code.length() != 10 ||
        (!(expiry instanceof Number) && !(expiry instanceof Long)) || expiry <= Time.now().value()) {
        return null;
    }
    return code.substring(0, 5) + " " + code.substring(5, 10);
}

function cachedReference(id as String) as Media.ContentRef or Null {
    var saved = savedEpisode(id);
    if (saved == null || saved["cacheId"] == null) {
        return null;
    }
    var refs = Media.getContentRefIter({ :contentType => Media.CONTENT_TYPE_AUDIO });
    var ref = refs.next();
    while (ref != null) {
        if (ref.getId().equals(saved["cacheId"])) {
            return ref;
        }
        ref = refs.next();
    }
    return null;
}

function beginLink() as Void {
    Storage.deleteValue("watch-key");
    Storage.deleteValue("pair-code");
    Storage.deleteValue("pair-expires");
    Storage.deleteValue("watch-progress");
    Storage.deleteValue("watch-progress-link");
    startPodcastSync();
}

function startPodcastSync() as Void {
    Storage.deleteValue("pair-error");
    try {
        Communications.startSync();
    } catch (error) {
        Storage.setValue("pair-error", "No se pudo iniciar Wi-Fi");
        WatchUi.pushView(new WatchUi.Confirmation("Revisa el Wi-Fi"), new WatchUi.ConfirmationDelegate(), WatchUi.SLIDE_UP);
    }
}

class PodcastApp extends Application.AudioContentProviderApp {
    function initialize() { AudioContentProviderApp.initialize(); }

    function getPlaybackConfigurationView() {
        if (Storage.getValue("open-options") == true || resumeSelection() == null) {
            Storage.deleteValue("open-options");
            return [getSettingsMenu(), new PodcastMenuDelegate()];
        }
        return [new PodcastHome(), new PodcastHomeDelegate()];
    }

    function getSettingsMenu() as WatchUi.Menu2 {
        var menu = new WatchUi.Menu2({ :title => "Total Podcast" });
        var key = Storage.getValue("watch-key");
        var code = Storage.getValue("pair-code");
        var error = Storage.getValue("pair-error");
        var shown = visiblePairCode();
        if (shown != null) {
            menu.addItem(new WatchUi.MenuItem(shown, "Código para la web", :info, {}));
            menu.addItem(new WatchUi.MenuItem("Sincronizar", "Tras introducir el código", :sync, {}));
            menu.addItem(new WatchUi.MenuItem("Nuevo código", null, :relink, {}));
        } else if (key == null) {
            menu.addItem(new WatchUi.MenuItem("Vincular con la web", error instanceof String ? error : "Generar un código", :sync, {}));
        } else if (code instanceof String) {
            menu.addItem(new WatchUi.MenuItem("Nuevo código", "El anterior ha caducado", :relink, {}));
        } else {
            menu.addItem(new WatchUi.MenuItem("Sincronizar", "Actualizar por Wi-Fi", :sync, {}));
        }

        var lists = storedArray("watch-lists");
        menu.addItem(new WatchUi.MenuItem("Playlists", lists.size() == 0 ? "Sin listas descargadas" : lists.size() + " listas", :playlists, {}));
        if (key != null && code == null) {
            menu.addItem(new WatchUi.MenuItem("Volver a vincular", null, :relink, {}));
        }
        return menu;
    }

    function getSyncDelegate() as Communications.SyncDelegate or Null { return new PodcastSync(); }

    function getContentDelegate(args as Application.PersistableType) as Media.ContentDelegate {
        var selection = args as Dictionary;
        var list = storedArray("watch-lists")[selection["list"]];
        var image = Storage.getValue("art-" + list["ids"][selection["index"]]);
        if (image instanceof WatchUi.BitmapResource || image instanceof Graphics.BitmapReference) { Media.setAlbumArt(image); }
        else { Media.setAlbumArt(null); }
        return new PodcastPlayback(list["ids"], selection["index"]);
    }
}

// Garmin owns the actual media player. This screen resumes the last downloaded
// episode and keeps library and synchronisation behind the options menu.
function resumeSelection() as Dictionary or Null {
    var lists = storedArray("watch-lists");
    var lastId = Storage.getValue("last-episode-id");
    var fallback = null;
    for (var listIndex = 0; listIndex < lists.size(); listIndex += 1) {
        var ids = lists[listIndex]["ids"] as Array;
        for (var index = 0; index < ids.size(); index += 1) {
            if (savedEpisode(ids[index]) == null || cachedReference(ids[index]) == null) { continue; }
            var selection = { "list" => listIndex, "index" => index, "id" => ids[index] };
            if (lastId instanceof String && lastId.equals(ids[index])) { return selection; }
            if (fallback == null) { fallback = selection; }
        }
    }
    return fallback;
}

function shortLabel(value as String, limit as Number) as String {
    return value.length() > limit ? value.substring(0, limit - 1) + "…" : value;
}

class PodcastHome extends WatchUi.View {
    function initialize() { View.initialize(); }
    function onShow() as Void {
        var selection = resumeSelection();
        if (selection != null) {
            Storage.setValue("open-options", true);
            Storage.setValue("last-episode-id", selection["id"]);
            Media.startPlayback({ "list" => selection["list"], "index" => selection["index"] });
        }
    }
    function onUpdate(dc as Graphics.Dc) as Void {
        var w = dc.getWidth();
        var h = dc.getHeight();
        dc.setColor(0x0C2529, 0x0C2529); dc.clear();
        dc.setColor(0x76C8AE, Graphics.COLOR_TRANSPARENT);
        dc.drawText(w / 2, h * 9 / 100, Graphics.FONT_SMALL, "TOTAL PODCAST", Graphics.TEXT_JUSTIFY_CENTER);
        dc.setColor(0x1C5754, Graphics.COLOR_TRANSPARENT); dc.fillCircle(w / 2, h * 34 / 100, w * 15 / 100);
        dc.setColor(0xC4F1DF, Graphics.COLOR_TRANSPARENT);
        dc.drawText(w / 2, h * 28 / 100, Graphics.FONT_LARGE, "♫", Graphics.TEXT_JUSTIFY_CENTER);
        var selection = resumeSelection();
        var title = "Sin episodios";
        var subtitle = "Sincroniza para empezar";
        if (selection != null) {
            var episode = savedEpisode(selection["id"]);
            if (episode != null) {
                title = shortLabel(episode["title"], 26);
                subtitle = shortLabel(episode["podcast"], 29);
            }
        }
        dc.setColor(Graphics.COLOR_WHITE, Graphics.COLOR_TRANSPARENT);
        dc.drawText(w / 2, h * 53 / 100, Graphics.FONT_SMALL, title, Graphics.TEXT_JUSTIFY_CENTER);
        dc.setColor(0xA7C9C0, Graphics.COLOR_TRANSPARENT);
        dc.drawText(w / 2, h * 61 / 100, Graphics.FONT_TINY, subtitle, Graphics.TEXT_JUSTIFY_CENTER);
        dc.setColor(0x80D4B8, Graphics.COLOR_TRANSPARENT);
        dc.drawText(w / 2, h * 72 / 100, Graphics.FONT_SMALL, selection == null ? "START  ·  Opciones" : "START  ·  Reproducir", Graphics.TEXT_JUSTIFY_CENTER);
        dc.setColor(0xA7C9C0, Graphics.COLOR_TRANSPARENT);
        dc.drawText(w / 2, h * 81 / 100, Graphics.FONT_TINY, "MENU  ·  Listas y ajustes", Graphics.TEXT_JUSTIFY_CENTER);
    }
}

class PodcastHomeDelegate extends WatchUi.BehaviorDelegate {
    function initialize() { BehaviorDelegate.initialize(); }
    function onSelect() as Boolean {
        var selection = resumeSelection();
        if (selection == null) { return onMenu(); }
        Storage.setValue("last-episode-id", selection["id"]);
        Media.startPlayback({ "list" => selection["list"], "index" => selection["index"] });
        return true;
    }
    function onMenu() as Boolean {
        var app = Application.getApp() as PodcastApp;
        WatchUi.pushView(app.getSettingsMenu(), new PodcastMenuDelegate(), WatchUi.SLIDE_LEFT);
        return true;
    }
    function onNextPage() as Boolean { return onMenu(); }
    function onTap(event as WatchUi.ClickEvent) as Boolean {
        var point = event.getCoordinates();
        if (point[1] > System.getDeviceSettings().screenHeight * 79 / 100) { return onMenu(); }
        return onSelect();
    }
}

class PodcastMenuDelegate extends WatchUi.Menu2InputDelegate {
    function initialize() { Menu2InputDelegate.initialize(); }

    function onSelect(item as WatchUi.MenuItem) as Void {
        var id = item.getId();
        if (id == :sync) {
            startPodcastSync();
        } else if (id == :relink) {
            WatchUi.pushView(new WatchUi.Confirmation("¿Generar otro código?"), new RelinkDelegate(), WatchUi.SLIDE_UP);
        } else if (id == :playlists) {
            var lists = storedArray("watch-lists");
            var menu = new WatchUi.Menu2({ :title => "Playlists" });
            if (lists.size() == 0) { menu.addItem(new WatchUi.MenuItem("Sin listas", "Primero sincroniza", :empty, {})); }
            for (var index = 0; index < lists.size(); index += 1) {
                var list = lists[index];
                var ids = list["ids"] as Array;
                var ready = 0;
                for (var itemIndex = 0; itemIndex < ids.size(); itemIndex += 1) {
                    if (cachedReference(ids[itemIndex]) != null) { ready += 1; }
                }
                menu.addItem(new WatchUi.MenuItem(list["name"], ready + "/" + ids.size() + " descargados", index, {}));
            }
            WatchUi.pushView(menu, new PlaylistMenuDelegate(), WatchUi.SLIDE_LEFT);
        }
    }
}

class PlaylistMenuDelegate extends WatchUi.Menu2InputDelegate {
    function initialize() { Menu2InputDelegate.initialize(); }

    function onSelect(item as WatchUi.MenuItem) as Void {
        var id = item.getId();
        if (id instanceof Number) {
            var list = storedArray("watch-lists")[id];
            var ids = list["ids"] as Array;
            var menu = new WatchUi.Menu2({ :title => list["name"] });
            for (var index = 0; index < ids.size(); index += 1) {
                var saved = savedEpisode(ids[index]);
                if (saved != null) {
                    var status = "Pendiente de descarga";
                    if (cachedReference(ids[index]) != null) {
                        status = saved["complete"] ? "Escuchado · repetir" : "Descargado";
                        if (!saved["complete"] && saved["position"] > 0) {
                            status = "Retomar en " + saved["position"] + " s";
                        }
                    }
                    menu.addItem(new WatchUi.MenuItem(saved["title"], status, index, {}));
                }
            }
            WatchUi.pushView(menu, new EpisodeMenuDelegate(id, ids), WatchUi.SLIDE_LEFT);
        }
    }
}

class RelinkDelegate extends WatchUi.ConfirmationDelegate {
    function initialize() { ConfirmationDelegate.initialize(); }

    function onResponse(response as WatchUi.Confirm) as Boolean {
        if (response == WatchUi.CONFIRM_YES) { beginLink(); }
        return true;
    }
}

class EpisodeMenuDelegate extends WatchUi.Menu2InputDelegate {
    private var _list as Number;
    private var _ids as Array;

    function initialize(list as Number, ids as Array) {
        Menu2InputDelegate.initialize();
        _list = list;
        _ids = ids;
    }

    function onSelect(item as WatchUi.MenuItem) as Void {
        var index = item.getId();
        if (index instanceof Number && cachedReference(_ids[index]) != null) {
            Storage.setValue("last-episode-id", _ids[index]);
            Media.startPlayback({ "list" => _list, "index" => index });
        }
    }
}

class PodcastSync extends Communications.SyncDelegate {
    private var _receivedBytes as Number = 0;
    private var _expectedBytes as Number or Null;
    private var _key as String or Null;
    private var _index as Number = 0;
    private var _active as Boolean = false;
    private var _episodes as Array = [];
    private var _lists as Array = [];
    private var _targetIds as Array = [];
    private var _revision as String = "empty";
    private var _samples as Array = ["long", "short"];
    private var _progress as Dictionary = {};
    private var _submitted as Dictionary = {};
    private var _progressLink as String = "";
    private var _artIndex as Number = 0;

    function initialize() { SyncDelegate.initialize(); }

    function isSyncNeeded() as Boolean { return true; }

    function onStartSync() as Void {
        _active = true;
        _index = 0;
        _targetIds = [];
        _progress = {};
        _key = Storage.getValue("watch-key") as String or Null;
        Communications.notifySyncProgress(0);
        if (_key == null) {
            jsonRequest("?action=pair", Communications.HTTP_REQUEST_METHOD_POST, method(:onPair), { "device" => "fr970" });
        } else {
            _submitted = storedProgress();
            _progressLink = progressLink();
            jsonRequest("?action=progress", Communications.HTTP_REQUEST_METHOD_POST, method(:onSelection),
                { "link" => _progressLink, "events" => _submitted });
        }
    }

    function onStopSync() as Void {
        _active = false;
        Communications.cancelAllRequests();
        Communications.notifySyncComplete(null);
    }

    private function finish(error as String or Null) as Void {
        _active = false;
        if (_key == null && error != null) { Storage.setValue("pair-error", error); }
        if (error == null) { Communications.notifySyncProgress(100); }
        Communications.notifySyncComplete(error);
    }

    private function jsonRequest(query as String, verb as Communications.HttpRequestMethod, callback as Method, params as Dictionary or Null) as Void {
        var headers = { "Content-Type" => Communications.REQUEST_CONTENT_TYPE_JSON };
        if (_key != null) { headers["X-Podcast-Key"] = _key; }
        try {
            Communications.makeWebRequest(SYNC_URL + query, params, {
                :method => verb, :headers => headers, :responseType => Communications.HTTP_RESPONSE_CONTENT_TYPE_JSON
            }, callback);
        } catch (error) {
            finish("No se pudo iniciar la conexión");
        }
    }

    function onPair(code as Number, body as Communications.ContentType or Null) as Void {
        if (!_active) { return; }
        if (code != 200 || !(body instanceof Dictionary) || !(body["key"] instanceof String) ||
            !(body["code"] instanceof String) || body["code"].length() != 10) {
            finish("No se pudo generar el código · " + code);
            return;
        }
        Storage.setValue("pair-code", body["code"]);
        Storage.setValue("pair-expires", Time.now().value() + 900);
        Storage.setValue("watch-key", body["key"]);
        Storage.deleteValue("pair-error");
        var pairedCode = body["code"] as String;
        showPairCode(pairedCode.substring(0, 5) + " " + pairedCode.substring(5, 10));
    }

    private function showPairCode(code as String) as Void {
        _active = false;
        // Pairing is incomplete until the code is submitted on the web.
        Communications.notifySyncComplete("Código: " + code);
    }

    function onSelection(code as Number, body as Communications.ContentType or Null) as Void {
        if (!_active) { return; }
        if (code == 401) {
            Storage.deleteValue("watch-key");
            Storage.deleteValue("pair-code");
            Storage.deleteValue("pair-expires");
            finish("Vuelve a vincular con la web");
            return;
        }
        if (code != 200 || !(body instanceof Dictionary)) {
            finish("No se pudo consultar la selección · " + code);
            return;
        }
        if (body["paired"] != true) {
            var pendingCode = visiblePairCode();
            if (pendingCode != null) { showPairCode(pendingCode); }
            else {
                _key = null;
                jsonRequest("?action=pair", Communications.HTTP_REQUEST_METHOD_POST, method(:onPair), { "device" => "fr970" });
            }
            return;
        }
        Storage.deleteValue("pair-code");
        Storage.deleteValue("pair-expires");
        applyProgress(body);
        _episodes = body["episodes"] as Array;
        _lists = body["lists"] as Array;
        _revision = body["revision"] as String;
        for (var index = 0; index < _episodes.size(); index += 1) {
            _targetIds.add(_episodes[index]["id"]);
        }
        // Free abandoned partial downloads while keeping the previous playable selection.
        var keepIds = _targetIds.slice(0, null);
        var oldLists = storedArray("watch-lists");
        for (var index = 0; index < oldLists.size(); index += 1) {
            var ids = oldLists[index]["ids"] as Array;
            for (var i = 0; i < ids.size(); i += 1) { keepIds.add(ids[i]); }
        }
        pruneCache(keepIds);
        downloadNext();
    }

    private function applyProgress(body as Dictionary) as Void {
        var link = body["link"];
        var accepted = body["accepted"];
        var incoming = body["progress"];
        if (!(link instanceof String) || !(accepted instanceof Array) || !(incoming instanceof Dictionary)) { return; }
        var pending = storedProgress();
        if (!link.equals(_progressLink)) {
            pending = {};
            Storage.setValue("watch-progress-link", link);
        } else {
            for (var index = 0; index < accepted.size(); index += 1) {
                var id = accepted[index];
                var sent = _submitted[id];
                var live = pending[id];
                if (sent != null && live != null && sent["at"] == live["at"] &&
                    sent["position"] == live["position"] && sent["complete"] == live["complete"]) {
                    pending.remove(id);
                }
            }
        }
        Storage.setValue("watch-progress", pending);
        _progress = incoming;
    }

    private function pruneCache(keepIds as Array) as Void {
        var known = storedArray("watch-cache-ids");
        var retained = [];
        for (var index = 0; index < known.size(); index += 1) {
            var id = known[index];
            if (keepIds.indexOf(id) != -1) { retained.add(id); continue; }
            try {
                var ref = cachedReference(id);
                if (ref != null) { Media.deleteCachedItem(ref); }
                Storage.deleteValue("episode-" + id);
                Storage.deleteValue("art-" + id);
            } catch (error) { retained.add(id); }
        }
        Storage.setValue("watch-cache-ids", retained);
    }

    private function downloadNext() as Void {
        while (_index < _episodes.size()) {
            var id = _episodes[_index]["id"];
            var saved = savedEpisode(id);
            var ref = cachedReference(id);
            if (ref == null) { break; }
            // Replace cached copies from older versions once, keeping the listening bookmark.
            if (saved == null || saved["downloadVersion"] != 1) {
                try { Media.deleteCachedItem(ref); } catch (error) {
                    finish("No se pudo renovar el audio " + (_index + 1));
                    return;
                }
                break;
            }
            saveDownloaded(_episodes[_index], null);
            _index += 1;
        }
        if (_index == _episodes.size()) {
            _artIndex = 0;
            downloadArtwork();
            return;
        }
        var episode = _episodes[_index];
        var fileFormat = episode["format"];
        var encoding = Media.ENCODING_MP3;
        if (fileFormat.equals("m4a")) { encoding = Media.ENCODING_M4A; }
        else if (fileFormat.equals("wav")) { encoding = Media.ENCODING_WAV; }
        Communications.notifySyncProgress(5 + (90 * _index / _episodes.size()));
        _receivedBytes = 0;
        _expectedBytes = null;
        try {
            Communications.makeWebRequest(episode["url"], null, {
                :method => Communications.HTTP_REQUEST_METHOD_GET,
                :responseType => Communications.HTTP_RESPONSE_CONTENT_TYPE_AUDIO,
                :mediaEncoding => encoding,
                :fileDownloadProgressCallback => method(:onAudioProgress)
            }, method(:onDownloaded));
        } catch (error) { finish("No se pudo iniciar el audio"); }
    }

    private function downloadArtwork() as Void {
        if (!_active) { return; }
        while (_artIndex < _episodes.size()) {
            var episode = _episodes[_artIndex];
            var id = episode["id"] as String;
            var url = episode["artwork"];
            var saved = savedEpisode(id);
            if (url instanceof String && url.length() > 0 && (saved == null || saved["artUrl"] != url || Storage.getValue("art-" + id) == null)) {
                try {
                    if (saved != null && saved["artUrl"] != url) { Storage.deleteValue("art-" + id); }
                    Communications.makeImageRequest(url, null, { :maxWidth => 96, :maxHeight => 96 }, method(:onArtwork));
                    return;
                } catch (error) { }
            }
            _artIndex += 1;
        }
            Storage.setValue("watch-lists", _lists);
            var known = storedArray("watch-cache-ids");
            for (var index = 0; index < _samples.size(); index += 1) {
                if (savedEpisode(_samples[index]) != null && known.indexOf(_samples[index]) == -1) { known.add(_samples[index]); }
            }
            Storage.setValue("watch-cache-ids", known);
            pruneCache(_targetIds);
            Communications.notifySyncProgress(99);
            jsonRequest("?action=watch&revision=" + _revision, Communications.HTTP_REQUEST_METHOD_POST, method(:onAcknowledged), null);
    }

    function onArtwork(code as Number, image as WatchUi.BitmapResource or Graphics.BitmapReference or Null) as Void {
        if (!_active) { return; }
        var episode = _episodes[_artIndex];
        var id = episode["id"] as String;
        if (code == 200 && image != null) {
            try {
                Storage.setValue("art-" + id, image);
                var saved = savedEpisode(id);
                if (saved != null) { saved["artUrl"] = episode["artwork"]; Storage.setValue("episode-" + id, saved); }
            } catch (error) { }
        }
        _artIndex += 1;
        downloadArtwork();
    }

    private function saveDownloaded(episode as Dictionary, ref as Media.ContentRef or Null) as Void {
        var id = episode["id"] as String;
        var saved = savedEpisode(id);
        if (saved == null) { saved = { "position" => 0, "complete" => false }; }
        saved["title"] = episode["title"];
        saved["podcast"] = episode["podcast"];
        if (!(episode["artwork"] instanceof String)) {
            Storage.deleteValue("art-" + id);
            saved.remove("artUrl");
        }
        var listening = _progress[id];
        if (listening instanceof Dictionary && !storedProgress().hasKey(id)) {
            saved["position"] = listening["position"];
            saved["complete"] = listening["complete"];
        }
        if (ref != null) {
            saved["cacheId"] = ref.getId();
            saved["downloadVersion"] = 1;
        }
        var known = storedArray("watch-cache-ids");
        if (known.indexOf(id) == -1) {
            known.add(id);
            Storage.setValue("watch-cache-ids", known);
        }
        Storage.setValue("episode-" + id, saved);
    }

    function onAudioProgress(bytes as Number, total as Number or Null) as Void {
        if (!_active) { return; }
        _receivedBytes = bytes;
        if (total != null && total > 0) {
            _expectedBytes = total;
            var fraction = bytes.toFloat() / total;
            if (fraction > 1.0) { fraction = 1.0; }
            Communications.notifySyncProgress(5 + (90 * (_index + fraction) / _episodes.size()).toNumber());
        }
    }

    function onDownloaded(code as Number, body as Communications.ContentType or Null) as Void {
        if (!_active) { return; }
        if (code != 200 || !(body instanceof Media.ContentRef)) {
            finish("Error de audio " + (_index + 1) + " · " + code);
            return;
        }
        if (_expectedBytes != null && _receivedBytes < _expectedBytes) {
            try { Media.deleteCachedItem(body); } catch (error) {}
            finish("Descarga incompleta · audio " + (_index + 1));
            return;
        }
        try {
            Media.getCachedContentObj(body);
        } catch (error) {
            try { Media.deleteCachedItem(body); } catch (failure) {}
            finish("El reloj no pudo abrir el audio " + (_index + 1));
            return;
        }
        saveDownloaded(_episodes[_index], body);
        _index += 1;
        downloadNext();
    }

    function onAcknowledged(code as Number, body as Communications.ContentType or Null) as Void {
        if (!_active) { return; }
        if (code == 409) { finish("Hay otra selección pendiente"); }
        else if (code != 200) { finish("Audio listo. Vuelve a sincronizar"); }
        else { finish(null); }
    }
}

class PodcastPlayback extends Media.ContentDelegate {
    private var _ids as Array;
    private var _index as Number;

    function initialize(ids as Array, index as Number) {
        ContentDelegate.initialize();
        _ids = ids;
        _index = index;
    }

    function getContentIterator() as Media.ContentIterator or Null { return new EpisodeIterator(_ids, _index); }

    function onSong(cacheId as Object, event as Media.SongEvent, position as Number or Media.PlaybackPosition) as Void {
        if (event != Media.SONG_EVENT_PAUSE && event != Media.SONG_EVENT_STOP &&
            event != Media.SONG_EVENT_COMPLETE && event != Media.SONG_EVENT_PLAYBACK_NOTIFY) { return; }
        for (var index = 0; index < _ids.size(); index += 1) {
            var id = _ids[index];
            var saved = savedEpisode(id);
            if (saved == null || !cacheId.equals(saved["cacheId"])) { continue; }
            var image = Storage.getValue("art-" + id);
            if (image instanceof WatchUi.BitmapResource || image instanceof Graphics.BitmapReference) { Media.setAlbumArt(image); }
            else { Media.setAlbumArt(null); }
            Storage.setValue("last-episode-id", id);
            if (event == Media.SONG_EVENT_COMPLETE) {
                saved["complete"] = true;
                saved["position"] = 0;
            } else if (position > 0) {
                // A late stop notification cannot undo a completed episode.
                if (saved["complete"] && event == Media.SONG_EVENT_STOP) { return; }
                saved["complete"] = false;
                saved["position"] = position;
            } else { return; }
            Storage.setValue("episode-" + id, saved);
            if (progressLink().length() > 0) {
                var pending = storedProgress();
                if (!pending.hasKey(id) && pending.size() >= 24) {
                    var ids = pending.keys();
                    var oldest = ids[0];
                    for (var pendingIndex = 1; pendingIndex < ids.size(); pendingIndex += 1) {
                        if (pending[ids[pendingIndex]]["at"] < pending[oldest]["at"]) { oldest = ids[pendingIndex]; }
                    }
                    pending.remove(oldest);
                }
                pending[id] = { "position" => saved["position"], "complete" => saved["complete"], "at" => Time.now().value() };
                Storage.setValue("watch-progress", pending);
            }
            return;
        }
    }
}

class EpisodeIterator extends Media.ContentIterator {
    private var _ids as Array;
    private var _index as Number;

    function initialize(ids as Array, index as Number) {
        ContentIterator.initialize();
        _ids = ids;
        _index = index;
    }

    function get() as Media.Content or Null { return episodeAt(_index); }
    function peekNext() as Media.Content or Null { return episodeAt(_index + 1); }
    function peekPrevious() as Media.Content or Null { return episodeAt(_index - 1); }

    function next() as Media.Content or Null {
        if (_index < _ids.size() - 1) { _index += 1; return get(); }
        return null;
    }

    function previous() as Media.Content or Null {
        if (_index > 0) { _index -= 1; return get(); }
        return null;
    }

    function getPlaybackProfile() as Media.PlaybackProfile or Null {
        var profile = new Media.PlaybackProfile();
        profile.requirePlaybackNotification = true;
        profile.playbackNotificationThreshold = 10;
        return profile;
    }

    private function episodeAt(index as Number) as Media.Content or Null {
        if (index < 0 || index >= _ids.size()) { return null; }
        var id = _ids[index];
        var ref = cachedReference(id);
        var saved = savedEpisode(id);
        if (ref == null || saved == null) { return null; }
        try {
            var content = Media.getCachedContentObj(ref);
            var metadata = content.getMetadata();
            metadata.title = saved["title"];
            metadata.artist = saved["podcast"];
            if (!saved["complete"] && saved["position"] > 0) {
                return new Media.ActiveContent(ref, metadata, saved["position"]);
            }
            content.setMetadata(metadata);
            return content;
        } catch (error) { return null; }
    }
}

