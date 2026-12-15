package dev.stormovar.homeupnext.taskchanger;

import android.animation.ValueAnimator;
import android.app.Activity;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Bundle;
import android.text.format.DateUtils;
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
import dev.stormovar.homeupnext.ui.M3Slider;
import dev.stormovar.homeupnext.ui.M3Switch;
import dev.stormovar.homeupnext.ui.ReplayButton;

/**
 * Task changer settings, in the same Material 3 Expressive look as the other HomeUp Next screens:
 * hero, a live preview you can drag, master switch, style and opening pickers, effect sliders,
 * what the hook found in One UI Home, and reset.
 */
public class SettingsActivity extends Activity {

    private SharedPreferences sp, status;
    private M3.Colors col;
    private PreviewView preview;
    private TextView previewOff, statusText;
    private View settingsBox;
    private final List<Runnable> refreshers = new ArrayList<>();

    @Override
    protected void onCreate(Bundle state) {
        requestWindowFeature(Window.FEATURE_NO_TITLE);
        super.onCreate(state);
        sp = getSharedPreferences(Config.FILE, MODE_PRIVATE);
        status = getSharedPreferences(Config.STATUS_FILE, MODE_PRIVATE);
        col = new M3.Colors(this);
        setupWindow();

        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setClipChildren(false);
        content.setClipToPadding(false);

        content.addView(hero());
        content.addView(buildPreview(), lp(-1, dp(400), 20));
        content.addView(masterCard(), lp(-1, -2, 12));

        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setClipChildren(false);
        settingsBox = box;

        box.addView(sectionLabel("Style"));
        box.addView(picker(Config.STYLE, Fx.COVER_FLOW, Fx.STYLE_NAMES, Fx.STYLE_HINTS, null));

        box.addView(sectionLabel("Opening"));
        box.addView(picker(Config.OPEN, Fx.OPEN_SPREAD, Fx.OPEN_NAMES, Fx.OPEN_HINTS, () -> preview.replay()));

        box.addView(sectionLabel("Swipe to close"));
        box.addView(picker(Config.CLOSE, Fx.CLOSE_SHRINK, Fx.CLOSE_NAMES, Fx.CLOSE_HINTS, () -> preview.demoClose()));

        box.addView(sectionLabel("Effects"));
        List<View> fx = new ArrayList<>();
        fx.add(slider("Intensity", Config.INTENSITY, 25, 200, 100, "%",
                v -> v < 100 ? "Subtler than the default" : v > 100 ? "Stronger than the default" : "How far the style goes"));
        fx.add(slider("Dim side cards", Config.DIM, 0, 80, 25, "%",
                v -> v == 0 ? "All cards stay bright" : "Cards darken as they move away from the middle"));
        fx.add(slider("Blur side cards", Config.BLUR, 0, 24, 0, " dp",
                v -> v == 0 ? "No blur" : "Only the middle card stays sharp"));
        fx.add(switchRow("Swing with the swipe", "Cards hang from a pin and swing as you scroll, then settle",
                Config.SWAY, false));
        fx.add(switchRow("Black and white side cards", "Colour drains from cards away from the middle", Config.MONO, false));
        fx.add(switchRow("Move icons with their cards", "App icons and labels above a card follow its style",
                Config.SATELLITES, true));
        box.addView(group(fx));

        box.addView(sectionLabel("One UI Home"));
        List<View> home = new ArrayList<>();
        home.add(statusRow());
        home.add(switchRow("Debug log", "Writes what the task changer looks like to the Vector log each time it opens "
                + "(prefix TaskFx:), and every card's position each frame to logcat (tag TaskFx)", Config.DEBUG, false));
        box.addView(group(home));

        box.addView(resetButton(), lp(-1, dp(64), 28));

        TextView foot = M3.text(this, "Works on top of any Home Up layout (Tilt stack, Grid, Vertical list, Slim list) and "
                + "One UI's default. Changes apply the next time the task changer opens.\nDrag the preview to scroll it, or swipe its middle card up to try the close effect.",
                13, 400, col.onSurfaceVariant);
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
        changed();
        updateEnabled(false);
    }

