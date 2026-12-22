import Toybox.Media;
import Toybox.Communications;
import Toybox.Lang;
import Toybox.Test;

(:test)
function reorderedPlaylist(logger as Test.Logger) as Boolean {
    var lists = [{ "ids" => ["b", "c", "a"] }];
    var selected = resolveEpisode(lists, { "id" => "a", "list" => 0, "index" => 0 }, "a");
    return selected != null && selected["index"] == 2;
}

(:test)
function advancedPlayback(logger as Test.Logger) as Boolean {
    var lists = [{ "ids" => ["b", "a"] }];
    var selected = resolveEpisode(lists, { "id" => "a", "list" => 0, "index" => 1 }, "b");
    return selected != null && selected["index"] == 0;
}

(:test)
function removedEpisode(logger as Test.Logger) as Boolean {
    var args = { "list" => 0, "index" => 1 };
    var lists = [{ "ids" => ["x"] }];
    return resolveEpisode(lists, args, "gone") == null &&
        resolveEpisode(lists, args, null) == null && resolveEpisode([], args, null) == null &&
        resolveEpisode(lists, null, null) == null && resolveEpisode([{}], args, null) == null;
}

(:test)
function previousVersion(logger as Test.Logger) as Boolean {
    var lists = [{ "ids" => ["first", "last"] }];
    var selected = resolveEpisode(lists, { "list" => 0, "index" => 1 }, null);
    return selected != null && selected["id"].equals("last") &&
        resolveEpisode(lists, { "list" => -1, "index" => 0 }, null) == null;
}

(:test)
function mediaRetryPolicy(logger as Test.Logger) as Boolean {
    return !transientAudioError(Communications.UNABLE_TO_PROCESS_MEDIA) &&
        !transientAudioError(404) && transientAudioError(503) &&
        transientAudioError(Communications.NETWORK_REQUEST_TIMED_OUT);
}

(:test)
function protectSameAudio(logger as Test.Logger) as Boolean {
    return !separateAudio("original", "original") && separateAudio("original", "replacement");
}

(:test)
function emptyPlayback(logger as Test.Logger) as Boolean {
    var playback = new PodcastPlayback([], 0);
    return playback.getContentIterator() == null;
}

(:test)
function unavailableSession(logger as Test.Logger) as Boolean {
    var stale = new PodcastPlayback(["missing"], 1);
    var invalid = new PodcastPlayback([null], 0);
    return stale.getContentIterator() == null && invalid.getContentIterator() == null;
}

(:test)
function libraryControl(logger as Test.Logger) as Boolean {
    var profile = new EpisodeIterator([], 0).getPlaybackProfile();
    if (profile == null) { return false; }
    var controls = profile.playbackControls;
    if (controls == null || controls.size() != 8 || controls[0] != Media.PLAYBACK_CONTROL_VOLUME ||
        controls[7] != Media.PLAYBACK_CONTROL_SOURCE) { return false; }
    var button = controls[1];
    if (!(button instanceof PodcastLibraryButton)) { return false; }
    var icon = button.getImage(Media.BUTTON_IMAGE_ICON, Media.BUTTON_STATE_DEFAULT, false);
    var detail = button.getImage(Media.BUTTON_IMAGE_DETAIL, Media.BUTTON_STATE_DEFAULT, true);
    if (icon == null || detail == null || icon instanceof Number || detail instanceof Number) { return false; }
    return icon.getWidth() == 40 && icon.getHeight() == 40 &&
        detail.getWidth() == 64 && detail.getHeight() == 64;
}
