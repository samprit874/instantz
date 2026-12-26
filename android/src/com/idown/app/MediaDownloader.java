package com.idown.app;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.media.MediaScannerConnection;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.provider.MediaStore;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

final class MediaDownloader {
    private static final String CHANNEL_ID = "idown_downloads";
    private static final ExecutorService POOL = Executors.newFixedThreadPool(2);
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final AtomicInteger NOTIF_SEQ = new AtomicInteger(100);

    interface Listener {
        void onProgress(String recordId, int percent, long bytesGot, long bytesTotal);
        void onComplete(String recordId, String filename, Uri fileUri);
        void onError(String recordId, String message);
    }

    static String shortTitle(String kind, String username, int index, int total, boolean isCover, boolean isVideo) {
        String tag;
        if (isCover) tag = "Cover";
        else if (MediaResolver.KIND_PROFILE.equals(kind)) tag = "Avatar";
        else if (MediaResolver.KIND_REEL.equals(kind) && isVideo) tag = "Reel";
        else if (total > 1) tag = (isVideo ? "Video " : "Photo ") + index;
        else tag = isVideo ? "Video" : "Photo";

        if (username != null && !username.trim().isEmpty()) {
            return tag + " · @" + username.trim();
        }
        return tag;
    }

    static String shortFilename(String kind, String username, int index, int total, boolean isCover, boolean isVideo) {
        String prefix;
        if (isCover) prefix = "Cover";
        else if (MediaResolver.KIND_PROFILE.equals(kind)) prefix = "Avatar";
        else if (MediaResolver.KIND_REEL.equals(kind) && isVideo) prefix = "Reel";
        else if (isVideo) prefix = "Video";
        else prefix = "Photo";

        String handle = username == null ? "" : username.replaceAll("[^A-Za-z0-9]", "").toLowerCase(Locale.ROOT);
        if (handle.length() > 10) handle = handle.substring(0, 10);
        String slide = total > 1 ? "_" + index : "";
        String shortId = Long.toString((System.currentTimeMillis() / 100) % 1296, 36).toUpperCase(Locale.ROOT);
        String ext = isVideo ? ".mp4" : ".jpg";

        if (handle.isEmpty()) {
            return prefix + "_" + shortId + slide + ext;
        }
        return prefix + "_" + handle + slide + "_" + shortId + ext;
    }

    static String formatBytes(long bytes) {
        if (bytes < 1024) return bytes + " B";
        if (bytes < 1024 * 1024) return String.format(Locale.US, "%.0f KB", bytes / 1024.0);
        return String.format(Locale.US, "%.1f MB", bytes / (1024.0 * 1024.0));
    }

