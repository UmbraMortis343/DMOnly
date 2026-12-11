package nz.karthik.dmonly.notifs;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

/**
 * Messages waiting to be sent, plus the fingerprints of ones already handled (so a message that
 * shows up again in the next notification update isn't sent twice). Plain Java + org.json:
 * no Android classes, so it can be tested on a computer. Not thread-safe on its own: the add-on
 * uses it from one background thread.
 */
final class Outbox {

    static final long KEEP_MS = 48L * 3600_000L;       // nothing older than 48 hours is kept or sent
    static final long LOOSE_MS = 12L * 3600_000L;      // repeat window for messages without their own time
    static final int MAX_QUEUE = 2000, BATCH = 100;

    /** One message. {@code id} is its fingerprint; the server also refuses an id it already has. */
    static final class Msg {
        String id, loose, app, sender, chat, place, text;
        long time;

        /**
         * @param exactTime true when the time came with the message itself (chat-style
         *                  notifications), so it's the same in every update; otherwise the
         *                  notification's time is used and repeats are matched without it.
         */
        static Msg of(String app, String sender, String chat, String place, String text, long time, boolean exactTime) {
            Msg m = new Msg();
            m.app = app;
            m.sender = cut(sender, 200);
            m.chat = cut(chat, 200);
            m.place = cut(place, 200);
            m.text = cut(text, 4000);
            m.time = time;
            m.loose = exactTime ? "" : sha(app, m.chat, m.sender, m.text);
            // With an exact time, the fingerprint is app + text + time only: Instagram switches the
            // sender between username ("staara_") and display name ("taara <3") from one update to
            // the next, and a 1:1 chat is named after the sender, so neither can be part of it.
            m.id = exactTime ? sha(app, m.text, Long.toString(time))
                    : sha(app, m.chat, m.sender, m.text, Long.toString(time / LOOSE_MS));
            return m;
        }

        JSONObject json() throws Exception {
            return new JSONObject().put("id", id).put("app", app).put("sender", sender).put("chat", chat)
                    .put("place", place).put("text", text).put("time", time);
        }

        static Msg from(JSONObject o) {
            Msg m = new Msg();
            m.id = o.optString("id");
            m.app = o.optString("app");
            m.sender = o.optString("sender");
            m.chat = o.optString("chat");
            m.place = o.optString("place");
            m.text = o.optString("text");
            m.time = o.optLong("time");
            m.loose = "";
            return m;
        }
    }

    static final class Result {
        int sent;
        String error;   // null when everything waiting went through
    }

    private final File queueFile, seenFile;
    private final List<Msg> queue = new ArrayList<>();
    private final JSONObject seen;   // fingerprint -> when first handled (ms)

    Outbox(File queueFile, File seenFile) {
        this.queueFile = queueFile;
        this.seenFile = seenFile;
        try {
            JSONArray a = new JSONArray(read(queueFile, "[]"));
            for (int i = 0; i < a.length(); i++) queue.add(Msg.from(a.getJSONObject(i)));
        } catch (Exception ignored) {
        }
        JSONObject s;
        try {
            s = new JSONObject(read(seenFile, "{}"));
        } catch (Exception e) {
            s = new JSONObject();
        }
        seen = s;
    }

    int size() {
        return queue.size();
    }

    /** Queue the messages not handled before. Returns how many were new. */
    int add(List<Msg> msgs, long now) {
        prune(now);
        int added = 0;
        for (Msg m : msgs) {
            if (m.time < now - KEEP_MS) continue;
            if (seen.has(m.id)) continue;
            if (!m.loose.isEmpty() && now - seen.optLong(m.loose, 0) < LOOSE_MS) continue;
            try {
                seen.put(m.id, now);
                if (!m.loose.isEmpty()) seen.put(m.loose, now);
            } catch (Exception ignored) {
            }
            queue.add(m);
            added++;
        }
        while (queue.size() > MAX_QUEUE) queue.remove(0);
        save();
        return added;
    }

    /** Upload everything waiting, oldest first, in batches. Stops at the first failure. */
    Result send(String url, String key, long now) {
        Result r = new Result();
        prune(now);
        while (!queue.isEmpty()) {
            List<Msg> batch = new ArrayList<>(queue.subList(0, Math.min(BATCH, queue.size())));
            try {
                JSONArray arr = new JSONArray();
                for (Msg m : batch) arr.put(m.json());
                int code = post(url, key, new JSONObject().put("messages", arr).toString());
                if (code == 401 || code == 403) {
                    r.error = "The server refused the key";
                    break;
                }
                if (code < 200 || code >= 300) {
                    r.error = "Server answered " + code;
                    break;
                }
                queue.subList(0, batch.size()).clear();
                r.sent += batch.size();
            } catch (Exception e) {
                r.error = "Couldn't reach the server (" + e.getClass().getSimpleName() + ")";
                break;
            }
        }
        save();
        return r;
    }

    /** Drop anything older than 48 hours, waiting or remembered. */
    private void prune(long now) {
        queue.removeIf(m -> m.time < now - KEEP_MS);
        List<String> old = new ArrayList<>();
        for (Iterator<String> it = seen.keys(); it.hasNext(); ) {
            String k = it.next();
            if (seen.optLong(k, 0) < now - KEEP_MS) old.add(k);
        }
        for (String k : old) seen.remove(k);
    }

    private void save() {
        try {
            JSONArray a = new JSONArray();
            for (Msg m : queue) a.put(m.json());
            write(queueFile, a.toString());
            write(seenFile, seen.toString());
        } catch (Exception ignored) {
        }
    }

    // ------------------------------------------------------------------ helpers

    static int post(String url, String key, String body) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setRequestMethod("POST");
        c.setDoOutput(true);
        c.setConnectTimeout(15_000);
        c.setReadTimeout(20_000);
        c.setRequestProperty("Content-Type", "application/json");
        c.setRequestProperty("Authorization", "Bearer " + key);
        try (OutputStream o = c.getOutputStream()) {
            o.write(body.getBytes(StandardCharsets.UTF_8));
        }
        int code = c.getResponseCode();
        c.disconnect();
        return code;
    }

    /** GET {server}/ingest/ping with the key: 200 means the server accepts it. */
    static int ping(String server, String key) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(server + "/ingest/ping").openConnection();
        c.setConnectTimeout(15_000);
        c.setReadTimeout(15_000);
        c.setRequestProperty("Authorization", "Bearer " + key);
        int code = c.getResponseCode();
        c.disconnect();
        return code;
    }

    static String sha(String... parts) {
        try {
            MessageDigest d = MessageDigest.getInstance("SHA-256");
            for (String p : parts) {
                d.update(p.getBytes(StandardCharsets.UTF_8));
                d.update((byte) 0);
            }
            StringBuilder sb = new StringBuilder();
            for (byte b : d.digest()) sb.append(String.format("%02x", b));
            return sb.toString();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private static String cut(String s, int max) {
        s = s == null ? "" : s;
        return s.length() <= max ? s : s.substring(0, max);
    }

    private static String read(File f, String dflt) {
        if (!f.exists()) return dflt;
        try (InputStream in = new FileInputStream(f)) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
            return out.toString("UTF-8");
        } catch (Exception e) {
            return dflt;
        }
    }

    private static void write(File f, String s) throws Exception {
        File tmp = new File(f.getPath() + ".tmp");
        try (OutputStream o = new FileOutputStream(tmp)) {
            o.write(s.getBytes(StandardCharsets.UTF_8));
        }
        if (!tmp.renameTo(f)) throw new IllegalStateException("rename failed");
    }
}
