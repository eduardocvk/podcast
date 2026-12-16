package com.eduardocvk.podcast;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Insets;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.webkit.JavascriptInterface;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.FrameLayout;
import android.widget.Toast;
import android.window.OnBackInvokedCallback;
import android.window.OnBackInvokedDispatcher;
import java.io.ByteArrayInputStream;
import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.Collections;

public final class MainActivity extends Activity {
    private static final String APP_HOST = "podcast.local";
    private static final int ALLOW_FLOATING = 25;
    private static final int PICK_LIBRARY = 21;
    private static final int EXPORT_LIBRARY = 22;
    private static final int PICK_AUDIO = 23;
    private static final int PICK_AUDIO_FOLDER = 24;
    private static final int MAX_FEED_BYTES = 30 * 1024 * 1024;
    private WebView web;
    private EpisodeDownloads downloads;
    private ValueCallback<Uri[]> pendingFiles;
    private String pendingExport;
    private String pendingAudioList;
    private String pendingWidgetPlaylist, pendingWidgetEpisode;
    private boolean pendingNews, pendingPlayer;
    private final SharedPreferences.OnSharedPreferenceChangeListener newsUpdates = (preferences, key) -> {
        if (DailyNews.PENDING.equals(key) && preferences.contains(key) && this.pageReady) {
            web.evaluateJavascript("window.podcastImportDailyNews?.()", null);
        }
    };
    private boolean pageReady;
    private boolean readingAudio;
    private boolean detailsOpen;
    private OnBackInvokedCallback podcastBack;

