package com.eduardocvk.podcast;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.job.JobInfo;
import android.app.job.JobScheduler;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import java.time.Duration;
import java.time.ZonedDateTime;

final class DailyNews {
    static final String OPEN = "com.eduardocvk.podcast.OPEN_NEWS";
    static final String PENDING = "pending";
    private static final String CHANNEL = "daily-news";
    private static final int JOB_ID = 351;

    static SharedPreferences prefs(Context context) {
        return context.getSharedPreferences("daily-news", Context.MODE_PRIVATE);
    }

    static long delay(ZonedDateTime now, int minutes) {
        ZonedDateTime next = now.toLocalDate().atStartOfDay().plusMinutes(minutes).atZone(now.getZone());
        if (!next.isAfter(now)) next = now.toLocalDate().plusDays(1).atStartOfDay().plusMinutes(minutes).atZone(now.getZone());
        return Math.max(1000, Duration.between(now, next).toMillis());
    }

    static boolean schedule(Context context) {
        JobScheduler scheduler = context.getSystemService(JobScheduler.class);
        SharedPreferences settings = prefs(context);
        if (!settings.getBoolean("enabled", false)) { scheduler.cancel(JOB_ID); return true; }
        long wait = delay(ZonedDateTime.now(), settings.getInt("minutes", 480));
        return scheduler.schedule(new JobInfo.Builder(JOB_ID, new ComponentName(context, DailyNewsJob.class))
                .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY).setPersisted(true).setMinimumLatency(wait).build()) == JobScheduler.RESULT_SUCCESS;
    }

    static boolean notificationsAllowed(Context context) {
        NotificationManager manager = context.getSystemService(NotificationManager.class);
        NotificationChannel channel = manager.getNotificationChannel(CHANNEL);
        return manager.areNotificationsEnabled() && (channel == null || channel.getImportance() != NotificationManager.IMPORTANCE_NONE);
    }

    static void notify(Context context, int count, int checked, int total) {
        if (checked == 0 || !notificationsAllowed(context)) return;
        NotificationManager manager = context.getSystemService(NotificationManager.class);
        NotificationChannel channel = new NotificationChannel(CHANNEL, "Novedades de podcasts", NotificationManager.IMPORTANCE_LOW);
        channel.setSound(null, null);
        channel.enableVibration(false);
        channel.enableLights(false);
        manager.createNotificationChannel(channel);
        String text = count == 1 ? "1 episodio nuevo" : count + " episodios nuevos";
        if (checked < total) text += " · " + (total - checked) + " sin comprobar";
        Intent open = new Intent(context, MainActivity.class).setAction(OPEN)
                .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        PendingIntent target = PendingIntent.getActivity(context, JOB_ID, open, PendingIntent.FLAG_IMMUTABLE);
        manager.notify(JOB_ID, new Notification.Builder(context, CHANNEL)
                .setSmallIcon(android.R.drawable.stat_notify_sync_noanim).setContentTitle("Novedades de Total Podcast")
                .setContentText(text).setContentIntent(target).setAutoCancel(true).setOnlyAlertOnce(true).build());
    }

    private DailyNews() { }
}