    private static void ensureChannel(Context ctx) {
        if (Build.VERSION.SDK_INT >= 26) {
            NotificationManager nm = (NotificationManager) ctx.getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm == null) return;
            if (nm.getNotificationChannel(CHANNEL_ID) == null) {
                NotificationChannel ch = new NotificationChannel(CHANNEL_ID, "Downloads", NotificationManager.IMPORTANCE_LOW);
                ch.setDescription("Live download progress and completion status");
                ch.setShowBadge(false);
                ch.enableVibration(false);
                ch.setSound(null, null);
                nm.createNotificationChannel(ch);
            }
        }
    }

    private static void notifyProgress(Context ctx, int notifId, String title, int percent, long got, long total) {
        try {
            NotificationManager nm = (NotificationManager) ctx.getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm == null) return;
            boolean indeterminate = total <= 0;
            String text;
            if (indeterminate) {
                text = "Downloading · " + formatBytes(got);
            } else {
                text = percent + "% · " + formatBytes(got) + " / " + formatBytes(total);
            }
            Notification.Builder b = Build.VERSION.SDK_INT >= 26
                ? new Notification.Builder(ctx, CHANNEL_ID)
                : new Notification.Builder(ctx);
            int iconRes = ctx.getResources().getIdentifier("ic_download", "drawable", ctx.getPackageName());
            b.setSmallIcon(iconRes != 0 ? iconRes : android.R.drawable.stat_sys_download)
                .setContentTitle(title)
                .setContentText(text)
                .setOnlyAlertOnce(true)
                .setOngoing(true)
                .setProgress(100, percent, indeterminate);
            if (Build.VERSION.SDK_INT >= 24) {
                b.setSubText(indeterminate ? "Working" : percent + "%");
            }
            nm.notify(notifId, b.build());
        } catch (Exception ignored) {
        }
    }

    private static void notifyDone(Context ctx, int notifId, String title, String filename, Uri fileUri, boolean isVideo) {
        try {
            NotificationManager nm = (NotificationManager) ctx.getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm == null) return;
            Intent view;
            if (fileUri != null && !"file".equals(fileUri.getScheme())) {
                view = new Intent(Intent.ACTION_VIEW);
                view.setDataAndType(fileUri, isVideo ? "video/mp4" : "image/jpeg");
                view.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK);
            } else {
                view = new Intent(android.app.DownloadManager.ACTION_VIEW_DOWNLOADS);
                view.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            }
            PendingIntent pi = PendingIntent.getActivity(
                ctx, notifId, view,
                PendingIntent.FLAG_UPDATE_CURRENT | (Build.VERSION.SDK_INT >= 23 ? PendingIntent.FLAG_IMMUTABLE : 0)
            );
            Notification.Builder b = Build.VERSION.SDK_INT >= 26
                ? new Notification.Builder(ctx, CHANNEL_ID)
                : new Notification.Builder(ctx);
            int iconRes = ctx.getResources().getIdentifier("ic_download", "drawable", ctx.getPackageName());
            b.setSmallIcon(iconRes != 0 ? iconRes : android.R.drawable.stat_sys_download_done)
                .setContentTitle(title)
                .setContentText("Saved · " + filename)
                .setAutoCancel(true)
                .setOngoing(false)
                .setProgress(0, 0, false)
                .setContentIntent(pi);
            if (Build.VERSION.SDK_INT >= 24) {
                b.setSubText("Done");
            }
            nm.notify(notifId, b.build());
        } catch (Exception ignored) {
        }
    }

    private static void notifyFailed(Context ctx, int notifId, String title, String reason) {
        try {
            NotificationManager nm = (NotificationManager) ctx.getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm == null) return;
            Notification.Builder b = Build.VERSION.SDK_INT >= 26
                ? new Notification.Builder(ctx, CHANNEL_ID)
                : new Notification.Builder(ctx);
            int iconRes = ctx.getResources().getIdentifier("ic_download", "drawable", ctx.getPackageName());
            b.setSmallIcon(iconRes != 0 ? iconRes : android.R.drawable.stat_notify_error)
                .setContentTitle(title)
                .setContentText("Failed · " + reason)
                .setAutoCancel(true)
                .setOngoing(false)
                .setProgress(0, 0, false);
            if (Build.VERSION.SDK_INT >= 24) {
                b.setSubText("Failed");
            }
            nm.notify(notifId, b.build());
        } catch (Exception ignored) {
        }
    }

    static void start(Context appCtx, String recordId, String url, String title, String filename,
                      boolean isVideo, Listener listener) {
        final Context ctx = appCtx.getApplicationContext();
        final int notifId = NOTIF_SEQ.incrementAndGet();
        ensureChannel(ctx);
        notifyProgress(ctx, notifId, title, 0, 0, -1);

        POOL.execute(() -> {
            HttpURLConnection conn = null;
            Uri outUri = null;
            File legacyFile = null;
            boolean success = false;
            try {
                conn = (HttpURLConnection) new URL(url).openConnection();
                conn.setConnectTimeout(15000);
                conn.setReadTimeout(25000);
                conn.setInstanceFollowRedirects(true);
                conn.setRequestProperty("User-Agent", "instantz/2.1 (personal media viewer)");
                conn.setRequestProperty("Accept-Encoding", "identity");

                int code = conn.getResponseCode();
                if (code < 200 || code >= 300) {
                    throw new Exception("HTTP " + code);
                }
                if (!MediaResolver.mediaHost(conn.getURL().toString())) {
                    throw new Exception("Unexpected media host");
                }

                long total = conn.getContentLengthLong();
                String mime = isVideo ? "video/mp4" : "image/jpeg";
                OutputStream out = null;
                ContentResolver resolver = ctx.getContentResolver();

                if (Build.VERSION.SDK_INT >= 29) {
                    ContentValues values = new ContentValues();
                    values.put(MediaStore.MediaColumns.DISPLAY_NAME, filename);
                    values.put(MediaStore.MediaColumns.MIME_TYPE, mime);
                    values.put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS);
                    values.put(MediaStore.Downloads.IS_PENDING, 1);
                    outUri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values);
                    if (outUri == null) throw new Exception("Could not create file in Downloads");
                    out = resolver.openOutputStream(outUri);
                } else {
                    File dir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS);
                    if (!dir.exists()) dir.mkdirs();
                    legacyFile = new File(dir, filename);
                    out = new FileOutputStream(legacyFile);
                }

                if (out == null) throw new Exception("Could not open output stream");

                long got = 0;
                int lastPct = -1;
                long lastUiMs = 0;
                long lastNotifMs = 0;
                byte[] buf = new byte[16 * 1024];

                try (InputStream in = conn.getInputStream(); OutputStream os = out) {
                    int n;
                    while ((n = in.read(buf)) != -1) {
                        os.write(buf, 0, n);
                        got += n;
                        int pct = total > 0 ? (int) Math.min(100L, (got * 100L) / total) : 0;
                        long now = System.currentTimeMillis();
                        if ((pct != lastPct || now - lastUiMs >= 100) && (total <= 0 || pct < 100)) {
                            lastPct = pct;
                            lastUiMs = now;
                            final int fPct = pct;
                            final long fGot = got;
                            final long fTotal = total;
                            MAIN.post(() -> listener.onProgress(recordId, fPct, fGot, fTotal));
                            if (now - lastNotifMs >= 300) {
                                lastNotifMs = now;
                                notifyProgress(ctx, notifId, title, fPct, fGot, fTotal);
                            }
                        }
                    }
                    os.flush();
                }

                if (Build.VERSION.SDK_INT >= 29 && outUri != null) {
                    ContentValues done = new ContentValues();
                    done.put(MediaStore.Downloads.IS_PENDING, 0);
                    resolver.update(outUri, done, null, null);
                } else if (legacyFile != null) {
                    outUri = Uri.fromFile(legacyFile);
                    MediaScannerConnection.scanFile(ctx, new String[]{legacyFile.getAbsolutePath()}, new String[]{mime}, null);
                }

                success = true;
                final Uri finalUri = outUri;
                DownloadStore.update(ctx, recordId, "saved", finalUri != null ? finalUri.toString() : "", filename);
                notifyDone(ctx, notifId, title, filename, finalUri, isVideo);
                final long fGot = got;
                MAIN.post(() -> {
                    listener.onProgress(recordId, 100, fGot, fGot);
                    listener.onComplete(recordId, filename, finalUri);
                });
            } catch (Exception e) {
                if (!success) {
                    if (Build.VERSION.SDK_INT >= 29 && outUri != null) {
                        try { ctx.getContentResolver().delete(outUri, null, null); } catch (Exception ignored) {}
                    } else if (legacyFile != null && legacyFile.exists()) {
                        legacyFile.delete();
                    }
                }
                String msg = e.getMessage() == null ? "Download failed" : e.getMessage();
                DownloadStore.update(ctx, recordId, "failed", "", filename);
                notifyFailed(ctx, notifId, title, msg);
                MAIN.post(() -> listener.onError(recordId, msg));
            } finally {
                if (conn != null) conn.disconnect();
            }
        });
    }
}