    @Override public void onCreate(Bundle saved) {
        super.onCreate(saved);
        if (saved != null) pendingAudioList = saved.getString("pendingAudioList");
        pendingWidgetPlaylist = getIntent().getStringExtra("widget_playlist");
        pendingWidgetEpisode = getIntent().getStringExtra("widget_episode");
        pendingNews = DailyNews.OPEN.equals(getIntent().getAction());
        pendingPlayer = PlayerWidget.OPEN.equals(getIntent().getAction());
        web = new WebView(this);
        downloads = EpisodeDownloads.get(this);
        web.setBackgroundColor(Color.rgb(238, 244, 243));
        web.getSettings().setJavaScriptEnabled(true);
        web.getSettings().setDomStorageEnabled(true);
        // The user starts the queue. Subsequent episodes can start without another tap.
        web.getSettings().setMediaPlaybackRequiresUserGesture(false);
        web.getSettings().setAllowFileAccess(false);
        web.getSettings().setAllowContentAccess(false);
        web.addJavascriptInterface(new LibraryFiles(), "PodcastFiles");
        web.addJavascriptInterface(downloads, "PodcastDownloads");
        web.addJavascriptInterface(PlayerFactory.bridge(this), "PodcastPlayback");
        web.addJavascriptInterface(new BluetoothSettings(), "PodcastBluetooth");
        web.addJavascriptInterface(new WidgetBridge(this), "PodcastWidgets");
        web.addJavascriptInterface(new LibraryNavigation(), "PodcastNavigation");
        web.addJavascriptInterface(new NewsSettings(), "PodcastNews");
        DailyNews.prefs(this).registerOnSharedPreferenceChangeListener(newsUpdates);
        web.setWebViewClient(new LocalClient());
        web.setWebChromeClient(new FileChooser());
        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(Color.rgb(17, 45, 54));
        root.addView(web, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        if (Build.VERSION.SDK_INT >= 30) {
            getWindow().setDecorFitsSystemWindows(false);
            int safeEdges = WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout();
            root.setOnApplyWindowInsetsListener((view, insets) -> {
                Insets system = insets.getInsets(safeEdges);
                view.setPadding(system.left, system.top, system.right, system.bottom);
                return new WindowInsets.Builder(insets).setInsets(safeEdges, Insets.NONE).build();
            });
            WindowInsetsController controller = getWindow().getInsetsController();
            if (controller != null) {
                controller.setSystemBarsAppearance(0, WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
                        | WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS);
            }
        }
        setContentView(root);
        root.requestApplyInsets();
        if ("com.eduardocvk.podcast.TRANSFER".equals(getIntent().getAction())) {
            confirmTransfer();
            return;
        }
        if (saved == null || web.restoreState(saved) == null) web.loadUrl("https://" + APP_HOST + "/index.html");
    }

    private void confirmTransfer() {
        if (!SharedEpisodes.NATIVE.equals(getCallingPackage()) || SharedEpisodes.endpoint(this) == null) {
            finish();
            return;
        }
        new android.app.AlertDialog.Builder(this).setTitle("Exportar a Total Podcast Native")
            .setMessage("Se compartirán la biblioteca, los códigos privados de sincronización y Garmin, los ajustes, las estadísticas y los audios descargados con Native en este móvil. Los originales se conservan.")
            .setNegativeButton("Cancelar", (dialog, which) -> finish())
            .setOnCancelListener(dialog -> finish())
            .setPositiveButton("Exportar", (dialog, which) -> {
                web.setWebViewClient(new WebViewClient() {
                    @Override public void onPageFinished(WebView view, String url) {
                        if (!"https://podcast.local/transfer".equals(url)) { finish(); return; }
                        String js = "(()=>{const read=k=>localStorage.getItem(k);return {" +
                                "library:read('podcast-library-v1'),history:read('podcast-listening-v1')," +
                                "sync:read('eduardocvk-podcast-library-sync-v1'),owner:read('eduardocvk-podcast-watch-owner-v1')," +
                                "theme:read('podcast-theme'),order:read('podcast-library-order-v1')," +
                                "destination:read('podcast-download-playlist-v1'),rules:read('podcast-smart-v1')," +
                                "rate:read('podcast-speed-v1'),rates:read('podcast-rates-v1')}})()";
                        view.evaluateJavascript(js, value -> new Thread(() -> exportNative(value)).start());
                    }
                    @Override public WebResourceResponse shouldInterceptRequest(WebView view, WebResourceRequest request) {
                        return new WebResourceResponse("text/html","UTF-8",new ByteArrayInputStream(
                            "<!doctype html><meta charset=utf-8>Preparando la copia…".getBytes(StandardCharsets.UTF_8)));
                    }
                });
                web.loadUrl("https://podcast.local/transfer");
            }).show();
    }

    private void exportNative(String value) {
        try {
            org.json.JSONObject data = new org.json.JSONObject(value);
            if (data.isNull("library") && data.isNull("sync") && data.isNull("owner")) throw new IOException();
            SharedPreferences daily = DailyNews.prefs(this);
            data.put("daily", daily.getBoolean("enabled",false)).put("minutes",daily.getInt("minutes",480))
                .put("widget",new WidgetBridge(this).selectedPlaylist())
                .put("bluetooth",new org.json.JSONArray(BluetoothPlayback.selected(this)))
                .put("floating",new org.json.JSONObject(getSharedPreferences("floating-player",0).getAll()))
                .put("statistics",new org.json.JSONArray(ListeningLog.get(this).read()))
                .put("journal",new org.json.JSONArray(new PlaybackBridge(this).progress()))
                .put("downloads",new org.json.JSONArray(downloads.localList()));
            byte[] payload = data.toString().getBytes(StandardCharsets.UTF_8);
            runOnUiThread(() -> {
                if (!isFinishing() && !isDestroyed()) {
                    setResult(RESULT_OK,new Intent().putExtra("ticket",SharedEpisodes.authorize(payload)));
                    finish();
                }
            });
        } catch (Exception failed) {
            runOnUiThread(() -> { setResult(RESULT_FIRST_USER); finish(); });
        }
    }

    @Override protected void onSaveInstanceState(Bundle state) {
        state.putString("pendingAudioList", pendingAudioList);
        web.saveState(state);
        super.onSaveInstanceState(state);
    }

    @Override public void onBackPressed() {
        if (detailsOpen) backFromDetail();
        else if (web.canGoBack()) web.goBack();
        else super.onBackPressed();
    }

    private void backFromDetail() {
        web.evaluateJavascript("window.podcastBackFromDetail?.()", null);
    }

    private void updatePodcastBack(boolean active) {
        if (detailsOpen == active || isDestroyed()) return;
        detailsOpen = active;
        if (Build.VERSION.SDK_INT < 33) return;
        if (active) {
            podcastBack = this::backFromDetail;
            getOnBackInvokedDispatcher().registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_DEFAULT, podcastBack);
        } else {
            getOnBackInvokedDispatcher().unregisterOnBackInvokedCallback(podcastBack);
            podcastBack = null;
        }
    }

