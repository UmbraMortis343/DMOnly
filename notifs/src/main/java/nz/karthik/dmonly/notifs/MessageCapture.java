package nz.karthik.dmonly.notifs;

import android.app.Notification;
import android.content.Context;
import android.content.SharedPreferences;
import android.os.Build;
import android.os.Bundle;
import android.os.Parcelable;
import android.service.notification.StatusBarNotification;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * "Send messages to my assistant" (off until you turn it on in the setup screen).
 *
 * Reads the official Instagram, Messenger and Discord apps' message notifications and sends
 * each message (app, sender, chat, place, text, time) to your own server, which keeps them for
 * 48 hours so your assistant can read them. Read-only: nothing here can send a message, and
 * your own replies are skipped. Only the server address you enter is ever contacted.
 *
 * The Android-specific reading is here; the outbox, duplicate check and upload are in
 * {@link Outbox}, which is plain Java so it can be tested on a computer.
 */
final class MessageCapture {

    private MessageCapture() {
    }

    private static final ExecutorService SENDER = Executors.newSingleThreadExecutor();

    /** "instagram" / "messenger" / "discord" for the apps we read, null for everything else. */
    static String appFor(String pkg) {
        switch (pkg) {
            case "com.instagram.android":
            case "com.instagram.lite":
                return "instagram";
            case "com.facebook.orca":
            case "com.facebook.mlite":
                return "messenger";
            case "com.discord":
                return "discord";
            default:
                return null;
        }
    }

    static SharedPreferences prefs(Context c) {
        return NotifRelayService.prefs(c);
    }

    static boolean on(Context c) {
        SharedPreferences p = prefs(c);
        return p.getBoolean("capture_on", false) && !p.getString("ingest_key", "").isEmpty()
                && !server(c).isEmpty();
    }

    static String server(Context c) {
        String s = prefs(c).getString("server", "").trim();
        while (s.endsWith("/")) s = s.substring(0, s.length() - 1);
        return s;
    }

    static Outbox outbox(Context c) {
        return new Outbox(new java.io.File(c.getFilesDir(), "outbox.json"),
                new java.io.File(c.getFilesDir(), "seen.json"));
    }

    /** Called for every notification; does nothing unless capture is on and it's a message. */
    static void onPosted(Context c, StatusBarNotification sbn) {
        try {
            String app = appFor(sbn.getPackageName());
            if (app == null || !on(c)) return;
            List<Outbox.Msg> msgs = read(app, sbn);
            if (msgs.isEmpty()) return;
            Outbox.Msg last = msgs.get(msgs.size() - 1);
            // For the setup screen (no message text): what the last read looked like.
            prefs(c).edit()
                    .putString("capture_last_read", app + " · chat: " + last.chat
                            + (last.place.isEmpty() ? "" : " · place: " + last.place)
                            + " · from: " + last.sender)
                    .putLong("capture_last_read_at", System.currentTimeMillis())
                    .apply();
            Context app0 = c.getApplicationContext();
            SENDER.execute(() -> {
                Outbox box = outbox(app0);
                box.add(msgs, System.currentTimeMillis());
                flush(app0, box);
            });
        } catch (Exception ignored) {
            // Never let an odd notification break the listener.
        }
    }

    /** Send whatever is waiting (also called when the listener connects and from "Test"). */
    static void flushLater(Context c) {
        if (!on(c)) return;
        Context app0 = c.getApplicationContext();
        SENDER.execute(() -> flush(app0, outbox(app0)));
    }

    private static void flush(Context c, Outbox box) {
        SharedPreferences p = prefs(c);
        String key = p.getString("ingest_key", "");
        if (key.isEmpty() || !p.getBoolean("capture_on", false)) return;
        Outbox.Result r = box.send(server(c) + "/ingest/messages", key, System.currentTimeMillis());
        SharedPreferences.Editor e = p.edit()
                .putInt("capture_waiting", box.size())
                .putString("capture_last_error", r.error == null ? "" : r.error);
        if (r.sent > 0) e.putLong("capture_last_sent", System.currentTimeMillis());
        e.apply();
    }

    // ------------------------------------------------------------------ reading a notification

