package dev.stormovar.homeupnext.gravitation;

import android.animation.ValueAnimator;
import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

import dev.stormovar.homeupnext.ui.M3;
import dev.stormovar.homeupnext.ui.Page;
import dev.stormovar.homeupnext.ui.M3Slider;
import dev.stormovar.homeupnext.ui.M3Switch;

/**
 * Gravitation settings in Material 3 Expressive, like the other HomeUp Next screens: hero, live
 * physics preview (shake, tilt or touch it), master switch, grouped switches and sliders, a button
 * that tries it on the home screen, and reset. Settings are read by One UI Home through
 * {@link PrefsProvider} when the home screen comes back to the front.
 */
public class SettingsActivity extends Activity implements SensorEventListener {

    private SharedPreferences sp;
    private M3.Colors col;
    private PreviewView preview;
    private TextView previewButton, previewOff;
    private View settingsBox;
    private SensorManager sensors;
    /** Rows shown in the header's ⋮ menu instead of on the page (debug, reset). */
    private final List<View> menuRows = new ArrayList<>();
    private final List<Runnable> refreshers = new ArrayList<>();
    private final long[] jolts = new long[3];
    private int joltCount;
    private long lastJolt, lastToggle;

    @Override
    protected void onCreate(Bundle state) {
        requestWindowFeature(Window.FEATURE_NO_TITLE);
        super.onCreate(state);
        sp = getSharedPreferences(Prefs.FILE, MODE_PRIVATE);
        sensors = (SensorManager) getSystemService(SENSOR_SERVICE);
        col = new M3.Colors(this);
        setupWindow();

        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setClipChildren(false);
        content.setClipToPadding(false);

        content.addView(Page.header(this, col, "Gravitation", menuRows));
        content.addView(masterCard(), lp(-1, -2, 0));
        content.addView(buildPreview(), lp(-1, dp(440), 16));

        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setClipChildren(false);
        settingsBox = box;

        box.addView(sectionLabel("Behaviour"));
        List<View> general = new ArrayList<>();
        general.add(switchRow("Shake to unhinge", "Shake again to put the icons back", Prefs.SHAKE, true));
        general.add(switchRow("Finger gravity", "While unhinged, icons are pulled toward your finger. Touches don't swipe pages "
                + "until you shake again or press Home, and only open apps if the option below is on", Prefs.FINGER, true));
        general.add(switchRow("Open apps while unhinged", "Tap a fallen icon to open its app, wherever it has landed. Drags still pull the icons around",
                Prefs.TAP_OPEN, false));
        general.add(switchRow("Spin", "Icons rotate as they roll and collide", Prefs.ROTATE, true));
        box.addView(group(general));

        box.addView(sectionLabel("What falls"));
        List<View> what = new ArrayList<>();
        what.add(switchRow("Dock icons too", "The dock gets its own little box", Prefs.DOCK, true));
        what.add(switchRow("Widgets too", "Widgets fall as big round bodies", Prefs.WIDGETS, false));
        box.addView(group(what));

        box.addView(sectionLabel("Physics"));
        List<View> phys = new ArrayList<>();
        phys.add(slider("Gravity strength", Prefs.STRENGTH, 25, 300, 100, "%",
                v -> v < 100 ? "Floatier than real gravity" : v > 100 ? "Heavier than real gravity" : "Like the iOS tweak"));
        phys.add(slider("Bounciness", Prefs.BOUNCE, 0, 90, 35, "%",
                v -> v == 0 ? "Icons land dead" : "How much icons bounce off each other and the edges"));
        phys.add(slider("Friction", Prefs.FRICTION, 0, 100, 40, "%",
                v -> v == 0 ? "Icons slide like on ice" : "How quickly rolling icons slow down"));
        phys.add(slider("Collision size", Prefs.SIZE, 40, 110, 72, "%",
                v -> "Size of each icon's body, as a share of its cell"));
        phys.add(slider("Shake sensitivity", Prefs.SENSITIVITY, 1, 10, 5, "",
                v -> v <= 3 ? "Needs a hard shake" : v >= 8 ? "A light shake is enough" : "A normal shake"));
        box.addView(group(phys));

        box.addView(sectionLabel("Home screen"));
        List<View> home = new ArrayList<>();
        home.add(actionRow("Try it on the home screen", "Goes home and unhinges the current page without shaking. "
                + "Needs HomeUp Next enabled in Vector with One UI Home in its scope.", this::tryOnHome));
        box.addView(group(home));

        menuRows.add(resetButton());

        TextView foot = M3.text(this, "Changes apply the next time you go to the home screen.\n"
                + "Shake, tilt or touch the preview. It runs the same physics.", 13, 400, col.onSurfaceVariant);
        foot.setGravity(Gravity.CENTER);
        foot.setLineSpacing(0, 1.25f);
        box.addView(foot, lp(-1, -2, 20));

        content.addView(box);

        ScrollView sv = new ScrollView(this);
        sv.setBackgroundColor(col.surface);
        sv.setClipToPadding(false);
        sv.setOverScrollMode(View.OVER_SCROLL_IF_CONTENT_SCROLLS);
        sv.addView(content, new ViewGroup.LayoutParams(-1, -2));
        int side = dp(16);
        sv.setOnApplyWindowInsetsListener((v, in) -> {
            android.graphics.Insets b = in.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
            content.setPadding(side + b.left, b.top + dp(12), side + b.right, b.bottom + dp(32));
            return WindowInsets.CONSUMED;
        });
        setContentView(sv);
        preview.setPrefs(Prefs.from(sp));
        updateEnabled(false);
    }