    @Override protected void onDestroy() {
        updatePodcastBack(false);
        if (pendingFiles != null) pendingFiles.onReceiveValue(null);
        web.removeJavascriptInterface("PodcastFiles");
        web.removeJavascriptInterface("PodcastDownloads");
        web.removeJavascriptInterface("PodcastPlayback");
        web.removeJavascriptInterface("PodcastWidgets");
        web.removeJavascriptInterface("PodcastNavigation");
        web.removeJavascriptInterface("PodcastNews");
        DailyNews.prefs(this).unregisterOnSharedPreferenceChangeListener(newsUpdates);
        ((ViewGroup) web.getParent()).removeView(web);
        web.destroy();
        super.onDestroy();
    }

    private void openFloating() {
        if (isFinishing() || isDestroyed()) return;
        if (android.provider.Settings.canDrawOverlays(this)) {
            PlaybackService.showFloating(this);
            return;
        }
        new android.app.AlertDialog.Builder(this)
                .setTitle("Minirreproductor flotante")
                .setMessage("Para ver la barra sobre Maps y otras aplicaciones, activa Mostrar sobre otras aplicaciones para "
                        + getString(R.string.app_name) + " y vuelve aquí. Puedes moverla arrastrando y cerrarla con la ×.")
                .setNegativeButton("Cancelar", null)
                .setPositiveButton("Abrir ajustes", (dialog, which) -> {
                    Intent settings = new Intent(android.provider.Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                            Uri.parse("package:" + getPackageName()));
                    try { startActivityForResult(settings, ALLOW_FLOATING); }
                    catch (ActivityNotFoundException | SecurityException unavailable) {
                        Toast.makeText(this, "No se puede abrir ese ajuste. Usa los controles de la notificación.", Toast.LENGTH_LONG).show();
                    }
                }).show();
    }

    private final class LibraryNavigation {
        @JavascriptInterface public void showQueue() {
            runOnUiThread(() -> startActivity(new Intent(MainActivity.this, WidgetPanelActivity.class)
                    .setAction(WidgetPanelActivity.QUEUE)));
        }
        @JavascriptInterface public void miniPlayer() { runOnUiThread(MainActivity.this::openFloating); }
        @JavascriptInterface public void setDetailOpen(boolean active) {
            runOnUiThread(() -> updatePodcastBack(active));
        }
    }

    private final class NewsSettings {
        @JavascriptInterface public boolean enabled() { return DailyNews.prefs(MainActivity.this).getBoolean("enabled", false); }
        @JavascriptInterface public int minutes() { return DailyNews.prefs(MainActivity.this).getInt("minutes", 480); }
        @JavascriptInterface public boolean notificationsAllowed() { return DailyNews.notificationsAllowed(MainActivity.this); }

        @JavascriptInterface public boolean save(boolean enabled, int minutes) {
            if (minutes < 0 || minutes >= 1440) return false;
            SharedPreferences prefs = DailyNews.prefs(MainActivity.this);
            boolean previousEnabled = enabled();
            int previousMinutes = minutes();
            if (!prefs.edit().putBoolean("enabled", enabled).putInt("minutes", minutes).commit()) return false;
            if (!DailyNews.schedule(MainActivity.this)) {
                prefs.edit().putBoolean("enabled", previousEnabled).putInt("minutes", previousMinutes).apply();
                return false;
            }
            if (enabled && Build.VERSION.SDK_INT >= 33 && checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                runOnUiThread(() -> requestPermissions(new String[]{android.Manifest.permission.POST_NOTIFICATIONS}, 25));
            }
            return true;
        }

        @JavascriptInterface public String pending() { return DailyNews.prefs(MainActivity.this).getString(DailyNews.PENDING, ""); }

        @JavascriptInterface public void acknowledge(String id) {
            runOnUiThread(() -> {
                try {
                    if (id.equals(new org.json.JSONObject(pending()).optString("id"))) {
                        DailyNews.prefs(MainActivity.this).edit().remove(DailyNews.PENDING).apply();
                    }
                } catch (org.json.JSONException ignored) { }
            });
        }
    }

