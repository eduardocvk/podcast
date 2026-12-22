import Toybox.Application;
import Toybox.Background;
import Toybox.System;
import Toybox.Communications;
import Toybox.Graphics;
import Toybox.Lang;
import Toybox.Media;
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

// Enumerate once per menu. A media database in transition must not prevent
// opening Settings or the download report.
function audioCache() as Dictionary {
    var cache = {};
    try {
        var refs = Media.getContentRefIter({ :contentType => Media.CONTENT_TYPE_AUDIO });
        var ref = refs.next();
        while (ref != null) {
            var key = ref.getId();
            if (cache.hasKey(key)) { return { :unavailable => true }; }
            cache[key] = ref;
            ref = refs.next();
        }
    } catch (error) { return { :unavailable => true }; }
    return cache;
}

function cacheLookup(cache as Dictionary, id as String) as Media.ContentRef or Null {
    var saved = savedEpisode(id);
    if (saved == null || saved["cacheId"] == null) { return null; }
    return cache[saved["cacheId"]] as Media.ContentRef or Null;
}

function cachedReference(id as String) as Media.ContentRef or Null {
    return cacheLookup(audioCache(), id);
}

function showArtwork(id as String or Null) as Void {
    try {
        var image = id == null ? null : Storage.getValue("art-" + id);
        if (image instanceof WatchUi.BitmapResource || image instanceof Graphics.BitmapReference) { Media.setAlbumArt(image); }
        else { Media.setAlbumArt(null); }
    } catch (error) { /* Artwork is optional. */ }
}

// Garmin can restore the parameters of an earlier playback session after
// a sync. Resolve a stable episode id, never blindly reuse the old offset.
function resolveEpisode(lists as Array, args as Object or Null, last as Object or Null) as Dictionary or Null {
    if (!(args instanceof Dictionary)) { return null; }
    var wanted = last instanceof String ? last : args["id"];
    if (wanted instanceof String) {
        for (var n = 0; n < lists.size(); n += 1) {
            var row = lists[n];
            if (!(row instanceof Dictionary) || !(row["ids"] instanceof Array)) { continue; }
            var found = row["ids"].indexOf(wanted);
            if (found >= 0) { return { "list" => n, "index" => found, "id" => wanted }; }
        }
        return null;
    }
    var list = args["list"];
    var index = args["index"];
    if (!(list instanceof Number) || list < 0 || list >= lists.size() ||
        !(index instanceof Number) || index < 0 || !(lists[list] instanceof Dictionary)) { return null; }
    var ids = lists[list]["ids"];
    if (!(ids instanceof Array) || index >= ids.size() || !(ids[index] instanceof String)) { return null; }
    return { "list" => list, "index" => index, "id" => ids[index] };
}

function beginLink() as Void {
    Storage.deleteValue("watch-key");
    Storage.deleteValue("pair-code");
    Storage.deleteValue("pair-expires");
    Storage.deleteValue("watch-progress");
    Storage.deleteValue("watch-progress-link");
    startPodcastSync();
}

(:background)
function autoEnabled() as Boolean {
    return Storage.getValue("auto-sync") != false;
}

(:background)
function autoDue() as Boolean {
    if (!autoEnabled() || Storage.getValue("watch-key") == null || Storage.getValue("pair-code") != null) { return false; }
    var last = Storage.getValue("last-attempt");
    var now = Time.now().value();
    return !(last instanceof Number) || last > now || now - last >= 3600;
}

(:background)
class ChargeCheck extends System.ServiceDelegate {
    function initialize() { ServiceDelegate.initialize(); }
    function onTemporalEvent() as Void {
        if (System.getSystemStats().charging && autoDue()) {
            try {
                Communications.startSync();
            } catch (error) {
                Storage.setValue("sync-summary", "Wi-Fi no disponible");
            }
        }
        Background.exit(null);
    }
}