    private void setupWindow() {
        Window w = getWindow();
        w.setDecorFitsSystemWindows(false);
        w.setStatusBarColor(Color.TRANSPARENT);
        w.setNavigationBarColor(Color.TRANSPARENT);
        if (Build.VERSION.SDK_INT >= 29) w.setNavigationBarContrastEnforced(false);
        w.getDecorView().setBackgroundColor(col.surface);
        WindowInsetsController c = w.getInsetsController();
        if (c != null) {
            int light = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
                    | WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS;
            c.setSystemBarsAppearance(col.dark ? 0 : light, light);
        }
    }

    private TextView sectionLabel(String s) {
        return Page.sectionLabel(this, col, s);
    }

    // ---- preview --------------------------------------------------------------------------------

    private View buildPreview() {
        FrameLayout frame = new FrameLayout(this);
        frame.setBackground(M3.rounded(col.surfaceContainerHighest, dp(40)));
        frame.setClipToOutline(true);

        preview = new PreviewView(this);
        FrameLayout.LayoutParams pl = new FrameLayout.LayoutParams(-1, -1);
        pl.setMargins(dp(14), dp(18), dp(14), dp(84));
        frame.addView(preview, pl);

        previewButton = M3.text(this, "", 16, 700, col.onPrimary);
        previewButton.setGravity(Gravity.CENTER);
        previewButton.setPadding(dp(26), 0, dp(26), 0);
        GradientDrawable bg = M3.rounded(col.primary, dp(28));
        previewButton.setBackground(bg);
        previewButton.setClickable(true);
        M3.pressMorph(previewButton, bg, dp(28), dp(12));
        previewButton.setOnClickListener(v -> {
            M3.confirm(v);
            togglePreview();
        });
        FrameLayout.LayoutParams bl = new FrameLayout.LayoutParams(-2, dp(56), Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        bl.bottomMargin = dp(16);
        frame.addView(previewButton, bl);
        updatePreviewButton();

        previewOff = M3.text(this, "Off", 15, 700, col.onSurface);
        previewOff.setPadding(dp(16), dp(8), dp(16), dp(8));
        previewOff.setBackground(M3.rounded(col.surfaceContainerHighest, dp(50)));
        FrameLayout.LayoutParams ol = new FrameLayout.LayoutParams(-2, -2, Gravity.TOP | Gravity.END);
        ol.setMargins(0, dp(16), dp(16), 0);
        frame.addView(previewOff, ol);
        return frame;
    }

    private void togglePreview() {
        preview.toggle();
        updatePreviewButton();
    }

    private void updatePreviewButton() {
        previewButton.setText(preview.isActive() ? "Put icons back" : "Unhinge preview");
    }

    // ---- master switch --------------------------------------------------------------------------

    private View masterCard() {
        Page.MasterPill pill = new Page.MasterPill(this, col);
        pill.set(sp.getBoolean(Prefs.ENABLED, true), false);
        refreshers.add(() -> pill.set(sp.getBoolean(Prefs.ENABLED, true), true));
        pill.setListener(on -> {
            sp.edit().putBoolean(Prefs.ENABLED, on).apply();
            changed();
            updateEnabled(true);
        });
        return pill;
    }

    private void updateEnabled(boolean animate) {
        boolean on = sp.getBoolean(Prefs.ENABLED, true);
        float a = on ? 1f : 0.55f;
        if (animate) settingsBox.animate().alpha(a).setDuration(220).start();
        else settingsBox.setAlpha(a);
        previewOff.animate().alpha(on ? 0f : 1f).scaleX(on ? 0.8f : 1f)
                .scaleY(on ? 0.8f : 1f).setDuration(animate ? 220 : 0).start();
    }

    // ---- rows -----------------------------------------------------------------------------------

    interface Hint { String of(int v); }

    private View group(List<View> rows) {
        return Page.group(this, col, rows);
    }

    private View slider(String label, String key, int min, int max, int def, String unit, Hint hint) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(20), dp(18), dp(16), dp(10));
        box.setBackground(M3.rounded(col.surfaceContainerHigh, dp(8)));

        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout texts = new LinearLayout(this);
        texts.setOrientation(LinearLayout.VERTICAL);
        TextView t = M3.text(this, label, 17, 600, col.onSurface);
        TextView h = M3.text(this, "", 13, 400, col.onSurfaceVariant);
        h.setPadding(0, dp(4), dp(8), 0);
        texts.addView(t);
        texts.addView(h);
        top.addView(texts, new LinearLayout.LayoutParams(0, -2, 1f));
        TextView badge = M3.text(this, "", 15, 700, col.onPrimaryContainer);
        badge.setPadding(dp(14), dp(8), dp(14), dp(8));
        badge.setBackground(M3.rounded(col.primaryContainer, dp(50)));
        top.addView(badge);
        box.addView(top);