    @Override
    protected void onResume() {
        super.onResume();
        refreshStatus();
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

    private View hero() {
        LinearLayout h = new LinearLayout(this);
        h.setOrientation(LinearLayout.VERTICAL);
        h.setPadding(dp(8), dp(28), dp(8), 0);
        String version = "";
        try {
            version = " · v" + getPackageManager().getPackageInfo(getPackageName(), 0).versionName;
        } catch (Exception ignored) {
        }
        TextView chip = M3.text(this, "HomeUp Next" + version, 13, 600, col.onTertiaryContainer);
        chip.setPadding(dp(14), dp(8), dp(14), dp(8));
        chip.setBackground(M3.rounded(col.tertiaryContainer, dp(50)));
        h.addView(chip, new LinearLayout.LayoutParams(-2, -2));
        TextView title = M3.text(this, "Task changer", 46, 800, col.onSurface);
        title.setSingleLine(true);
        title.setLetterSpacing(-0.03f);
        title.setPadding(0, dp(18), 0, 0);
        h.addView(title);
        TextView sub = M3.text(this, "New styles, opening animations and depth effects for the recent apps cards, "
                + "on top of One UI's and Home Up's own layouts.", 17, 400, col.onSurfaceVariant);
        sub.setLineSpacing(0, 1.2f);
        sub.setPadding(0, dp(12), dp(24), 0);
        h.addView(sub);
        return h;
    }

    private TextView sectionLabel(String s) {
        TextView t = M3.text(this, s, 22, 700, col.primary);
        t.setPadding(dp(8), dp(36), dp(8), dp(14));
        return t;
    }

    // ---- preview --------------------------------------------------------------------------------

    private View buildPreview() {
        FrameLayout frame = new FrameLayout(this);
        frame.setBackground(M3.rounded(col.surfaceContainerHighest, dp(40)));
        frame.setClipToOutline(true);

        preview = new PreviewView(this);
        frame.addView(preview, new FrameLayout.LayoutParams(-1, -1));

        ReplayButton replay = new ReplayButton(this, col.primary, col.onPrimary);
        replay.setContentDescription("Replay the opening animation");
        replay.setOnClickListener(v -> {
            M3.confirm(v);
            preview.replay();
        });
        FrameLayout.LayoutParams rl = new FrameLayout.LayoutParams(dp(56), dp(56), Gravity.BOTTOM | Gravity.END);
        rl.setMargins(0, 0, dp(16), dp(16));
        frame.addView(replay, rl);

        previewOff = M3.text(this, "Off", 15, 700, col.onSurface);
        previewOff.setPadding(dp(16), dp(8), dp(16), dp(8));
        previewOff.setBackground(M3.rounded(col.surfaceContainerHigh, dp(50)));
        FrameLayout.LayoutParams ol = new FrameLayout.LayoutParams(-2, -2, Gravity.TOP | Gravity.END);
        ol.setMargins(0, dp(16), dp(16), 0);
        frame.addView(previewOff, ol);
        return frame;
    }

    // ---- master switch --------------------------------------------------------------------------

    private View masterCard() {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(24), dp(22), dp(20), dp(22));
        boolean en = sp.getBoolean(Config.ENABLED, true);
        GradientDrawable bg = M3.rounded(en ? col.primaryContainer : col.surfaceContainerHighest, dp(32));
        row.setBackground(bg);
        LinearLayout texts = new LinearLayout(this);
        texts.setOrientation(LinearLayout.VERTICAL);
        TextView title = M3.text(this, "Use task changer effects", 20, 700, col.onSurface);
        TextView sub = M3.text(this, "", 14, 400, col.onSurfaceVariant);
        sub.setPadding(0, dp(6), 0, 0);
        texts.addView(title);
        texts.addView(sub);
        row.addView(texts, new LinearLayout.LayoutParams(0, -2, 1f));
        M3Switch sw = new M3Switch(this, col);
        row.addView(sw);
        final int[] curBg = {en ? col.primaryContainer : col.surfaceContainerHighest};
        final ValueAnimator[] colorAnim = {null};
        Runnable paint = () -> {
            boolean on = sp.getBoolean(Config.ENABLED, true);
            title.setTextColor(on ? col.onPrimaryContainer : col.onSurface);
            sub.setTextColor(on ? M3.alpha(col.onPrimaryContainer, 0.8f) : col.onSurfaceVariant);
            sub.setText(on ? "On · " + Fx.STYLE_NAMES[clampIdx(sp.getInt(Config.STYLE, Fx.COVER_FLOW), Fx.STYLE_NAMES)]
                    + " style" : "Off · cards look the way One UI draws them");
            row.setStateDescription(on ? "On" : "Off");
            int from = curBg[0], to = on ? col.primaryContainer : col.surfaceContainerHighest;
            if (colorAnim[0] != null) colorAnim[0].cancel();
            colorAnim[0] = M3.spring(0f, 1f, M3.EFFECTS_DAMPING, 400f, p -> {
                curBg[0] = M3.mix(from, to, p);
                bg.setColor(curBg[0]);
            });
        };
        sw.setOn(en, false);
        paint.run();
        refreshers.add(() -> {
            sw.setOn(sp.getBoolean(Config.ENABLED, true), true);
            paint.run();
        });
        sw.setListener(on -> {
            sp.edit().putBoolean(Config.ENABLED, on).apply();
            paint.run();
            changed();
            updateEnabled(true);
        });
        row.setOnClickListener(v -> sw.toggle());
        hookPress(row, bg, dp(32), dp(20), sw);
        return row;
    }

