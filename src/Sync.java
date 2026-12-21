package io.github.gekyzo.loop;

import android.content.*;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.*;
import org.json.*;
import static io.github.gekyzo.loop.Reminder.*;

class Sync {
    static final ExecutorService queue = Executors.newSingleThreadExecutor();
    final Context context;
    final SharedPreferences store;
    final String server, key, session;

    Sync(Context c) {
        context = c.getApplicationContext();
        store = prefs(context);
        server = store.getString("server", "");
        session = store.getString("session", "");
        key = store.getString("key", "");
    }

    static boolean save(Context c, JSONObject x, boolean deleted) {
        String id = x.optString("id");
        JSONObject record = deleted ? new JSONObject() : x;
        Main.put(record, "id", id);
        if (deleted) Main.put(record, "deleted", true);
        Main.put(record, "updated", Math.max(System.currentTimeMillis(), x.optLong("updated")+1));
        return prefs(c).edit().putString(id, record.toString()).commit();
    }

    static void start(Main activity) {
        start(activity, false);
    }

    static void start(Main activity, boolean manual) {
        Sync sync = new Sync(activity);
        if (sync.server.isEmpty()) return;
        queue.execute(() -> {
            try {
                JSONArray result = sync.exchange();
                activity.runOnUiThread(() -> {
                    if (!sync.connected()) return;
                    sync.apply(activity, result);
                    if (manual && !activity.isDestroyed()) activity.toast("Synced with Loop web");
                });
            } catch (Exception e) {
                activity.runOnUiThread(() -> {
                    if (sync.connected() && !activity.isDestroyed()) activity.toast("Sync failed · kept local changes");
                });
            }
        });
    }

    boolean connected() {
        return server.equals(store.getString("server", "")) && key.equals(store.getString("key", ""))
                && session.equals(store.getString("session", ""));
    }

    boolean request(String path, String method, InputStream input, long size, OutputStream out) throws IOException {
        if (!connected()) throw new IOException();
        HttpURLConnection conn = (HttpURLConnection)new URL(server + path).openConnection();
        try {
            conn.setInstanceFollowRedirects(false);
            conn.setConnectTimeout(10000);
            conn.setReadTimeout(20000);
            conn.setRequestMethod(method);
            conn.setRequestProperty("Authorization", "Bearer " + key);
            if (input != null) {
                conn.setDoOutput(true);
                conn.setFixedLengthStreamingMode(size);
                conn.setRequestProperty("Content-Type", method.equals("POST") ? "application/json" : "application/octet-stream");
                try (OutputStream body = conn.getOutputStream()) { transfer(input, body); }
            }
            if (method.equals("HEAD") && conn.getResponseCode() == 404) return false;
            if (conn.getResponseCode() != 200) throw new IOException();
            try (InputStream response = conn.getInputStream()) { transfer(response, out); }
            return true;
        } finally { conn.disconnect(); }
    }

    void transfer(InputStream input, OutputStream out) throws IOException {
        byte[] buffer = new byte[32768];
        int n;
        while ((n = input.read(buffer)) != -1) out.write(buffer, 0, n);
    }

    JSONArray exchange() throws Exception {
        if (!connected()) throw new IOException();
        JSONArray records = new JSONArray();
        for (Map.Entry<String,?> entry : store.getAll().entrySet()) {
            if (!entry.getKey().startsWith("item-")) continue;
            JSONObject x = new JSONObject((String)entry.getValue());
            if (!x.has("updated")) x.put("updated", x.getLong("created"));
            String image = x.optString("image");
            if (!image.isEmpty() && !request("/images/"+image, "HEAD", null, 0, new ByteArrayOutputStream())) {
                File file = context.getFileStreamPath(image);
                try (InputStream in = new FileInputStream(file)) {
                    request("/images/"+image, "PUT", in, file.length(), new ByteArrayOutputStream());
                }
            }
            records.put(x);
        }
        byte[] body = records.toString().getBytes(StandardCharsets.UTF_8);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        request("/sync", "POST", new ByteArrayInputStream(body), body.length, out);
        JSONArray result = new JSONArray(out.toString("UTF-8"));
        for (int i=0; i<result.length(); i++) {
            JSONObject x = result.getJSONObject(i);
            if (!x.getString("id").matches("item-[a-f0-9-]{36}")) throw new IOException();
            if (x.optBoolean("deleted")) continue;
            java.time.LocalDateTime.parse(x.getString("due"));
            if (x.getInt("cat") < 0 || x.getInt("cat") >= Logic.categories.length) throw new IOException();
            if (!x.has("image")) continue;
            String name = x.getString("image");
            if (!name.matches("[a-f0-9-]{36}\\.img")) throw new IOException();
            File file = context.getFileStreamPath(name);
            if (!file.exists()) {
                File temp = context.getFileStreamPath(name+".tmp");
                try (OutputStream stream = new FileOutputStream(temp)) {
                    request("/images/"+name, "GET", null, 0, stream);
                }
                if (!temp.renameTo(file)) throw new IOException();
            }
        }
        return result;
    }

    void apply(Main activity, JSONArray result) {
        if (!connected()) return;
        SharedPreferences.Editor editor = store.edit();
        boolean changed = false;
        for (int i=0; i<result.length(); i++) {
            JSONObject x = result.optJSONObject(i);
            String id = x.optString("id");
            try {
                JSONObject current = new JSONObject(store.getString(id, "{}"));
                if (current.optBoolean("deleted") || (!x.optBoolean("deleted") &&
                        current.optLong("updated") >= x.optLong("updated"))) continue;
                editor.putString(id, x.toString());
                if (x.optBoolean("deleted") && current.has("image")) context.deleteFile(current.optString("image"));
                changed = true;
            } catch (JSONException ignored) {}
        }
        if (changed) {
            editor.apply();
            Reminder.sync(context);
            if (!activity.editing && !activity.isDestroyed() && !(activity instanceof Capture)) activity.render();
        }
    }
}
