package dev.stormovar.homeupnext;

import android.app.Activity;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowInsets;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.text.DateFormat;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.HashSet;
import java.util.Iterator;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import dev.stormovar.homeupnext.ui.M3;
import dev.stormovar.homeupnext.ui.Page;

/**
 * Global backup: writes every feature's settings, plus the main screen's master switch, to one
 * JSON file the user picks (Storage Access Framework, so Downloads, Drive or anywhere else), and
 * restores them from such a file. Survives reinstalls and moves to a new phone.
 */
public class BackupActivity extends Activity {

    /** Every settings file that belongs in a backup. Debug status and logs stay out. */
    static final String[] FILES = {"unlock", "appopen", "cylinder", "gravitation", "taskchanger", "mediaoutput", "home"};
    /** Keys that describe this phone's backups rather than a setting. */
    static final String LAST_BACKUP = "last_backup", LAST_RESTORE = "last_restore";
    private static final String FORMAT = "homeupnext-backup";
    private static final int REQ_SAVE = 1, REQ_OPEN = 2;

    private M3.Colors col;
    private SharedPreferences home;
    private TextView status;

    @Override
    protected void onCreate(Bundle state) {
        requestWindowFeature(Window.FEATURE_NO_TITLE);
        super.onCreate(state);
        col = new M3.Colors(this);
        home = getSharedPreferences("home", MODE_PRIVATE);
        Window w = getWindow();
        w.setDecorFitsSystemWindows(false);
        w.setStatusBarColor(Color.TRANSPARENT);
        w.setNavigationBarColor(Color.TRANSPARENT);
        if (Build.VERSION.SDK_INT >= 29) w.setNavigationBarContrastEnforced(false);
        w.getDecorView().setBackgroundColor(col.surface);

        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);

        content.addView(Page.header(this, col, "Back up and restore"));
        TextView sub = M3.text(this, "Save the settings of every feature, and whether HomeUp Next is on, to one file. "
                + "Restore it after a reinstall or on another phone.", 15, 400, col.onSurfaceVariant);
        sub.setLineSpacing(0, 1.2f);
        sub.setPadding(dp(8), 0, dp(16), 0);
        content.addView(sub);

        content.addView(action("Back up to a file", "Choose where to save it: Downloads, Drive, anywhere",
                col.primaryContainer, col.onPrimaryContainer, true, this::pickSave), lp(20));
        content.addView(action("Restore from a file", "Replaces all current settings with the backup's",
                col.surfaceContainerHigh, col.onSurface, false, this::pickOpen), lp(4));

        status = M3.text(this, "", 14, 500, col.onSurfaceVariant);
        status.setLineSpacing(0, 1.25f);
        status.setPadding(dp(8), 0, dp(8), 0);
        content.addView(status, lp(20));

        TextView foot = M3.text(this, "After a restore, force stop One UI Home so it picks up every change.",
                13, 400, col.onSurfaceVariant);
        foot.setGravity(Gravity.CENTER);
        foot.setLineSpacing(0, 1.25f);
        content.addView(foot, lp(28));