function scheduleCheck() as Void {
    try {
        if (autoEnabled()) {
            if (Background.getTemporalEventRegisteredTime() == null) {
                Background.registerForTemporalEvent(new Time.Duration(900));
            }
        } else { Background.deleteTemporalEvent(); }
    } catch (error) { Storage.setValue("sync-summary", "Sin temporizador"); }
}

function startPodcastSync() as Void {
    Storage.setValue("manual-sync", Time.now().value());
    Storage.deleteValue("pair-error");
    try {
        Communications.startSync2({ :message => "Total Podcast · Correr" });
    } catch (error) {
        Storage.deleteValue("manual-sync");
        Storage.setValue("pair-error", "No se pudo iniciar Wi-Fi");
        WatchUi.pushView(new WatchUi.Confirmation("Revisa el Wi-Fi"), new WatchUi.ConfirmationDelegate(), WatchUi.SLIDE_UP);
    }
}

(:background)
class PodcastApp extends Application.AudioContentProviderApp {
    function initialize() { AudioContentProviderApp.initialize(); }

    function getServiceDelegate() { return [new ChargeCheck()]; }

    function getPlaybackConfigurationView() {
        scheduleCheck();
        return [getPlaylistsMenu(), new PlaylistMenuDelegate()];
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
            menu.addItem(new WatchUi.MenuItem("Auto al cargar", autoEnabled() ? "Activada" : "Desactivada", :automatic, {}));
            var summary = Storage.getValue("sync-summary");
            menu.addItem(new WatchUi.MenuItem("Descargas", summary instanceof String ? summary : "Sin registro", :downloads, {}));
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
        var lists = storedArray("watch-lists");
        var selection = resolveEpisode(lists, args, Storage.getValue("last-episode-id"));
        var cache = audioCache();
        if (selection == null || cacheLookup(cache, selection["id"]) == null) {
            selection = resumeSelection(cache);
        }
        if (selection == null) {
            showArtwork(null);
            return new PodcastPlayback([], 0);
        }
        showArtwork(selection["id"]);
        return new PodcastPlayback(lists[selection["list"]]["ids"], selection["index"]);
    }
}

function resumeSelection(cache as Dictionary) as Dictionary or Null {
    var lists = storedArray("watch-lists");
    var lastId = Storage.getValue("last-episode-id");
    var fallback = null;
    for (var listIndex = 0; listIndex < lists.size(); listIndex += 1) {
        if (!(lists[listIndex] instanceof Dictionary) || !(lists[listIndex]["ids"] instanceof Array)) { continue; }
        var ids = lists[listIndex]["ids"] as Array;
        for (var index = 0; index < ids.size(); index += 1) {
            if (!(ids[index] instanceof String) || cacheLookup(cache, ids[index]) == null) { continue; }
            var selection = { "list" => listIndex, "index" => index, "id" => ids[index] };
            if (lastId instanceof String && lastId.equals(ids[index])) { return selection; }
            if (fallback == null) { fallback = selection; }
        }
    }
    return fallback;
}

function getPlaylistsMenu() as WatchUi.Menu2 {
    var menu = new WatchUi.Menu2({ :title => "Playlists" });
    var cache = audioCache();
    var selection = resumeSelection(cache);
    if (cache.hasKey(:unavailable)) { menu.addItem(new WatchUi.MenuItem("Audio no disponible", "Consulta Ajustes", :info, {})); }
    if (selection != null) {
        var episode = savedEpisode(selection["id"]);
        menu.addItem(new WatchUi.MenuItem("Continuar", episode == null ? null : episode["title"], :resume, {}));
    }

    var lists = storedArray("watch-lists");
    if (lists.size() == 0) {
        menu.addItem(new WatchUi.MenuItem("Sin listas", "Primero sincroniza", :empty, {}));
    }
    for (var index = 0; index < lists.size(); index += 1) {
        var list = lists[index];
        if (!(list instanceof Dictionary) || !(list["ids"] instanceof Array)) { continue; }
        var ids = list["ids"] as Array;
        var ready = 0;
        for (var itemIndex = 0; itemIndex < ids.size(); itemIndex += 1) {
            if (ids[itemIndex] instanceof String && cacheLookup(cache, ids[itemIndex]) != null) { ready += 1; }
        }
        menu.addItem(new WatchUi.MenuItem(list["name"], ready + "/" + ids.size() + " descargados", index, {}));
    }
    menu.addItem(new WatchUi.MenuItem("Ajustes", "Sincronizar o vincular", :settings, {}));
    return menu;
}

