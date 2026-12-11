package nz.karthik.dmonly.notifs;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.ComponentName;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Typeface;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.view.ViewGroup;
import android.text.InputType;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

/** The add-on's only screen: turn the relay on/off and give it notification access. */
public class SetupActivity extends Activity {

    private Switch relaySwitch;
    private TextView status;
    private Button accessButton, notifButton, sleepButton;
    private TextView seen;
    private Switch captureSwitch;
    private EditText serverField, keyField;
    private TextView keyStatus, captureStatus;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(getColor(R.color.bar_bg));
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(dp(20), dp(24), dp(20), dp(24));
        scroll.addView(col);

        TextView title = new TextView(this);
        title.setText("Resistance Notifications");
        title.setTextSize(24);
        title.setTypeface(null, Typeface.BOLD);
        title.setTextColor(getColor(R.color.bar_active));
        col.addView(title);

        note(col, "An add-on for The Resistance. Keep the official Instagram and Messenger apps installed "
                + "with notifications on (you can remove them from your home screen). This app re-shows their "
                + "notifications with the same sender, message, picture and Reply buttons (which also work on "
                + "your watch), removes the originals, and tapping one opens The Resistance instead of the "
                + "official app.\n\nIt only reads Instagram, Messenger and (for \"Send messages to my assistant\") "
                + "Discord notifications, and only goes online for that feature, if you turn it on.");

        relaySwitch = new Switch(this);
        relaySwitch.setText("Show Instagram & Messenger notifications through The Resistance");
        relaySwitch.setTextSize(17);
        relaySwitch.setTextColor(getColor(R.color.bar_active));
        relaySwitch.setPadding(0, dp(20), 0, dp(12));
        col.addView(relaySwitch, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        status = new TextView(this);
        status.setTextSize(15);
        status.setTextColor(getColor(R.color.accent));
        col.addView(status);

        accessButton = new Button(this);
        accessButton.setText("Allow notification access");
        accessButton.setOnClickListener(v -> askForAccess());
        col.addView(accessButton, blp(dp(12)));

        notifButton = new Button(this);
        notifButton.setText("Allow it to show notifications");
        notifButton.setOnClickListener(v -> openSettings(new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                .putExtra(Settings.EXTRA_APP_PACKAGE, getPackageName())));
        col.addView(notifButton, blp(dp(8)));

        // Phones (Samsung especially) put apps you never open to sleep, which stops the relay.
        sleepButton = new Button(this);
        sleepButton.setText("Don't let the phone put it to sleep");
        sleepButton.setOnClickListener(v -> openSettings(new Intent(
                Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                android.net.Uri.parse("package:" + getPackageName()))));
        col.addView(sleepButton, blp(dp(8)));

        seen = new TextView(this);
        seen.setTextSize(14);
        seen.setTextColor(getColor(R.color.bar_fg));
        seen.setPadding(0, dp(16), 0, 0);
        col.addView(seen);
        note(col, "Nothing at all for a while? Instagram and Messenger themselves may have been put to "
                + "sleep (Samsung does this to apps you don't open), so they get no messages to pass on. "
                + "Make them \"Unrestricted\" here, and on a Samsung remove them from Settings > Battery > "
                + "Background usage limits > Sleeping / Deep sleeping apps.");
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        for (String[] app : new String[][]{{"Instagram", "com.instagram.android"}, {"Messenger", "com.facebook.orca"}}) {
            Button b = new Button(this);
            b.setText(app[0] + " settings");
            b.setOnClickListener(v -> openSettings(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    android.net.Uri.parse("package:" + app[1]))));
            row.addView(b, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        }
        col.addView(row, blp(dp(8)));

        note(col, "If Android says it's a \"restricted setting\": open Settings > Apps > Resistance "
                + "Notifications, tap the ⋮ menu (top right) > Allow restricted settings, then come back "
                + "and tap Allow notification access again.");

        buildCaptureSection(col);

        Button open = new Button(this);
        open.setText("Open The Resistance");
        open.setOnClickListener(v -> {
            try {
                startActivity(new Intent().setComponent(new ComponentName(
                        NotifRelayService.MAIN_PKG, NotifRelayService.MAIN_ACTIVITY)));
            } catch (Exception e) {
                Toast.makeText(this, "The Resistance isn't installed.", Toast.LENGTH_SHORT).show();
            }
        });
        col.addView(open, blp(dp(20)));

        note(col, "Version 1." + version() + ". Updates: The Resistance > Settings tells you when there's a "
                + "new version of this add-on.");

        setContentView(scroll);
    }

