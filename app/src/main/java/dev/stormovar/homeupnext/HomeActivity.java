package dev.stormovar.homeupnext;

import android.app.Activity;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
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

import java.util.ArrayList;
import java.util.List;

import dev.stormovar.homeupnext.ui.M3;
import dev.stormovar.homeupnext.ui.M3Switch;

/**
 * HomeUp Next's main screen: one row per feature with its on/off switch. Tapping a row opens that
 * feature's own screen, with its options and live preview. The switch writes the same "enabled"
 * setting as the switch on the feature's screen, so both always agree.
 */
public class HomeActivity extends Activity {

    /** One feature: its settings file (shared with its provider), screen, and texts. */
    private static final class Feature {
        final String prefs, title, on, off;
        final Class<? extends Activity> screen;

        Feature(String prefs, Class<? extends Activity> screen, String title, String on, String off) {
            this.prefs = prefs;
            this.screen = screen;
            this.title = title;
            this.on = on;
            this.off = off;
        }
    }

    private static final Feature[] FEATURES = {
            new Feature("unlock", dev.stormovar.homeupnext.unlock.SettingsActivity.class,
                    "Unlock animation", "Icons fly in, iPhone style, when you unlock",
                    "Off · One UI's own unlock is used"),
            new Feature("appopen", dev.stormovar.homeupnext.appopen.SettingsActivity.class,
                    "App open animation", "Icons fly outward and the home screen blurs as apps open",
                    "Off · One UI's own app opening is used"),
            new Feature("cylinder", dev.stormovar.homeupnext.cylinder.SettingsActivity.class,
                    "Page effects", "Cylinder effects when you swipe between home screen pages",
                    "Off · pages slide normally"),
            new Feature("gravitation", dev.stormovar.homeupnext.gravitation.SettingsActivity.class,
                    "Gravitation", "Shake your phone and the icons fall, tilt and bounce",
                    "Off · shaking does nothing"),
            new Feature("taskchanger", dev.stormovar.homeupnext.taskchanger.SettingsActivity.class,
                    "Task changer", "New styles and opening animations for the recent apps cards",
                    "Off · cards look the way One UI draws them"),
    };

    private M3.Colors col;
    private final List<Runnable> refreshers = new ArrayList<>();

    @Override
    protected void onCreate(Bundle state) {
        requestWindowFeature(Window.FEATURE_NO_TITLE);
        super.onCreate(state);
        col = new M3.Colors(this);
        Window w = getWindow();
        w.setDecorFitsSystemWindows(false);
        w.setStatusBarColor(Color.TRANSPARENT);
        w.setNavigationBarColor(Color.TRANSPARENT);
        if (Build.VERSION.SDK_INT >= 29) w.setNavigationBarContrastEnforced(false);
        w.getDecorView().setBackgroundColor(col.surface);

        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.addView(hero());

        LinearLayout group = new LinearLayout(this);
        group.setOrientation(LinearLayout.VERTICAL);
        for (int i = 0; i < FEATURES.length; i++) {
            LinearLayout.LayoutParams l = new LinearLayout.LayoutParams(-1, -2);
            if (i > 0) l.topMargin = dp(3);
            group.addView(row(FEATURES[i], i == 0, i == FEATURES.length - 1), l);
        }
        LinearLayout.LayoutParams gl = new LinearLayout.LayoutParams(-1, -2);
        gl.topMargin = dp(28);
        content.addView(group, gl);

        TextView foot = M3.text(this, "In Vector, enable HomeUp Next with One UI Home and System Framework "
                + "in its scope, then force stop One UI Home. Tap a feature for its options and preview.",
                13, 400, col.onSurfaceVariant);
        foot.setGravity(Gravity.CENTER);
        foot.setLineSpacing(0, 1.25f);
        LinearLayout.LayoutParams fl = new LinearLayout.LayoutParams(-1, -2);
        fl.topMargin = dp(24);
        content.addView(foot, fl);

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
    }

    @Override
    protected void onResume() {
        super.onResume();
        // A feature's own screen may have changed its switch.
        for (Runnable r : refreshers) r.run();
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
        TextView chip = M3.text(this, "Xposed module" + version, 13, 600, col.onTertiaryContainer);
        chip.setPadding(dp(14), dp(8), dp(14), dp(8));
        chip.setBackground(M3.rounded(col.tertiaryContainer, dp(50)));
        h.addView(chip, new LinearLayout.LayoutParams(-2, -2));

        TextView title = M3.text(this, "HomeUp\nNext", 52, 800, col.onSurface);
        title.setLetterSpacing(-0.03f);
        title.setLineSpacing(0, 0.92f);
        title.setPadding(0, dp(18), 0, 0);
        h.addView(title);

        TextView sub = M3.text(this, "Animations and effects for the One UI home screen, in one app.",
                17, 400, col.onSurfaceVariant);
        sub.setLineSpacing(0, 1.2f);
        sub.setPadding(0, dp(12), dp(24), 0);
        h.addView(sub);
        return h;
    }

    private View row(Feature f, boolean first, boolean last) {
        SharedPreferences p = getSharedPreferences(f.prefs, MODE_PRIVATE);
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(22), dp(20), dp(18), dp(20));
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadii(M3.groupRadii(dp(28), dp(8), first, last));
        row.setBackground(bg);

        LinearLayout texts = new LinearLayout(this);
        texts.setOrientation(LinearLayout.VERTICAL);
        TextView title = M3.text(this, f.title, 19, 700, col.onSurface);
        TextView sub = M3.text(this, "", 14, 400, col.onSurfaceVariant);
        sub.setPadding(0, dp(4), dp(8), 0);
        sub.setLineSpacing(0, 1.15f);
        texts.addView(title);
        texts.addView(sub);
        row.addView(texts, new LinearLayout.LayoutParams(0, -2, 1f));

        // Divider between the text (opens the feature) and the switch (turns it on or off).
        View div = new View(this);
        div.setBackgroundColor(col.outlineVariant);
        LinearLayout.LayoutParams dl = new LinearLayout.LayoutParams(dp(1), dp(36));
        dl.setMarginEnd(dp(16));
        row.addView(div, dl);

        M3Switch sw = new M3Switch(this, col);
        row.addView(sw);

        Runnable paint = () -> {
            boolean on = p.getBoolean("enabled", true);
            bg.setColor(on ? col.primaryContainer : col.surfaceContainerHigh);
            title.setTextColor(on ? col.onPrimaryContainer : col.onSurface);
            sub.setTextColor(on ? M3.alpha(col.onPrimaryContainer, 0.8f) : col.onSurfaceVariant);
            sub.setText(on ? f.on : f.off);
            row.setStateDescription(on ? "On" : "Off");
        };
        sw.setOn(p.getBoolean("enabled", true), false);
        paint.run();
        refreshers.add(() -> {
            sw.setOn(p.getBoolean("enabled", true), false);
            paint.run();
        });
        sw.setListener(on -> {
            p.edit().putBoolean("enabled", on).apply();
            paint.run();
        });
        sw.setOnClickListener(v -> sw.toggle());
        row.setOnClickListener(v -> startActivity(new Intent(this, f.screen)));
        return row;
    }

    private int dp(float v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }
}