class PodcastMenuDelegate extends WatchUi.Menu2InputDelegate {
    function initialize() { Menu2InputDelegate.initialize(); }

    function onSelect(item as WatchUi.MenuItem) as Void {
        var id = item.getId();
        if (id == :sync) {
            startPodcastSync();
        } else if (id == :automatic) {
            Storage.setValue("auto-sync", !autoEnabled());
            scheduleCheck();
            item.setSubLabel(autoEnabled() ? "Activada" : "Desactivada");
            WatchUi.requestUpdate();
        } else if (id == :downloads) {
            var menu = new WatchUi.Menu2({ :title => "Descargas" });
            var summary = Storage.getValue("sync-summary");
            var stamp = Storage.getValue("last-attempt");
            var when = "Sin intentos";
            if (stamp instanceof Number) {
                var info = Time.Gregorian.info(new Time.Moment(stamp), Time.FORMAT_SHORT);
                when = info.day + "/" + info.month + " · " + info.hour + ":" + info.min.format("%02d");
            }
            menu.addItem(new WatchUi.MenuItem(summary instanceof String ? summary : "Sin registro", when, :info, {}));
            var titles = storedArray("sync-titles");
            for (var i = 0; i < titles.size(); i += 1) {
                var status = Storage.getValue("sync-item-" + i);
                menu.addItem(new WatchUi.MenuItem((i+1) + "/" + titles.size() + " " + titles[i],
                    status instanceof String ? status : "Pendiente", :info, {}));
            }
            WatchUi.pushView(menu, new PodcastMenuDelegate(), WatchUi.SLIDE_LEFT);
        } else if (id == :relink) {
            WatchUi.pushView(new WatchUi.Confirmation("¿Generar otro código?"), new RelinkDelegate(), WatchUi.SLIDE_UP);
        } else if (id == :playlists) {
            WatchUi.pushView(getPlaylistsMenu(), new PlaylistMenuDelegate(), WatchUi.SLIDE_LEFT);
        }
    }
}

class PlaylistMenuDelegate extends WatchUi.Menu2InputDelegate {
    function initialize() { Menu2InputDelegate.initialize(); }