    @Override
    protected void onResume() {
        super.onResume();
        refresh();   // back from the notification-access screen
    }

    private void refresh() {
        boolean on = NotifRelayService.relayOn(this);
        boolean access = hasAccess();
        boolean canPost = NotifRelayService.canPost(getSystemService(android.app.NotificationManager.class));
        boolean awake = getSystemService(android.os.PowerManager.class)
                .isIgnoringBatteryOptimizations(getPackageName());
        notifButton.setVisibility(on && !canPost ? android.view.View.VISIBLE : android.view.View.GONE);
        sleepButton.setVisibility(on && !awake ? android.view.View.VISIBLE : android.view.View.GONE);
        if (on && access) NotifRelayService.reconnect(this);
        refreshCapture();
        android.content.SharedPreferences p = NotifRelayService.prefs(this);
        seen.setText("Last notification seen from Instagram: " + ago(p.getLong("seen_ig", 0))
                + "\nFrom Messenger: " + ago(p.getLong("seen_fb", 0))
                + "\nRelay last started: " + ago(p.getLong("connected", 0)));
        relaySwitch.setOnCheckedChangeListener(null);
        relaySwitch.setChecked(on);
        relaySwitch.setOnCheckedChangeListener((b, c) -> setRelay(c));
        accessButton.setVisibility(on && !access ? android.view.View.VISIBLE : android.view.View.GONE);
        if (!on) status.setText("Off. Notifications come from the official apps as normal.");
        else if (!access) status.setText("Needs notification access (button below).");
        else if (!canPost) status.setText("Not allowed to show notifications (button below), so it's "
                + "leaving the official ones alone.");
        else if (!awake) status.setText("On, but the phone may put it to sleep, which stops it "
                + "(button below).");
        else if (!NotifRelayService.mainAppInstalled(this))
            status.setText("On, but The Resistance isn't installed, so taps open the official apps.");
        else status.setText("On. Instagram and Messenger notifications open The Resistance.");
    }

