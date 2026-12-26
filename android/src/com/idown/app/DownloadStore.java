package com.idown.app;

import android.content.Context;
import android.content.SharedPreferences;
import org.json.JSONArray;
import org.json.JSONObject;
import java.util.ArrayList;

final class DownloadStore {
    private static final String PREF = "idown_history";
    private static final String KEY = "items";
    private static final int MAX_ITEMS = 50;

    static final class Record {
        final String id;
        final String kind;
        final String title;
        final String filename;
        final String sourceUrl;
        final boolean video;
        final long timestamp;
        final long downloadId;
        final String uriString;
        final String state; // "downloading", "saved", "failed"

        Record(String id, String kind, String title, String filename, String sourceUrl,
               boolean video, long timestamp, long downloadId, String uriString, String state) {
            this.id = id;
            this.kind = kind;
            this.title = title;
            this.filename = filename;
            this.sourceUrl = sourceUrl;
            this.video = video;
            this.timestamp = timestamp;
            this.downloadId = downloadId;
            this.uriString = uriString;
            this.state = state == null || state.isEmpty() ? "saved" : state;
        }

        Record withResult(String newState, String newUri, String newFilename) {
            return new Record(id, kind, title,
                newFilename != null ? newFilename : filename,
                sourceUrl, video, timestamp, downloadId,
                newUri != null ? newUri : uriString, newState);
        }

        JSONObject toJson() throws Exception {
            JSONObject o = new JSONObject();
            o.put("id", id);
            o.put("kind", kind);
            o.put("title", title);
            o.put("filename", filename);
            o.put("sourceUrl", sourceUrl);
            o.put("video", video);
            o.put("timestamp", timestamp);
            o.put("downloadId", downloadId);
            o.put("uriString", uriString == null ? "" : uriString);
            o.put("state", state);
            return o;
        }

        static Record fromJson(JSONObject o) {
            return new Record(
                o.optString("id", ""),
                o.optString("kind", MediaResolver.KIND_POST),
                o.optString("title", "Instagram media"),
                o.optString("filename", ""),
                o.optString("sourceUrl", ""),
                o.optBoolean("video", false),
                o.optLong("timestamp", 0),
                o.optLong("downloadId", -1),
                o.optString("uriString", ""),
                o.optString("state", "saved")
            );
        }
    }

    static ArrayList<Record> load(Context ctx) {
        ArrayList<Record> list = new ArrayList<>();
        SharedPreferences sp = ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE);
        try {
            JSONArray arr = new JSONArray(sp.getString(KEY, "[]"));
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.optJSONObject(i);
                if (o != null) list.add(Record.fromJson(o));
            }
        } catch (Exception ignored) {
        }
        return list;
    }

    static void add(Context ctx, Record record) {
        ArrayList<Record> list = load(ctx);
        list.add(0, record);
        while (list.size() > MAX_ITEMS) {
            list.remove(list.size() - 1);
        }
        save(ctx, list);
    }

    static void update(Context ctx, String id, String state, String uriString, String filename) {
        ArrayList<Record> list = load(ctx);
        for (int i = 0; i < list.size(); i++) {
            Record r = list.get(i);
            if (r.id.equals(id)) {
                list.set(i, r.withResult(state, uriString, filename));
                break;
            }
        }
        save(ctx, list);
    }

    static void remove(Context ctx, String id) {
        ArrayList<Record> list = load(ctx);
        for (int i = list.size() - 1; i >= 0; i--) {
            if (list.get(i).id.equals(id)) list.remove(i);
        }
        save(ctx, list);
    }

    static void clear(Context ctx) {
        ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE).edit().remove(KEY).apply();
    }

    private static void save(Context ctx, ArrayList<Record> list) {
        JSONArray arr = new JSONArray();
        for (Record r : list) {
            try {
                arr.put(r.toJson());
            } catch (Exception ignored) {
            }
        }
        ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE).edit().putString(KEY, arr.toString()).apply();
    }
}