        M3Slider sb = new M3Slider(this, col);
        sb.setMax(max - min);
        sb.setDefaultProgress(def - min);
        Runnable labels = () -> {
            int v = sp.getInt(key, def);
            badge.setText(v + unit);
            h.setText(hint.of(v));
            box.setContentDescription(label + ", " + v + unit);
        };
        sb.setProgress(sp.getInt(key, def) - min, false);
        labels.run();
        refreshers.add(() -> {
            sb.setProgress(sp.getInt(key, def) - min, true);
            labels.run();
        });
        sb.setListener(new M3Slider.Listener() {
            @Override
            public void onChange(int p) {
                sp.edit().putInt(key, p + min).apply();
                labels.run();
                preview.setPrefs(Prefs.from(sp));
            }

            @Override
            public void onRelease() {
                badge.setScaleX(1.12f);
                badge.setScaleY(1.12f);
                M3.Spring s = new M3.Spring(0.5f, 600f);
                badge.animate().scaleX(1f).scaleY(1f).setInterpolator(s).setDuration(s.durationMs).start();
                changed();
            }
        });
        LinearLayout.LayoutParams sl = lp(-1, -2, 6);
        sl.leftMargin = -dp(4);
        box.addView(sb, sl);
        return Page.valueRow(this, col, label, box, badge);
    }

    private View switchRow(String label, String hint, String key, boolean def) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(20), dp(18), dp(18), dp(18));
        row.setBackground(M3.rounded(col.surfaceContainerHigh, dp(8)));
        LinearLayout texts = new LinearLayout(this);
        texts.setOrientation(LinearLayout.VERTICAL);
        texts.addView(M3.text(this, label, 17, 600, col.onSurface));
        TextView h = M3.text(this, hint, 13, 400, col.onSurfaceVariant);
        h.setPadding(0, dp(4), dp(8), 0);
        texts.addView(h);
        row.addView(texts, new LinearLayout.LayoutParams(0, -2, 1f));
        M3Switch sw = new M3Switch(this, col);
        row.addView(sw);
        sw.setOn(sp.getBoolean(key, def), false);
        row.setStateDescription(sp.getBoolean(key, def) ? "On" : "Off");
        row.setContentDescription(label);
        refreshers.add(() -> {
            sw.setOn(sp.getBoolean(key, def), true);
            row.setStateDescription(sp.getBoolean(key, def) ? "On" : "Off");
        });
        sw.setListener(on -> {
            sp.edit().putBoolean(key, on).apply();
            row.setStateDescription(on ? "On" : "Off");
            changed();
        });
        row.setOnClickListener(v -> sw.toggle());
        hookPress(row, null, 0, 0, sw);
        return row;
    }

    private void hookPress(View row, GradientDrawable bg, float rest, float pressed, M3Switch sw) {
        View.OnTouchListener morph = bg != null ? M3.morphListener(row, bg, rest, pressed) : null;
        row.setOnTouchListener((v, e) -> {
            int a = e.getActionMasked();
            if (a == MotionEvent.ACTION_DOWN) sw.setPressedLook(true);
            else if (a == MotionEvent.ACTION_UP || a == MotionEvent.ACTION_CANCEL) sw.setPressedLook(false);
            if (morph != null) morph.onTouch(v, e);
            return false;
        });
    }

    private View actionRow(String label, String hint, Runnable action) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.VERTICAL);
        row.setPadding(dp(20), dp(18), dp(18), dp(18));
        row.setBackground(M3.rounded(col.surfaceContainerHigh, dp(8)));
        row.addView(M3.text(this, label, 17, 600, col.primary));
        TextView h = M3.text(this, hint, 13, 400, col.onSurfaceVariant);
        h.setPadding(0, dp(4), dp(8), 0);
        row.addView(h);
        row.setClickable(true);
        row.setOnClickListener(v -> {
            M3.confirm(v);
            action.run();
        });
        return row;
    }

    private View resetButton() {
        TextView b = M3.text(this, "↺  Reset to defaults", 17, 700, col.onSecondaryContainer);
        b.setGravity(Gravity.CENTER);
        GradientDrawable bg = M3.rounded(col.secondaryContainer, dp(32));
        b.setBackground(bg);
        b.setClickable(true);
        M3.pressMorph(b, bg, dp(32), dp(14));
        b.setOnClickListener(v -> {
            M3.confirm(v);
            sp.edit().clear().apply();
            for (Runnable r : refreshers) r.run();
            changed();
            updateEnabled(true);
        });
        return b;
    }

    private void changed() {
        preview.setPrefs(Prefs.from(sp));
    }

    private void tryOnHome() {
        Intent home = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        startActivity(home);
        Context app = getApplicationContext();
        new Handler(Looper.getMainLooper()).postDelayed(() ->
                app.sendBroadcast(new Intent(Prefs.ACTION_TOGGLE).setPackage(Prefs.LAUNCHER)), 700);
    }

    // ---- shake detection for the preview ---------------------------------------------------------

    @Override
    protected void onResume() {
        super.onResume();
        Sensor acc = sensors.getDefaultSensor(Sensor.TYPE_ACCELEROMETER);
        if (acc != null) sensors.registerListener(this, acc, SensorManager.SENSOR_DELAY_GAME);
    }

    @Override
    protected void onPause() {
        sensors.unregisterListener(this);
        super.onPause();
    }

    @Override
    public void onSensorChanged(SensorEvent e) {
        float x = e.values[0], y = e.values[1], z = e.values[2];
        preview.setSensor(x, y, getDisplay() == null ? 0 : getDisplay().getRotation());
        Prefs p = Prefs.from(sp);
        if (!p.shake) return;
        float jolt = Math.abs((float) Math.sqrt(x * x + y * y + z * z) - SensorManager.GRAVITY_EARTH);
        long now = SystemClock.uptimeMillis();
        if (jolt > p.shakeThreshold() && now - lastJolt > 90) {
            lastJolt = now;
            jolts[joltCount % jolts.length] = now;
            joltCount++;
            long oldest = jolts[joltCount % jolts.length];
            if (joltCount >= jolts.length && now - oldest < 1000 && now - lastToggle > 1500) {
                joltCount = 0;
                lastToggle = now;
                togglePreview();
            }
        }
    }

    @Override
    public void onAccuracyChanged(Sensor s, int a) {
    }

    private LinearLayout.LayoutParams lp(int w, int h, int topDp) {
        LinearLayout.LayoutParams l = new LinearLayout.LayoutParams(w, h);
        l.topMargin = dp(topDp);
        return l;
    }

    private int dp(float v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }
}