    private void updateEnabled(boolean animate) {
        boolean on = sp.getBoolean(Config.ENABLED, true);
        float a = on ? 1f : 0.55f;
        if (animate) settingsBox.animate().alpha(a).setDuration(220).start();
        else settingsBox.setAlpha(a);
        previewOff.animate().alpha(on ? 0f : 1f).scaleX(on ? 0.8f : 1f)
                .scaleY(on ? 0.8f : 1f).setDuration(animate ? 220 : 0).start();
    }

    private static int clampIdx(int i, String[] arr) {
        return Math.max(0, Math.min(arr.length - 1, i));
    }

    // ---- pickers --------------------------------------------------------------------------------

    /** Tiles, two per row; the chosen one is filled. */
    private View picker(String key, int def, String[] names, String[] hints, Runnable onPick) {
        LinearLayout g = new LinearLayout(this);
        g.setOrientation(LinearLayout.VERTICAL);
        List<Runnable> paints = new ArrayList<>();
        int rows = (names.length + 1) / 2;
        for (int r = 0; r < rows; r++) {
            LinearLayout line = new LinearLayout(this);
            line.setOrientation(LinearLayout.HORIZONTAL);
            for (int cI = 0; cI < 2; cI++) {
                int i = r * 2 + cI;
                LinearLayout.LayoutParams tl = new LinearLayout.LayoutParams(0, -1, 1f);
                if (cI == 1) tl.leftMargin = dp(3);
                if (i >= names.length) {
                    line.addView(new View(this), tl);
                    continue;
                }
                LinearLayout tile = new LinearLayout(this);
                tile.setOrientation(LinearLayout.VERTICAL);
                tile.setPadding(dp(18), dp(16), dp(14), dp(16));
                GradientDrawable bg = new GradientDrawable();
                float outer = dp(28), inner = dp(8);
                boolean top = r == 0, bottom = r == rows - 1;
                float tl0 = top && cI == 0 ? outer : inner, tr = top && (cI == 1 || i == names.length - 1 && cI == 0) ? outer : inner;
                float bl = bottom && cI == 0 ? outer : inner, br = bottom && (cI == 1 || i == names.length - 1) ? outer : inner;
                bg.setCornerRadii(new float[]{tl0, tl0, tr, tr, br, br, bl, bl});
                tile.setBackground(bg);
                TextView name = M3.text(this, names[i], 17, 700, col.onSurface);
                TextView hint = M3.text(this, hints[i], 13, 400, col.onSurfaceVariant);
                hint.setPadding(0, dp(4), 0, 0);
                hint.setLineSpacing(0, 1.12f);
                tile.addView(name);
                tile.addView(hint);
                tile.setClickable(true);
                tile.setContentDescription(names[i] + ". " + hints[i]);
                Runnable paint = () -> {
                    boolean sel = sp.getInt(key, def) == i;
                    bg.setColor(sel ? col.primaryContainer : col.surfaceContainerHigh);
                    name.setTextColor(sel ? col.onPrimaryContainer : col.onSurface);
                    hint.setTextColor(sel ? M3.alpha(col.onPrimaryContainer, 0.8f) : col.onSurfaceVariant);
                    tile.setSelected(sel);
                };
                paints.add(paint);
                paint.run();
                tile.setOnClickListener(v -> {
                    M3.tick(v);
                    sp.edit().putInt(key, i).apply();
                    for (Runnable p : paints) p.run();
                    for (Runnable rr : refreshers) rr.run();
                    changed();
                    if (onPick != null) onPick.run();
                });
                // A little give when pressed; the tile keeps its group shape.
                tile.setOnTouchListener((v, e) -> {
                    int a = e.getActionMasked();
                    float s = a == MotionEvent.ACTION_DOWN ? 0.96f : 1f;
                    if (a == MotionEvent.ACTION_DOWN || a == MotionEvent.ACTION_UP || a == MotionEvent.ACTION_CANCEL) {
                        M3.Spring sp2 = new M3.Spring(M3.FAST_SPATIAL_DAMPING, M3.FAST_SPATIAL_STIFFNESS);
                        v.animate().scaleX(s).scaleY(s).setInterpolator(sp2).setDuration(sp2.durationMs).start();
                    }
                    return false;
                });
                line.addView(tile, tl);
            }
            g.addView(line, lp(-1, -2, r == 0 ? 0 : 3));
        }
        refreshers.add(() -> {
            for (Runnable p : paints) p.run();
        });
        return g;
    }