    private void setRelay(boolean on) {
        NotifRelayService.prefs(this).edit().putBoolean("relay_on", on).apply();
        if (on && Build.VERSION.SDK_INT >= 33
                && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 1);
        }
        if (on && !hasAccess()) askForAccess();
        refresh();
    }

    private void askForAccess() {
        if (Build.VERSION.SDK_INT >= 33
                && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 1);
        }
        new AlertDialog.Builder(this)
                .setTitle("Allow notification access")
                .setMessage("On the next screen, turn on Resistance Notifications.")
                .setPositiveButton("Continue", (d, w) -> {
                    try {
                        startActivity(new Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS));
                    } catch (ActivityNotFoundException e) {
                        Toast.makeText(this, "Open Settings > Notifications > Device & app notifications.",
                                Toast.LENGTH_LONG).show();
                    }
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    // ------------------------------------------------------------------ send messages to my assistant

    private void buildCaptureSection(LinearLayout col) {
        TextView h = new TextView(this);
        h.setText("Send messages to my assistant");
        h.setTextSize(19);
        h.setTypeface(null, Typeface.BOLD);
        h.setTextColor(getColor(R.color.bar_active));
        h.setPadding(0, dp(28), 0, 0);
        col.addView(h);
        note(col, "Off unless you turn it on. Reads the official Instagram, Messenger and Discord apps' "
                + "message notifications and sends who wrote, which chat and what they said to your own server, "
                + "which keeps them for 48 hours so your assistant can tell you. Read-only: it can't send "
                + "anything, and your own replies aren't included. It only contacts the address below.");

        captureSwitch = new Switch(this);
        captureSwitch.setText("Send Instagram, Messenger & Discord messages");
        captureSwitch.setTextSize(17);
        captureSwitch.setTextColor(getColor(R.color.bar_active));
        captureSwitch.setPadding(0, dp(12), 0, dp(8));
        col.addView(captureSwitch, blp(0));

        serverField = new EditText(this);
        serverField.setSingleLine(true);
        serverField.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        serverField.setHint("Server address, e.g. https://your-server.workers.dev");
        serverField.setText(MessageCapture.server(this));
        serverField.setTextColor(getColor(R.color.bar_active));
        serverField.setOnFocusChangeListener((v, has) -> {
            if (!has) saveServer();
        });
        col.addView(serverField, blp(dp(4)));

        keyStatus = new TextView(this);
        keyStatus.setTextSize(14);
        keyStatus.setTextColor(getColor(R.color.accent));
        keyStatus.setPadding(0, dp(8), 0, 0);
        col.addView(keyStatus);

        // The add-only key: typed or pasted here, kept only in this app's private storage, never shown.
        keyField = new EditText(this);
        keyField.setSingleLine(true);
        keyField.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        keyField.setHint("Paste or type the add-only key");
        keyField.setTextColor(getColor(R.color.bar_active));
        col.addView(keyField, blp(dp(4)));

        LinearLayout keyRow = new LinearLayout(this);
        keyRow.setOrientation(LinearLayout.HORIZONTAL);
        Button saveKey = new Button(this);
        saveKey.setText("Save key");
        saveKey.setOnClickListener(v -> {
            String k = keyField.getText().toString().trim();
            if (k.length() < 20) {
                Toast.makeText(this, "That key looks too short.", Toast.LENGTH_SHORT).show();
                return;
            }
            NotifRelayService.prefs(this).edit().putString("ingest_key", k).apply();
            keyField.setText("");
            refreshCapture();
        });
        Button newKey = new Button(this);
        newKey.setText("Make a new key");
        newKey.setOnClickListener(v -> makeKey());
        keyRow.addView(saveKey, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        keyRow.addView(newKey, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        col.addView(keyRow, blp(dp(4)));

        Button test = new Button(this);
        test.setText("Test connection");
        test.setOnClickListener(v -> testConnection());
        col.addView(test, blp(dp(4)));

        captureStatus = new TextView(this);
        captureStatus.setTextSize(14);
        captureStatus.setTextColor(getColor(R.color.bar_fg));
        captureStatus.setPadding(0, dp(8), 0, 0);
        col.addView(captureStatus);
    }

    private void saveServer() {
        String s = serverField.getText().toString().trim();
        if (!s.isEmpty() && !s.startsWith("https://")) {
            Toast.makeText(this, "The address must start with https://", Toast.LENGTH_SHORT).show();
            serverField.setText(MessageCapture.server(this));
            return;
        }
        NotifRelayService.prefs(this).edit().putString("server", s).apply();
    }

    /** A new random key, saved here and copied once so you can paste it into the server. */
    private void makeKey() {
        new AlertDialog.Builder(this)
                .setTitle("Make a new key?")
                .setMessage("This replaces the saved key and copies the new one. Then, on your computer, in the "
                        + "atc-tasks folder, run:\n\nnpx.cmd wrangler secret put MESSAGES_INGEST_KEY\n\n"
                        + "and paste it when asked. Don't paste it anywhere else.")
                .setPositiveButton("Make & copy", (d, w) -> {
                    byte[] b = new byte[32];
                    new java.security.SecureRandom().nextBytes(b);
                    String k = android.util.Base64.encodeToString(b,
                            android.util.Base64.URL_SAFE | android.util.Base64.NO_PADDING | android.util.Base64.NO_WRAP);
                    NotifRelayService.prefs(this).edit().putString("ingest_key", k).apply();
                    android.content.ClipData clip = android.content.ClipData.newPlainText("key", k);
                    android.os.PersistableBundle extras = new android.os.PersistableBundle();
                    extras.putBoolean("android.content.extra.IS_SENSITIVE", true);   // hide it from clipboard previews
                    clip.getDescription().setExtras(extras);
                    getSystemService(android.content.ClipboardManager.class).setPrimaryClip(clip);
                    Toast.makeText(this, "New key saved and copied.", Toast.LENGTH_LONG).show();
                    refreshCapture();
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void testConnection() {
        saveServer();
        String key = NotifRelayService.prefs(this).getString("ingest_key", "");
        String server = MessageCapture.server(this);
        if (key.isEmpty() || server.isEmpty()) {
            Toast.makeText(this, "Enter the server address and save a key first.", Toast.LENGTH_SHORT).show();
            return;
        }
        new Thread(() -> {
            String msg;
            try {
                int code = Outbox.ping(server, key);
                msg = code == 200 ? "Connected: the server accepts this key."
                        : code == 401 || code == 403 ? "The server refused this key."
                        : "The server answered " + code + ".";
            } catch (Exception e) {
                msg = "Couldn't reach " + server + ".";
            }
            String m = msg;
            runOnUiThread(() -> Toast.makeText(this, m, Toast.LENGTH_LONG).show());
        }).start();
        MessageCapture.flushLater(this);
    }

    private void refreshCapture() {
        android.content.SharedPreferences p = NotifRelayService.prefs(this);
        boolean hasKey = !p.getString("ingest_key", "").isEmpty();
        keyStatus.setText(hasKey ? "Key saved (hidden)." : "No key saved yet.");
        captureSwitch.setOnCheckedChangeListener(null);
        captureSwitch.setChecked(p.getBoolean("capture_on", false));
        captureSwitch.setOnCheckedChangeListener((b, c) -> {
            saveServer();
            if (c && (p.getString("ingest_key", "").isEmpty() || MessageCapture.server(this).isEmpty())) {
                Toast.makeText(this, "Enter the server address and save a key first.", Toast.LENGTH_SHORT).show();
                b.setChecked(false);
                return;
            }
            p.edit().putBoolean("capture_on", c).apply();
            if (c) MessageCapture.flushLater(this);
            refreshCapture();
        });
        String err = p.getString("capture_last_error", "");
        String lastRead = p.getString("capture_last_read", "");
        captureStatus.setText("Last sent: " + ago(p.getLong("capture_last_sent", 0))
                + " · waiting: " + p.getInt("capture_waiting", 0)
                + (err.isEmpty() ? "" : "\nProblem: " + err)
                + "\nLast message read: " + (lastRead.isEmpty() ? "not yet"
                : lastRead + " (" + ago(p.getLong("capture_last_read_at", 0)) + ")"));
    }

    private static String ago(long t) {
        if (t == 0) return "not yet";
        long m = (System.currentTimeMillis() - t) / 60_000;
        if (m < 1) return "just now";
        if (m < 60) return m + " min ago";
        if (m < 48 * 60) return (m / 60) + " h ago";
        return (m / 1440) + " days ago";
    }

    private void openSettings(Intent i) {
        try {
            startActivity(i);
        } catch (ActivityNotFoundException e) {
            startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    android.net.Uri.parse("package:" + getPackageName())));
        }
    }

    private boolean hasAccess() {
        String flat = Settings.Secure.getString(getContentResolver(), "enabled_notification_listeners");
        String me = new ComponentName(this, NotifRelayService.class).flattenToString();
        return flat != null && flat.contains(me);
    }

    @SuppressWarnings("deprecation")
    private int version() {
        try {
            android.content.pm.PackageInfo pi = getPackageManager().getPackageInfo(getPackageName(), 0);
            return Build.VERSION.SDK_INT >= 28 ? (int) pi.getLongVersionCode() : pi.versionCode;
        } catch (PackageManager.NameNotFoundException e) {
            return 0;
        }
    }

    private void note(LinearLayout col, String text) {
        TextView n = new TextView(this);
        n.setText(text);
        n.setTextSize(14);
        n.setTextColor(getColor(R.color.bar_fg));
        n.setPadding(0, dp(8), 0, 0);
        col.addView(n);
    }

    private LinearLayout.LayoutParams blp(int top) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        p.topMargin = top;
        return p;
    }

    private int dp(int v) {
        return (int) (v * getResources().getDisplayMetrics().density + 0.5f);
    }
}