    /**
     * The messages in one notification. Chat-style notifications carry the whole recent
     * conversation (every message in the group, with its own sender and time), so all of them
     * are read; repeats are dropped later by their fingerprint.
     */
    static List<Outbox.Msg> read(String app, StatusBarNotification sbn) {
        List<Outbox.Msg> out = new ArrayList<>();
        Notification n = sbn.getNotification();
        if ((n.flags & Notification.FLAG_GROUP_SUMMARY) != 0) return out;   // its messages are in the others
        if ((n.flags & Notification.FLAG_ONGOING_EVENT) != 0) return out;   // calls, uploads

        Bundle x = n.extras;
        String title = str(x.getCharSequence(Notification.EXTRA_TITLE));
        String convo = str(x.getCharSequence(Notification.EXTRA_CONVERSATION_TITLE));
        String sub = str(x.getCharSequence(Notification.EXTRA_SUB_TEXT));
        String self = selfName(x);
        boolean group = Build.VERSION.SDK_INT >= 28
                && x.getBoolean(Notification.EXTRA_IS_GROUP_CONVERSATION, false);

        List<Bundle> styled = new ArrayList<>();
        addBundles(styled, x.getParcelableArray(Notification.EXTRA_HISTORIC_MESSAGES));
        addBundles(styled, x.getParcelableArray(Notification.EXTRA_MESSAGES));

        if (!styled.isEmpty()) {
            for (Bundle b : styled) {
                String text = str(b.getCharSequence("text"));
                String sender = senderOf(b);
                if (text.isEmpty() || sender.isEmpty() || sender.equals(self)) continue;   // your own
                long time = b.getLong("time", sbn.getPostTime());
                String chat = !convo.isEmpty() ? convo : (group && !title.isEmpty() ? title : sender);
                out.add(Outbox.Msg.of(app, sender, chat, place(app, convo, title, sub), text, time, true));
            }
            return out;
        }

        // Not chat-style: only take it if it looks like a message (not a like, follow, call...).
        if (!looksLikeMessage(n)) return out;
        String body = str(x.getCharSequence(Notification.EXTRA_BIG_TEXT));
        if (body.isEmpty()) body = str(x.getCharSequence(Notification.EXTRA_TEXT));
        CharSequence[] lines = x.getCharSequenceArray(Notification.EXTRA_TEXT_LINES);
        long time = n.when > 0 ? n.when : sbn.getPostTime();
        String chat = !convo.isEmpty() ? convo : title;
        if (lines != null && lines.length > 0) {
            // Inbox style: one line per message, often "Name: text".
            for (CharSequence l : lines) {
                String line = str(l);
                int colon = line.indexOf(": ");
                String sender = colon > 0 && colon < 60 ? line.substring(0, colon) : title;
                String text = colon > 0 && colon < 60 ? line.substring(colon + 2) : line;
                if (text.isEmpty() || sender.isEmpty() || sender.equals(self)) continue;
                out.add(Outbox.Msg.of(app, sender, chat, place(app, convo, title, sub), text, time, false));
            }
        } else if (!body.isEmpty() && !title.isEmpty() && !title.equals(self)) {
            out.add(Outbox.Msg.of(app, title, chat, place(app, convo, title, sub), body, time, false));
        }
        return out;
    }

    /** Discord: the server / channel line. Instagram and Messenger have none. */
    private static String place(String app, String convo, String title, String sub) {
        if (!app.equals("discord")) return "";
        // Discord shows the server name as the small header text and the channel as the
        // conversation title (e.g. "#general"); keep whatever it gives us.
        if (!sub.isEmpty() && !convo.isEmpty() && !sub.equals(convo)) return sub + " › " + convo;
        if (!sub.isEmpty()) return sub;
        return convo.startsWith("#") ? convo : "";
    }

    private static boolean looksLikeMessage(Notification n) {
        if (Notification.CATEGORY_MESSAGE.equals(n.category)) return true;
        String ch = n.getChannelId() == null ? "" : n.getChannelId().toLowerCase(Locale.ROOT);
        return ch.matches(".*(message|direct|dm|chat|thread|mention|inbox).*");
    }

    private static void addBundles(List<Bundle> into, Parcelable[] arr) {
        if (arr == null) return;
        for (Parcelable p : arr) if (p instanceof Bundle) into.add((Bundle) p);
    }

    private static String senderOf(Bundle b) {
        if (Build.VERSION.SDK_INT >= 28) {
            android.app.Person p = b.getParcelable("sender_person");
            if (p != null && p.getName() != null) return p.getName().toString().trim();
        }
        return str(b.getCharSequence("sender"));
    }

    private static String selfName(Bundle x) {
        if (Build.VERSION.SDK_INT >= 28) {
            android.app.Person me = x.getParcelable(Notification.EXTRA_MESSAGING_PERSON);
            if (me != null && me.getName() != null) return me.getName().toString().trim();
        }
        return str(x.getCharSequence(Notification.EXTRA_SELF_DISPLAY_NAME));
    }

    private static String str(CharSequence s) {
        return s == null ? "" : s.toString().trim();
    }
}
