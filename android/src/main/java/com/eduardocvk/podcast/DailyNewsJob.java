package com.eduardocvk.podcast;

import android.app.job.JobParameters;
import android.app.job.JobService;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.webkit.JavascriptInterface;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import java.io.IOException;

public final class DailyNewsJob extends JobService {
    private final Handler main = new Handler(Looper.getMainLooper());
    private WebView worker;
    private JobParameters current;
    private final Runnable timeout = () -> complete(current, null, 0, 0, 0);

    @Override public boolean onStartJob(JobParameters params) {
        if (!DailyNews.prefs(this).getBoolean("enabled", false)) return false;
        current = params;
        try {
            worker = new WebView(this);
            worker.getSettings().setJavaScriptEnabled(true);
            worker.getSettings().setDomStorageEnabled(true);
            worker.getSettings().setAllowFileAccess(false);
            worker.getSettings().setAllowContentAccess(false);
            worker.addJavascriptInterface(new NewsSource(params), "PodcastNewsJob");
            worker.setWebViewClient(new WebViewClient() {
                @Override public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) { return true; }

                @Override public WebResourceResponse shouldInterceptRequest(WebView view, WebResourceRequest request) {
                    Uri url = request.getUrl();
                    if (!"https".equals(url.getScheme()) || !"podcast.local".equals(url.getHost())) return null;
                    String path = url.getPath();
                    if ("/native-feed".equals(path)) return MainActivity.openFeed(url.getQueryParameter("url"));
                    boolean html = "/daily-news.html".equals(path);
                    if (!html && !"/daily-news.js".equals(path) && !"/library.js".equals(path) && !"/library-sync.js".equals(path)) {
                        return MainActivity.error(404, "Not found");
                    }
                    try { return new WebResourceResponse(html ? "text/html" : "text/javascript", "UTF-8", getAssets().open(path.substring(1))); }
                    catch (IOException exception) { return MainActivity.error(404, "Not found"); }
                }
            });
            main.postDelayed(timeout, 8 * 60_000L);
            worker.loadUrl("https://podcast.local/daily-news.html");
        } catch (RuntimeException exception) {
            main.post(() -> complete(params, null, 0, 0, 0));
        }
        return true;
    }

    @Override public boolean onStopJob(JobParameters params) {
        cleanup();
        return DailyNews.prefs(this).getBoolean("enabled", false);
    }

    private void cleanup() {
        main.removeCallbacks(timeout);
        current = null;
        if (worker == null) return;
        worker.stopLoading();
        worker.removeJavascriptInterface("PodcastNewsJob");
        worker.destroy();
        worker = null;
    }

    private void complete(JobParameters params, String payload, int count, int checked, int total) {
        if (params == null || params != current) return;
        cleanup();
        boolean enabled = DailyNews.prefs(this).getBoolean("enabled", false);
        if (enabled && payload != null && DailyNews.prefs(this).edit().putString(DailyNews.PENDING, payload).commit()) {
            DailyNews.notify(this, count, checked, total);
        }
        jobFinished(params, false);
        if (enabled) DailyNews.schedule(this);
    }

    private final class NewsSource {
        private final JobParameters params;
        NewsSource(JobParameters params) { this.params = params; }

        @JavascriptInterface public String enqueue(String details) {
            if (!DailyNews.prefs(DailyNewsJob.this).getBoolean("enabled", false)) return "{\"ok\":false}";
            return EpisodeDownloads.get(DailyNewsJob.this).enqueue(details);
        }
        @JavascriptInterface public String pending() { return DailyNews.prefs(DailyNewsJob.this).getString(DailyNews.PENDING, ""); }

        @JavascriptInterface public void finished(String payload, int count, int checked, int total) {
            main.post(() -> complete(params, payload, count, checked, total));
        }

        @JavascriptInterface public void failed() { main.post(() -> complete(params, null, 0, 0, 0)); }
    }
}