        ScrollView sv = new ScrollView(this);
        sv.setBackgroundColor(col.surface);
        sv.setClipToPadding(false);
        sv.addView(content, new ViewGroup.LayoutParams(-1, -2));
        int side = dp(16);
        sv.setOnApplyWindowInsetsListener((v, in) -> {
            android.graphics.Insets b = in.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
            content.setPadding(side + b.left, b.top + dp(12), side + b.right, b.bottom + dp(32));
            return WindowInsets.CONSUMED;
        });
        setContentView(sv);
        showStatus(null);
    }

    private View action(String label, String hint, int bgColor, int fg, boolean first, Runnable run) {
        LinearLayout b = new LinearLayout(this);
        b.setOrientation(LinearLayout.VERTICAL);
        b.setPadding(dp(24), dp(22), dp(24), dp(22));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(bgColor);
        bg.setCornerRadii(M3.groupRadii(dp(28), dp(8), first, !first));
        b.setBackground(bg);
        b.addView(M3.text(this, label, 19, 700, fg));
        TextView h = M3.text(this, hint, 14, 400, M3.alpha(fg, 0.75f));
        h.setPadding(0, dp(6), 0, 0);
        b.addView(h);
        b.setOnClickListener(v -> {
            M3.tick(v);
            run.run();
        });
        return b;
    }

    // ---- pickers ----------------------------------------------------------------------------------

    private void pickSave() {
        String name = "HomeUp-Next-backup-" + new SimpleDateFormat("yyyy-MM-dd-HHmm", Locale.US).format(new Date()) + ".json";
        Intent i = new Intent(Intent.ACTION_CREATE_DOCUMENT)
                .addCategory(Intent.CATEGORY_OPENABLE).setType("application/json")
                .putExtra(Intent.EXTRA_TITLE, name);
        startActivityForResult(i, REQ_SAVE);
    }

    private void pickOpen() {
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                // Some file managers tag .json as text or octet-stream.
                .setType("*/*").putExtra(Intent.EXTRA_MIME_TYPES,
                        new String[]{"application/json", "text/plain", "application/octet-stream"});
        startActivityForResult(i, REQ_OPEN);
    }

    @Override
    protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (res != RESULT_OK || data == null || data.getData() == null) return;
        Uri uri = data.getData();
        try {
            if (req == REQ_SAVE) {
                save(uri);
                home.edit().putLong(LAST_BACKUP, System.currentTimeMillis()).apply();
                showStatus("Backed up.");
            } else if (req == REQ_OPEN) {
                int n = restore(uri);
                home.edit().putLong(LAST_RESTORE, System.currentTimeMillis()).apply();
                showStatus("Restored " + n + " settings.");
            }
            M3.confirm(status);
        } catch (Exception e) {
            showStatus((req == REQ_SAVE ? "Backup failed: " : "Restore failed: ") + e.getMessage());
        }
    }

    // ---- file format ------------------------------------------------------------------------------

    private void save(Uri uri) throws Exception {
        JSONObject root = new JSONObject();
        root.put("format", FORMAT);
        root.put("version", 1);
        root.put("app", getPackageManager().getPackageInfo(getPackageName(), 0).versionName);
        root.put("created", System.currentTimeMillis());
        JSONObject files = new JSONObject();
        for (String f : FILES) {
            JSONObject entries = new JSONObject();
            for (Map.Entry<String, ?> e : getSharedPreferences(f, MODE_PRIVATE).getAll().entrySet()) {
                if (isLocal(f, e.getKey())) continue;
                JSONObject v = encode(e.getValue());
                if (v != null) entries.put(e.getKey(), v);
            }
            files.put(f, entries);
        }
        root.put("settings", files);
        try (OutputStream out = getContentResolver().openOutputStream(uri, "wt")) {
            if (out == null) throw new IllegalStateException("can't write the file");
            out.write(root.toString(2).getBytes(StandardCharsets.UTF_8));
        }
    }

    /** Replaces each file's settings with the backup's. Files the backup lacks stay as they are. */
    private int restore(Uri uri) throws Exception {
        String text;
        try (InputStream in = getContentResolver().openInputStream(uri)) {
            if (in == null) throw new IllegalStateException("can't read the file");
            ByteArrayOutputStream buf = new ByteArrayOutputStream();
            byte[] b = new byte[8192];
            for (int n; (n = in.read(b)) > 0; ) buf.write(b, 0, n);
            text = buf.toString("UTF-8");
        }
        JSONObject root = new JSONObject(text);
        if (!FORMAT.equals(root.optString("format"))) throw new IllegalArgumentException("not a HomeUp Next backup");
        JSONObject files = root.getJSONObject("settings");
        int count = 0;
        for (String f : FILES) {
            JSONObject entries = files.optJSONObject(f);
            if (entries == null) continue;
            SharedPreferences sp = getSharedPreferences(f, MODE_PRIVATE);
            SharedPreferences.Editor ed = sp.edit();
            for (String k : sp.getAll().keySet()) if (!isLocal(f, k)) ed.remove(k);
            for (Iterator<String> it = entries.keys(); it.hasNext(); ) {
                String k = it.next();
                if (isLocal(f, k)) continue;
                if (decode(ed, k, entries.getJSONObject(k))) count++;
            }
            ed.commit();
        }
        return count;
    }

    private static boolean isLocal(String file, String key) {
        return "home".equals(file) && (LAST_BACKUP.equals(key) || LAST_RESTORE.equals(key));
    }

    private static JSONObject encode(Object v) throws Exception {
        JSONObject o = new JSONObject();
        if (v instanceof Boolean) o.put("t", "bool");
        else if (v instanceof Integer) o.put("t", "int");
        else if (v instanceof Long) o.put("t", "long");
        else if (v instanceof Float) {
            o.put("t", "float");
            o.put("v", (double) (Float) v);
            return o;
        } else if (v instanceof String) o.put("t", "string");
        else if (v instanceof Set) {
            JSONArray a = new JSONArray();
            for (Object s : (Set<?>) v) a.put(String.valueOf(s));
            o.put("t", "set");
            o.put("v", a);
            return o;
        } else return null;
        o.put("v", v);
        return o;
    }

    private static boolean decode(SharedPreferences.Editor ed, String k, JSONObject o) throws Exception {
        switch (o.getString("t")) {
            case "bool": ed.putBoolean(k, o.getBoolean("v")); return true;
            case "int": ed.putInt(k, o.getInt("v")); return true;
            case "long": ed.putLong(k, o.getLong("v")); return true;
            case "float": ed.putFloat(k, (float) o.getDouble("v")); return true;
            case "string": ed.putString(k, o.getString("v")); return true;
            case "set": {
                JSONArray a = o.getJSONArray("v");
                Set<String> s = new HashSet<>();
                for (int i = 0; i < a.length(); i++) s.add(a.getString(i));
                ed.putStringSet(k, s);
                return true;
            }
            default: return false;
        }
    }

    // ---- status -----------------------------------------------------------------------------------

    private void showStatus(String headline) {
        StringBuilder s = new StringBuilder();
        if (headline != null) s.append(headline).append('\n');
        s.append("Last backup: ").append(when(home.getLong(LAST_BACKUP, 0)));
        long r = home.getLong(LAST_RESTORE, 0);
        if (r > 0) s.append("\nLast restore: ").append(when(r));
        status.setText(s);
    }

    static String when(long t) {
        return t <= 0 ? "never" : DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(new Date(t));
    }

    private LinearLayout.LayoutParams lp(int topDp) {
        LinearLayout.LayoutParams l = new LinearLayout.LayoutParams(-1, -2);
        l.topMargin = dp(topDp);
        return l;
    }

    private int dp(float v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }
}
