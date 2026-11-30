import Toybox.Application;
import Toybox.Communications;
import Toybox.Lang;
import Toybox.Media;
import Toybox.System;
import Toybox.WatchUi;

// Stable IDs are independent of the IDs allocated by the native media cache.
const EPISODES = [
    { :id => "long", :title => "Audio largo", :url => "https://www.soundhelix.com/examples/mp3/SoundHelix-Song-1.mp3" },
    { :id => "short", :title => "Audio corto", :url => "https://www.w3schools.com/html/horse.mp3" }
];

function savedEpisode(episodeId as String) as Dictionary or Null {
    return Storage.getValue("episode-" + episodeId) as Dictionary or Null;
}

function cachedReference(episodeId as String) as Media.ContentRef or Null {
    var saved = savedEpisode(episodeId);
    if (saved == null) {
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

class PodcastApp extends Application.AudioContentProviderApp {
    function initialize() {
        AudioContentProviderApp.initialize();
    }

    function getPlaybackConfigurationView() {
        var menu = new WatchUi.Menu2({ :title => "Podcast Prueba" });
        menu.addItem(new WatchUi.MenuItem("Sincronizar", "Descargar por Wi-Fi", :download, {}));
        for (var i = 0; i < EPISODES.size(); i += 1) {
            var episode = EPISODES[i];
            var saved = savedEpisode(episode[:id]);
            var detail = "Pendiente de descarga";
            if (cachedReference(episode[:id]) != null && saved != null) {
                detail = saved["complete"] ? "Escuchado · repetir" : "Listo · " + saved["position"] + " s";
            }
            menu.addItem(new WatchUi.MenuItem(episode[:title], detail, i, {}));
        }
        if (cachedReference("long") != null) {
            menu.addItem(new WatchUi.MenuItem("Probar inicio a 60 s", "Audio largo", :startAtMinute, {}));
        }
        return [menu, new PodcastMenuDelegate()];
    }

    function getSyncDelegate() as Communications.SyncDelegate or Null {
        return new PodcastSync();
    }

    function getContentDelegate(args as Application.PersistableType) as Media.ContentDelegate {
        var selection = args as Dictionary;
        return new PodcastPlayback(selection["index"], selection["start"]);
    }
}

class PodcastMenuDelegate extends WatchUi.Menu2InputDelegate {
    function initialize() {
        Menu2InputDelegate.initialize();
    }

    function onSelect(item as WatchUi.MenuItem) as Void {
        var id = item.getId();
        if (id == :download) {
            Communications.startSync();
        } else if (id == :startAtMinute) {
            Media.startPlayback({ "index" => 0, "start" => 60 });
        } else if (id instanceof Number && cachedReference(EPISODES[id][:id]) != null) {
            Media.startPlayback({ "index" => id, "start" => null });
        }
    }
}

class PodcastSync extends Communications.SyncDelegate {
    private var _index as Number = 0;
    private var _active as Boolean = false;

    function initialize() {
        SyncDelegate.initialize();
    }

    function isSyncNeeded() as Boolean {
        return true;
    }

    function onStartSync() as Void {
        _active = true;
        downloadNext();
    }

    function onStopSync() as Void {
        _active = false;
        Communications.cancelAllRequests();
        Communications.notifySyncComplete(null);
    }

    private function downloadNext() as Void {
        while (_index < EPISODES.size() && cachedReference(EPISODES[_index][:id]) != null) {
            _index += 1;
        }
        if (_index == EPISODES.size()) {
            _active = false;
            Communications.notifySyncProgress(100);
            Communications.notifySyncComplete(null);
            return;
        }
        Communications.notifySyncProgress(100 * _index / EPISODES.size());
        Communications.makeWebRequest(EPISODES[_index][:url], null, {
            :method => Communications.HTTP_REQUEST_METHOD_GET,
            :responseType => Communications.HTTP_RESPONSE_CONTENT_TYPE_AUDIO,
            :mediaEncoding => Media.ENCODING_MP3
        }, method(:onDownloaded));
    }

    function onDownloaded(code as Number, data as Communications.ContentType or Null) as Void {
        if (!_active) {
            return;
        }
        if (code != 200 || !(data instanceof Media.ContentRef)) {
            _active = false;
            Communications.notifySyncComplete(EPISODES[_index][:title] + " · error " + code);
            return;
        }
        var id = EPISODES[_index][:id];
        var saved = savedEpisode(id);
        if (saved == null) {
            saved = { "position" => 0, "complete" => false };
        }
        saved["cacheId"] = data.getId();
        Storage.setValue("episode-" + id, saved);
        _index += 1;
        downloadNext();
    }
}

class PodcastPlayback extends Media.ContentDelegate {
    private var _index as Number;
    private var _start as Number or Null;

    function initialize(index as Number, start as Number or Null) {
        ContentDelegate.initialize();
        _index = index;
        _start = start;
    }

    function getContentIterator() as Media.ContentIterator or Null {
        return new EpisodeIterator(_index, _start);
    }

    function onSong(cacheId as Object, event as Media.SongEvent, position as Number or Media.PlaybackPosition) as Void {
        System.println("Podcast · evento " + event + " · posicion " + position);
        if (event != Media.SONG_EVENT_PAUSE && event != Media.SONG_EVENT_STOP &&
            event != Media.SONG_EVENT_COMPLETE && event != Media.SONG_EVENT_PLAYBACK_NOTIFY) {
            return;
        }
        for (var i = 0; i < EPISODES.size(); i += 1) {
            var id = EPISODES[i][:id];
            var saved = savedEpisode(id);
            if (saved != null && cacheId.equals(saved["cacheId"])) {
                // A delayed stop after a completion must not clear the completed state.
                if (event == Media.SONG_EVENT_COMPLETE) {
                    saved["complete"] = true;
                    saved["position"] = 0;
                } else if (position > 0) {
                    if (saved["complete"] && event == Media.SONG_EVENT_STOP) {
                        return;
                    }
                    saved["complete"] = false;
                    saved["position"] = position;
                }
                Storage.setValue("episode-" + id, saved);
                return;
            }
        }
    }
}

class EpisodeIterator extends Media.ContentIterator {
    private var _index as Number;
    private var _initialIndex as Number;
    private var _start as Number or Null;

    function initialize(index as Number, start as Number or Null) {
        ContentIterator.initialize();
        _index = index;
        _initialIndex = index;
        _start = start;
    }

    function get() as Media.Content or Null {
        return episodeAt(_index);
    }

    function peekNext() as Media.Content or Null {
        return episodeAt(_index + 1);
    }

    function peekPrevious() as Media.Content or Null {
        return episodeAt(_index - 1);
    }

    function next() as Media.Content or Null {
        _index += 1;
        return get();
    }

    function previous() as Media.Content or Null {
        _index -= 1;
        return get();
    }

    function getPlaybackProfile() as Media.PlaybackProfile or Null {
        var profile = new Media.PlaybackProfile();
        profile.requirePlaybackNotification = true;
        profile.playbackNotificationThreshold = 10;
        return profile;
    }

    private function episodeAt(index as Number) as Media.Content or Null {
        if (index < 0 || index >= EPISODES.size()) {
            return null;
        }
        var episode = EPISODES[index];
        var ref = cachedReference(episode[:id]);
        var saved = savedEpisode(episode[:id]);
        if (ref == null || saved == null) {
            return null;
        }
        var metadata = new Media.ContentMetadata();
        metadata.title = episode[:title];
        metadata.artist = "Podcast Prueba";
        var position = index == _initialIndex && _start != null ? _start : saved["position"];
        return new Media.ActiveContent(ref, metadata, position);
    }
}