    @Override public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(requestCode, permissions, results);
        if (requestCode == 25 && pageReady) web.evaluateJavascript("window.podcastNewsPermissionChanged?.()", null);
    }

    private final class BluetoothSettings {
        @android.webkit.JavascriptInterface public void open() {
            runOnUiThread(() -> startActivity(new Intent(MainActivity.this, BluetoothSettingsActivity.class)));
        }
    }

    private final class LocalClient extends WebViewClient {
        @Override public void onPageFinished(WebView view, String url) {
            super.onPageFinished(view, url);
            pageReady = true;
            openWidgetPlaylist();
            openNews();
        }
        @Override public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
            Uri uri = request.getUrl();
            return !APP_HOST.equals(uri.getHost()) || !"https".equals(uri.getScheme());
        }

        @Override public WebResourceResponse shouldInterceptRequest(WebView view, WebResourceRequest request) {
            Uri uri = request.getUrl();
            if (!APP_HOST.equals(uri.getHost())) return null;
            String path = uri.getPath();
            if ("/local-duration".equals(path)) {
                long duration = LocalAudio.duration(MainActivity.this, uri.getQueryParameter("url"));
                return new WebResourceResponse("text/plain", "UTF-8",
                        new ByteArrayInputStream(Long.toString(duration).getBytes(StandardCharsets.UTF_8)));
            }
            if ("/native-feed".equals(path)) return openFeed(uri.getQueryParameter("url"));
            if (path != null && path.startsWith("/offline-audio/")) return downloads.serve(path.substring("/offline-audio/".length()), request);
            String mime;
            if ("/index.html".equals(path)) mime = "text/html";
            else if ("/style.css".equals(path) || "/preferences.css".equals(path) || "/catalog.css".equals(path)) mime = "text/css";
            else if ("/app.js".equals(path) || "/library.js".equals(path) || "/watch-sync.js".equals(path) || "/player.js".equals(path) || "/native-player.js".equals(path) || "/downloads.js".equals(path) || "/browser-downloads.js".equals(path) || "/library-sync.js".equals(path) || "/daily-news.js".equals(path)) mime = "text/javascript";
            else return error(404, "Not found");
            try { return new WebResourceResponse(mime, "UTF-8", getAssets().open(path.substring(1))); }
            catch (IOException exception) { return error(404, "Not found"); }
        }
    }

    @Override protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        pendingWidgetPlaylist = intent.getStringExtra("widget_playlist");
        pendingWidgetEpisode = intent.getStringExtra("widget_episode");
        pendingNews = DailyNews.OPEN.equals(intent.getAction());
        pendingPlayer = PlayerWidget.OPEN.equals(intent.getAction());
        if (pageReady) { openWidgetPlaylist(); openNews(); }
    }

    private void openWidgetPlaylist() {
        if (pendingPlayer) {
            pendingPlayer = false;
            web.evaluateJavascript("window.podcastOpenPlayer?.()", null);
            return;
        }
        if (pendingWidgetPlaylist == null) return;
        String id = pendingWidgetPlaylist;
        String key = pendingWidgetEpisode;
        pendingWidgetEpisode = pendingWidgetPlaylist = null;
        web.evaluateJavascript("if(window.podcastOpenPlaylist)window.podcastOpenPlaylist(" + org.json.JSONObject.quote(id) + "," + org.json.JSONObject.quote(key == null ? "" : key) + ")", null);
    }

    private void openNews() {
        if (!pendingNews) return;
        pendingNews = false;
        web.evaluateJavascript("window.podcastOpenNews?.()", null);
    }

    static WebResourceResponse openFeed(String address) {
        HttpURLConnection connection = null;
        try {
            URL url = new URL(address);
            for (int redirects = 0; redirects <= 4; redirects++) {
                if (!"https".equals(url.getProtocol()) || url.getUserInfo() != null) return error(400, "HTTPS required");
                connection = (HttpURLConnection) url.openConnection();
                connection.setConnectTimeout(7500);
                connection.setReadTimeout(10000);
                connection.setInstanceFollowRedirects(false);
                connection.setRequestProperty("Accept", "application/rss+xml, application/atom+xml, application/xml, text/xml, */*");
                int status = connection.getResponseCode();
                if (status >= 300 && status < 400) {
                    String location = connection.getHeaderField("Location");
                    connection.disconnect();
                    if (location == null) return error(502, "Feed redirect error");
                    url = new URL(url, location);
                    continue;
                }
                if (status != 200 || connection.getContentLengthLong() > MAX_FEED_BYTES) {
                    connection.disconnect();
                    return error(502, "Feed unavailable");
                }
                HttpURLConnection active = connection;
                InputStream feed = new FilterInputStream(connection.getInputStream()) {
                    private int count;
                    private void add(int bytes) throws IOException {
                        if (bytes > 0 && (count += bytes) > MAX_FEED_BYTES) throw new IOException("Feed too large");
                    }
                    @Override public int read() throws IOException { int result = in.read(); add(result < 0 ? 0 : 1); return result; }
                    @Override public int read(byte[] buffer, int start, int length) throws IOException {
                        int result = in.read(buffer, start, length); add(result); return result;
                    }
                    @Override public void close() throws IOException { try { super.close(); } finally { active.disconnect(); } }
                };
                return new WebResourceResponse("application/xml", "UTF-8", feed);
            }
        } catch (Exception ignored) {
            if (connection != null) connection.disconnect();
        }
        return error(502, "Feed unavailable");
    }

    static WebResourceResponse error(int status, String label) {
        return new WebResourceResponse("text/plain", "UTF-8", status, label, Collections.emptyMap(),
                new ByteArrayInputStream(label.getBytes(StandardCharsets.UTF_8)));
    }

    private final class FileChooser extends WebChromeClient {
        @Override public boolean onShowFileChooser(WebView view, ValueCallback<Uri[]> callback, FileChooserParams params) {
            if (pendingFiles != null) pendingFiles.onReceiveValue(null);
            pendingFiles = callback;
            String[] accept = params.getAcceptTypes();
            String mime = accept.length == 1 && "application/json".equals(accept[0]) ? "application/json" : "*/*";
            Intent pick = new Intent(Intent.ACTION_OPEN_DOCUMENT).setType(mime).addCategory(Intent.CATEGORY_OPENABLE);
            try { startActivityForResult(pick, PICK_LIBRARY); }
            catch (ActivityNotFoundException exception) { pendingFiles = null; callback.onReceiveValue(null); }
            return true;
        }
    }

    private final class LibraryFiles {
        @JavascriptInterface public String pendingAudio() {
            return getPreferences(MODE_PRIVATE).getString("pendingAudio", "");
        }

        @JavascriptInterface public void acknowledgeAudio(String payload) {
            if (pendingAudio().equals(payload)) getPreferences(MODE_PRIVATE).edit().remove("pendingAudio").apply();
        }

        @JavascriptInterface public void pickAudio(String listId) {
            openAudioPicker(listId, false);
        }

        @JavascriptInterface public void pickAudioFolder(String listId) {
            openAudioPicker(listId, true);
        }

        @JavascriptInterface public boolean hasAudioFolder(String listId) {
            return listId != null && getPreferences(MODE_PRIVATE).contains("audio-folder:" + listId);
        }

        @JavascriptInterface public void refreshAudioFolder(String listId) {
            runOnUiThread(() -> {
                if (listId == null || pendingAudioList != null || readingAudio) return;
                String folder = getPreferences(MODE_PRIVATE).getString("audio-folder:" + listId, null);
                if (folder == null) return;
                readAudioSelection(listId, new Intent().setData(Uri.parse(folder)), true);
            });
        }

        private void openAudioPicker(String listId, boolean folder) {
            runOnUiThread(() -> {
                if (pendingAudioList != null || readingAudio || listId == null || listId.length() > 100) return;
                Intent pick = new Intent(folder ? Intent.ACTION_OPEN_DOCUMENT_TREE : Intent.ACTION_OPEN_DOCUMENT)
                        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
                if (!folder) pick.setType("audio/*").addCategory(Intent.CATEGORY_OPENABLE).putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
                try {
                    pendingAudioList = listId;
                    startActivityForResult(pick, folder ? PICK_AUDIO_FOLDER : PICK_AUDIO);
                } catch (ActivityNotFoundException exception) {
                    pendingAudioList = null;
                    tell("No hay un selector de archivos disponible.");
                }
            });
        }
        @JavascriptInterface public void exportLibrary(String data) {
            if (data == null || data.length() > 8_000_000) return;
            runOnUiThread(() -> {
                pendingExport = data;
                Intent save = new Intent(Intent.ACTION_CREATE_DOCUMENT).setType("application/json")
                        .addCategory(Intent.CATEGORY_OPENABLE).putExtra(Intent.EXTRA_TITLE, "biblioteca-podcast.json");
                try { startActivityForResult(save, EXPORT_LIBRARY); }
                catch (ActivityNotFoundException exception) { pendingExport = null; tell("No hay un gestor de archivos disponible."); }
            });
        }
    }

    @Override protected void onActivityResult(int request, int result, Intent intent) {
        super.onActivityResult(request, result, intent);
        if (request == ALLOW_FLOATING) {
            if (android.provider.Settings.canDrawOverlays(this)) PlaybackService.showFloating(this);
            else Toast.makeText(this, "Barra desactivada. Puedes usar los controles de la notificación.", Toast.LENGTH_LONG).show();
            return;
        }
        if (request == PICK_AUDIO || request == PICK_AUDIO_FOLDER) {
            String listId = pendingAudioList;
            pendingAudioList = null;
            if (result == RESULT_OK && listId != null && intent != null) {
                readAudioSelection(listId, intent, request == PICK_AUDIO_FOLDER);
            }
        }
        if (request == PICK_LIBRARY && pendingFiles != null) {
            ValueCallback<Uri[]> callback = pendingFiles;
            pendingFiles = null;
            callback.onReceiveValue(WebChromeClient.FileChooserParams.parseResult(result, intent));
        }
        if (request == EXPORT_LIBRARY) {
            String data = pendingExport;
            pendingExport = null;
            if (result == RESULT_OK && intent != null && intent.getData() != null && data != null) {
                Uri target = intent.getData();
                new Thread(() -> {
                    try (OutputStream stream = getContentResolver().openOutputStream(target)) {
                        if (stream == null) throw new IOException("Target is unavailable");
                        stream.write(data.getBytes(StandardCharsets.UTF_8));
                        runOnUiThread(() -> tell("Biblioteca exportada."));
                    } catch (IOException exception) {
                        runOnUiThread(() -> tell("No se pudo guardar el archivo."));
                    }
                }, "podcast-export").start();
            }
        }
    }

    private void readAudioSelection(String listId, Intent intent, boolean folder) {
        readingAudio = true;
        if (folder) tell("Buscando audios en la carpeta…");
        new Thread(() -> {
            try {
                org.json.JSONArray entries;
                int skipped = 0;
                if (folder) {
                    entries = LocalAudio.registerFolder(this, intent.getData());
                } else {
                    entries = new org.json.JSONArray();
                    android.content.ClipData clips = intent.getClipData();
                    int count = clips == null ? 1 : clips.getItemCount();
                    for (int i = 0; i < count; i++) {
                        Uri uri = clips == null ? intent.getData() : clips.getItemAt(i).getUri();
                        try {
                            if (uri == null) throw new IllegalArgumentException("Expected a document URI");
                            entries.put(LocalAudio.register(this, uri));
                        } catch (org.json.JSONException | RuntimeException exception) { skipped++; }
                    }
                }
                String payload = new org.json.JSONObject().put("listId", listId).put("entries", entries).put("skipped", skipped).toString();
                android.content.SharedPreferences.Editor changes = getPreferences(MODE_PRIVATE).edit()
                        .putString("pendingAudio", payload);
                if (folder) changes.putString("audio-folder:" + listId, intent.getData().toString());
                changes.apply();
                runOnUiThread(() -> {
                    if (!isDestroyed()) web.evaluateJavascript("window.dispatchEvent(new Event('podcast-local-audio'))", null);
                });
            } catch (org.json.JSONException | RuntimeException exception) {
                runOnUiThread(() -> tell(folder ? "No se pudo leer la carpeta. Vuelve a elegirla." : "No se pudo abrir la selección de audio."));
            } finally { runOnUiThread(() -> readingAudio = false); }
        }, "podcast-audio-selection").start();
    }

    private void tell(String message) { Toast.makeText(this, message, Toast.LENGTH_SHORT).show(); }
}

