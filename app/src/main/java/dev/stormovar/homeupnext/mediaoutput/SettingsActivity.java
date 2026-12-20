package dev.stormovar.homeupnext.mediaoutput;

import android.app.Activity;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.os.Build;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

import dev.stormovar.homeupnext.ui.M3;
import dev.stormovar.homeupnext.ui.M3Slider;
import dev.stormovar.homeupnext.ui.M3Switch;
import dev.stormovar.homeupnext.ui.Page;

/**
 * Media output settings: master switch, the popup card and its player, and the panel's colours and
 * opacity. The hook inside SystemUI reads them through {@link SettingsProvider} the next time the
 * panel or card opens.
 */
public class SettingsActivity extends Activity {

    private SharedPreferences sp;
    private M3.Colors col;
    private final List<Runnable> refreshers = new ArrayList<>();
    /** Rows shown in the header's menu instead of on the page (debug, reset). */
    private final List<View> menuRows = new ArrayList<>();
    private View settingsBox;

    @Override
    protected void onCreate(Bundle state) {
        requestWindowFeature(Window.FEATURE_NO_TITLE);
        super.onCreate(state);
        sp = getSharedPreferences(SettingsProvider.PREFS, MODE_PRIVATE);
        col = new M3.Colors(this);
        setupWindow();

        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.addView(Page.header(this, col, "Media output", menuRows));
        content.addView(masterPill(), lp(0));

        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        settingsBox = box;

        box.addView(Page.sectionLabel(this, col, "Popup card"));
        List<View> card = new ArrayList<>();
        card.add(switchRow("Open as popup card", "The player's output button and the Media output button open "
                + "the same card Wi-Fi and Bluetooth use", "card", true));
        card.add(switchRow("Player on top of the card", "Album art and controls above the device list. "
                + "Off shows One UI's own player", "listOnly", true));
        card.add(switchRow("Rounded player bottom", "Off cuts the player off square above the list",
                "playerRound", true));
        card.add(slider("Bottom roundness", "playerRadiusDp", 0, 40, 22, " dp",
                v -> "Radius of the player's bottom corners"));
        box.addView(Page.group(this, col, card));

        box.addView(Page.sectionLabel(this, col, "Colour style"));
        List<View> look = new ArrayList<>();
        look.add(switchRow("Accent colour", "Tint the controls and the selected device", "accent", false));
        look.add(slider("Accent hue", "accentHue", 0, 359, 210, "°", v -> "Hue of the accent"));
        look.add(slider("Selected row highlight", "rowAlpha", 0, 60, Config.STOCK_ROW_ALPHA, " %",
                v -> v == Config.STOCK_ROW_ALPHA ? "One UI's own" : "Fill behind the device in use"));
        box.addView(Page.group(this, col, look));

        box.addView(Page.sectionLabel(this, col, "Full screen panel style"));
        List<View> panel = new ArrayList<>();
        panel.add(slider("Panel opacity", "panelAlpha", 20, 100, 100, " %",
                v -> v == 100 ? "One UI's own" : "Fades the whole panel"));
        panel.add(slider("Corner radius", "radiusDp", 0, 48, 0, " dp",
                v -> v == 0 ? "One UI's own. Only applies to the floating panel" : "Floating panel corners"));
        box.addView(Page.group(this, col, panel));

        TextView foot = M3.text(this, "Changes apply the next time you open media output.\n"
                + "Needs System UI in HomeUp Next's Vector scope.", 13, 400, col.onSurfaceVariant);
        foot.setGravity(Gravity.CENTER);
        foot.setLineSpacing(0, 1.25f);
        box.addView(foot, lp(20));
        content.addView(box);

        menuRows.add(switchRow("Debug log", "Logs each open to the Vector log", "debug", false));
        menuRows.add(resetRow());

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
        updateEnabled(false);
    }

    @Override
    protected void onResume() {
        super.onResume();
        for (Runnable r : refreshers) r.run();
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

    private View masterPill() {
        Page.MasterPill pill = new Page.MasterPill(this, col);
        pill.set(sp.getBoolean("enabled", true), false);
        refreshers.add(() -> pill.set(sp.getBoolean("enabled", true), true));
        pill.setListener(on -> {
            sp.edit().putBoolean("enabled", on).apply();
            updateEnabled(true);
        });
        return pill;
    }

    /** With the feature off its options fade back. */
    private void updateEnabled(boolean animate) {
        float alpha = sp.getBoolean("enabled", true) ? 1f : 0.45f;
        if (animate) settingsBox.animate().alpha(alpha).setDuration(200).start();
        else settingsBox.setAlpha(alpha);
    }

    private interface Hint {
        String of(int v);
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
        });
        sw.setOnClickListener(v -> sw.toggle());
        row.setOnClickListener(v -> sw.toggle());
        return row;
    }

    private View slider(String label, String key, int min, int max, int def, String unit, Hint hint) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(20), dp(18), dp(16), dp(10));

        LinearLayout top = new LinearLayout(this);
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
            }

            @Override
            public void onRelease() {
            }
        });
        box.addView(sb, lp(6));
        return Page.valueRow(this, col, label, box, badge);
    }

    private View resetRow() {
        TextView b = M3.text(this, "↺  Reset to defaults", 17, 700, col.onSecondaryContainer);
        b.setOnClickListener(v -> {
            M3.confirm(v);
            sp.edit().clear().apply();
            for (Runnable r : refreshers) r.run();
            updateEnabled(true);
        });
        return b;
    }

    private LinearLayout.LayoutParams lp(int topDp) {
        LinearLayout.LayoutParams l = new LinearLayout.LayoutParams(-1, -2);
        l.topMargin = dp(topDp);
        return l;
    }

    private int dp(float v) {
        return Math.round(M3.dp(this, v));
    }
}