    // ---- rows -----------------------------------------------------------------------------------

    interface Hint {
        String of(int v);
    }

    private View group(List<View> rows) {
        LinearLayout g = new LinearLayout(this);
        g.setOrientation(LinearLayout.VERTICAL);
        for (int i = 0; i < rows.size(); i++) {
            View r = rows.get(i);
            GradientDrawable bg = (GradientDrawable) r.getBackground();
            bg.setCornerRadii(M3.groupRadii(dp(28), dp(8), i == 0, i == rows.size() - 1));
            g.addView(r, lp(-1, -2, i == 0 ? 0 : 3));
        }
        return g;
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
                changed();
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
        return box;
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

    private View statusRow() {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.VERTICAL);
        row.setPadding(dp(20), dp(18), dp(18), dp(18));
        row.setBackground(M3.rounded(col.surfaceContainerHigh, dp(8)));
        row.addView(M3.text(this, "What One UI Home reported", 17, 600, col.onSurface));
        statusText = M3.text(this, "", 13, 400, col.onSurfaceVariant);
        statusText.setPadding(0, dp(4), dp(8), 0);
        statusText.setLineSpacing(0, 1.15f);
        statusText.setTextIsSelectable(true);
        row.addView(statusText);
        refreshStatus();
        return row;
    }

    private void refreshStatus() {
        if (statusText == null) return;
        String s = status.getString("status", null);
        long at = status.getLong("at", 0);
        if (s == null) {
            statusText.setText("Nothing yet. Enable HomeUp Next in Vector with One UI Home in its scope, force stop "
                    + "One UI Home, then open the task changer with two or more apps in it.");
        } else {
            statusText.setText(s + "\n" + DateUtils.getRelativeTimeSpanString(at) + "\n" + status.getString("chain", ""));
        }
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
            preview.replay();
        });
        return b;
    }

    private void changed() {
        preview.setConfig(Config.from(sp));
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