    function onSelect(item as WatchUi.MenuItem) as Void {
        var id = item.getId();
        if (id == :resume) {
            var selection = resumeSelection(audioCache());
            if (selection != null) {
                Storage.setValue("last-episode-id", selection["id"]);
                Media.startPlayback(selection);
            }
            return;
        }
        if (id == :settings) {
            var app = Application.getApp() as PodcastApp;
            WatchUi.pushView(app.getSettingsMenu(), new PodcastMenuDelegate(), WatchUi.SLIDE_LEFT);
            return;
        }
        if (id instanceof Number) {
            var lists = storedArray("watch-lists");
            if (id < 0 || id >= lists.size()) { return; }
            var list = lists[id];
            if (!(list instanceof Dictionary) || !(list["ids"] instanceof Array)) { return; }
            var cache = audioCache();
            var ids = list["ids"] as Array;
            var menu = new WatchUi.Menu2({ :title => list["name"] });
            for (var index = 0; index < ids.size(); index += 1) {
                var saved = savedEpisode(ids[index]);
                if (saved != null) {
                    var status = "Pendiente de descarga";
                    if (cacheLookup(cache, ids[index]) != null) {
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
        if (index instanceof Number && index >= 0 && index < _ids.size() && cachedReference(_ids[index]) != null) {
            Storage.setValue("last-episode-id", _ids[index]);
            Media.startPlayback({ "list" => _list, "index" => index, "id" => _ids[index] });
        }
    }
}

function separateAudio(oldId as Object, newId as Object) as Boolean {
    return !oldId.equals(newId);
}

function transientAudioError(code as Number) as Boolean {
    return code == Communications.NETWORK_REQUEST_TIMED_OUT ||
        code == Communications.REQUEST_CONNECTION_DROPPED ||
        code == 408 || code == 500 || code == 502 || code == 503 || code == 504;
}

class PodcastSync extends Communications.SyncDelegate {
    private var _receivedBytes as Number = 0;
    private var _expectedBytes as Number or Null;
    private var _retriedAudio as Boolean = false;
    private var _replacing as Media.ContentRef or Null;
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

    private var _percent as Number = -1;
    private var _newCount as Number = 0;

    function isSyncNeeded() as Boolean {
        var manual = Storage.getValue("manual-sync");
        var now = Time.now().value();
        if (manual instanceof Number && now >= manual && now - manual < 300) { return true; }
        return System.getSystemStats().charging && autoDue();
    }

    private function recordItem(status as String) as Void {
        if (_index < _episodes.size()) { Storage.setValue("sync-item-" + _index, status); }
    }

    function onStartSync() as Void {
        Storage.deleteValue("manual-sync");
        Storage.setValue("last-attempt", Time.now().value());
        Storage.setValue("sync-summary", "Consultando listas");
        Storage.deleteValue("sync-titles");
        _newCount = 0;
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
        Storage.setValue("sync-summary", "Cancelada · " + _index + "/" + _episodes.size());
        Communications.cancelAllRequests();
        Communications.notifySyncComplete(null);
    }

    private function finish(error as String or Null) as Void {
        _active = false;
        if (error == null) {
            Storage.setValue("sync-summary", _index + "/" + _episodes.size() + " · " + _newCount + " nuevos");
        } else {
            Storage.setValue("sync-summary", error);
            if (_index < _episodes.size()) {
                var previous = Storage.getValue("sync-item-" + _index);
                recordItem((previous instanceof String ? previous + " · " : "") + error);
            }
        }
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
        var titles = [];
        for (var t = 0; t < _episodes.size(); t += 1) {
            titles.add(_episodes[t]["title"]);
            Storage.deleteValue("sync-item-" + t);
        }
        Storage.setValue("sync-titles", titles);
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
        var cache = audioCache();
        if (cache.hasKey(:unavailable)) { return; }
        var retained = [];
        for (var index = 0; index < known.size(); index += 1) {
            var id = known[index];
            if (keepIds.indexOf(id) != -1) { retained.add(id); continue; }
            try {
                var ref = cacheLookup(cache, id);
                if (ref != null) { Media.deleteCachedItem(ref); }
                Storage.deleteValue("episode-" + id);
                Storage.deleteValue("art-" + id);
            } catch (error) { retained.add(id); }
        }
        Storage.setValue("watch-cache-ids", retained);
    }

    private function downloadNext() as Void {
        _replacing = null;
        var cache = audioCache();
        if (cache.hasKey(:unavailable)) { finish("Biblioteca de audio ocupada"); return; }
        while (_index < _episodes.size()) {
            var id = _episodes[_index]["id"];
            var saved = savedEpisode(id);
            var ref = cacheLookup(cache, id);
            if (ref == null) { break; }
            // Keep the old audio until the new reference has been opened and saved.
            if (saved == null || saved["downloadVersion"] != 1) {
                _replacing = ref;
                break;
            }
            try {
                Media.getCachedContentObj(ref).getMetadata();
            } catch (error) {
                _replacing = ref;
                recordItem("Renovando audio");
                break;
            }
            recordItem("Ya disponible");
            saveDownloaded(_episodes[_index], null);
            _index += 1;
        }
        if (_index == _episodes.size()) {
            _artIndex = 0;
            downloadArtwork();
            return;
        }
        _retriedAudio = false;
        requestAudio();
    }

    private function requestAudio() as Void {
        var episode = _episodes[_index];
        var fileFormat = episode["format"];
        var encoding = Media.ENCODING_MP3;
        if (fileFormat.equals("m4a")) { encoding = Media.ENCODING_M4A; }
        else if (fileFormat.equals("wav")) { encoding = Media.ENCODING_WAV; }
        Communications.notifySyncProgress(5 + (90 * _index / _episodes.size()));
        _percent = -1;
        Storage.setValue("sync-summary", "Audio " + (_index+1) + "/" + _episodes.size());
        recordItem(_retriedAudio ? "Reintentando" : "Iniciando");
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
        if (total == null && (bytes / 5242880) > (_receivedBytes / 5242880)) {
            recordItem((bytes / 1048576) + " MB");
        }
        _receivedBytes = bytes;
        if (total != null && total > 0) {
            _expectedBytes = total;
            var fraction = bytes.toFloat() / total;
            if (fraction > 1.0) { fraction = 1.0; }
            var percent = (fraction * 100).toNumber();
            if (percent >= _percent + 5 || (percent == 100 && _percent != 100)) {
                _percent = percent;
                recordItem((_retriedAudio ? "Reintento · " : "") + percent + "% · " + (bytes / 1048576) + " MB");
            }
            Communications.notifySyncProgress(5 + (90 * (_index + fraction) / _episodes.size()).toNumber());
        }
    }

    private function discardNew(ref as Media.ContentRef) as Void {
        if (_replacing == null || separateAudio(_replacing.getId(), ref.getId())) {
            Media.deleteCachedItem(ref);
        }
    }

    function onDownloaded(code as Number, body as Communications.ContentType or Null) as Void {
        if (!_active) { return; }
        if (code != 200 || !(body instanceof Media.ContentRef)) {
            if (code == Communications.UNABLE_TO_PROCESS_MEDIA) {
                finish("Audio ilegible " + (_index + 1) + " · " + code);
                return;
            }
            var retryable = transientAudioError(code);
            if (retryable && !_retriedAudio) {
                _retriedAudio = true;
                requestAudio();
            } else {
                finish("Error de audio " + (_index + 1) + " · " + code);
            }
            return;
        }
        if (_expectedBytes != null && _receivedBytes < _expectedBytes) {
            try { discardNew(body); } catch (error) {
                finish("No se pudo retirar el audio incompleto " + (_index + 1));
                return;
            }
            if (!_retriedAudio) {
                _retriedAudio = true;
                requestAudio();
            } else {
                finish("Descarga incompleta · audio " + (_index + 1));
            }
            return;
        }
        try {
            Media.getCachedContentObj(body).getMetadata();
        } catch (error) {
            try { discardNew(body); } catch (failure) {}
            finish("El reloj no pudo abrir el audio " + (_index + 1));
            return;
        }
        saveDownloaded(_episodes[_index], body);
        if (_replacing != null) {
            try {
                if (separateAudio(_replacing.getId(), body.getId())) { Media.deleteCachedItem(_replacing); }
            } catch (error) { /* A busy old reference must not interrupt playback. */ }
            _replacing = null;
        }
        _newCount += 1;
        recordItem((_retriedAudio ? "Listo tras reintento" : "Descargado") + (_receivedBytes > 0 ? " · " + (_receivedBytes / 1048576) + " MB" : ""));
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

    function getContentIterator() as Media.ContentIterator or Null {
        if (_ids.size() == 0) { return null; }
        var iterator = new EpisodeIterator(_ids, _index);
        // Garmin can restore a session just as its audio cache changes.
        if (!iterator.prepare()) { return null; }
        return iterator;
    }

    function onSong(cacheId as Object, event as Media.SongEvent, position as Number or Media.PlaybackPosition) as Void {
        if (event != Media.SONG_EVENT_PAUSE && event != Media.SONG_EVENT_STOP &&
            event != Media.SONG_EVENT_COMPLETE && event != Media.SONG_EVENT_PLAYBACK_NOTIFY) { return; }
        for (var index = 0; index < _ids.size(); index += 1) {
            var id = _ids[index];
            var saved = savedEpisode(id);
            if (saved == null || !cacheId.equals(saved["cacheId"])) { continue; }
            if (index != _index) { showArtwork(id); _index = index; }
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

// Keep Garmin's library action, distinct from its mandatory source selector.
class PodcastLibraryButton extends Media.SystemButton {
    function initialize() {
        SystemButton.initialize(Media.PLAYBACK_CONTROL_LIBRARY, null);
    }

    function getImage(image as Media.ButtonImage, state as Media.ButtonState, highlighted as Boolean) as Graphics.BitmapType or Graphics.ColorType or Null {
        var id = image == Media.BUTTON_IMAGE_DETAIL ? Rez.Drawables.LibraryDetail : Rez.Drawables.LibraryIcon;
        return WatchUi.loadResource(id) as Graphics.BitmapType;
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

    private var _initial as Media.Content or Null;

    function prepare() as Boolean {
        _initial = episodeAt(_index);
        return _initial != null;
    }

    function get() as Media.Content or Null {
        if (_initial != null) {
            var content = _initial;
            _initial = null;
            return content;
        }
        return episodeAt(_index);
    }
    function peekNext() as Media.Content or Null { return episodeAt(_index + 1); }
    function peekPrevious() as Media.Content or Null { return episodeAt(_index - 1); }

    function next() as Media.Content or Null {
        if (_index < _ids.size() - 1) { _initial = null; _index += 1; return get(); }
        return null;
    }

    function previous() as Media.Content or Null {
        if (_index > 0) { _initial = null; _index -= 1; return get(); }
        return null;
    }

    function getPlaybackProfile() as Media.PlaybackProfile or Null {
        var profile = new Media.PlaybackProfile();
        profile.playbackControls = [
            Media.PLAYBACK_CONTROL_VOLUME,
            new PodcastLibraryButton(),
            Media.PLAYBACK_CONTROL_PLAYBACK,
            Media.PLAYBACK_CONTROL_SKIP_BACKWARD,
            Media.PLAYBACK_CONTROL_SKIP_FORWARD,
            Media.PLAYBACK_CONTROL_PREVIOUS,
            Media.PLAYBACK_CONTROL_NEXT,
            Media.PLAYBACK_CONTROL_SOURCE
        ];
        profile.requirePlaybackNotification = true;
        profile.playbackNotificationThreshold = 10;
        return profile;
    }

    private function episodeAt(index as Number) as Media.Content or Null {
        if (index < 0 || index >= _ids.size()) { return null; }
        var id = _ids[index];
        if (!(id instanceof String)) { return null; }
        var ref = cachedReference(id);
        var saved = savedEpisode(id);
        if (ref == null || saved == null) { return null; }
        try {
            var content = Media.getCachedContentObj(ref);
            var metadata = content.getMetadata();
            metadata.title = saved["title"];
            metadata.artist = saved["podcast"];
            if (!saved["complete"] && saved["position"] instanceof Number && saved["position"] > 0) {
                try {
                    return new Media.ActiveContent(ref, metadata, saved["position"]);
                } catch (seekError) {
                    // A replacement file may reject the previous offset. Start at zero.
                    System.println("Total Podcast: posicion no disponible");
                }
            }
            content.setMetadata(metadata);
            return content;
        } catch (error) { return null; }
    }
}

