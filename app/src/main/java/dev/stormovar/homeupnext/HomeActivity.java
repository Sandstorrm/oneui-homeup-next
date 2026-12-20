package dev.stormovar.homeupnext;

import android.app.Activity;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowInsets;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

import dev.stormovar.homeupnext.ui.M3;
import dev.stormovar.homeupnext.ui.M3Switch;

/**
 * HomeUp Next's main screen, laid out like Good Lock's Home Up: a big centred title, one master
 * On/Off pill, and a grid of tinted cards, one per feature. A card's switch writes the same
 * "enabled" setting as the switch on the feature's own screen; tapping the card opens that screen.
 *
 * <p>The master switch has no setting of its own in the hooks. Turning it off remembers each
 * feature's state in the "home" prefs file and switches every feature off; turning it on puts
 * the remembered states back. So the hooks keep reading only their own "enabled" flag.
 */
public class HomeActivity extends Activity {

    /** One feature: its settings file (shared with its provider), screen, texts and tint. */
    private static final class Feature {
        final String prefs, title, sub;
        final int icon, hue;
        final Class<? extends Activity> screen;

        Feature(String prefs, Class<? extends Activity> screen, int icon, int hue, String title, String sub) {
            this.prefs = prefs;
            this.screen = screen;
            this.icon = icon;
            this.hue = hue;
            this.title = title;
            this.sub = sub;
        }
    }

    // Accent per card; the card fill is a dark (or, in light mode, pale) shade of it.
    private static final Feature[] FEATURES = {
            new Feature("unlock", dev.stormovar.homeupnext.unlock.SettingsActivity.class,
                    R.drawable.ic_feat_unlock, 0xFF4C82FF,
                    "Unlock animation", "Style · Timing · Fade in"),
            new Feature("appopen", dev.stormovar.homeupnext.appopen.SettingsActivity.class,
                    R.drawable.ic_feat_appopen, 0xFF7B6BFF,
                    "App open animation", "Blur · Zoom · Push · Speed"),
            new Feature("cylinder", dev.stormovar.homeupnext.cylinder.SettingsActivity.class,
                    R.drawable.ic_feat_cylinder, 0xFF19B3A6,
                    "Page effects", "Cylinder effects · Randomize"),
            new Feature("gravitation", dev.stormovar.homeupnext.gravitation.SettingsActivity.class,
                    R.drawable.ic_feat_gravitation, 0xFF5CC93B,
                    "Gravitation", "Shake to unhinge · Physics"),
            new Feature("taskchanger", dev.stormovar.homeupnext.taskchanger.SettingsActivity.class,
                    R.drawable.ic_feat_taskchanger, 0xFFFF5C86,
                    "Task changer", "Layout style · Opening · Swipe to close"),
            new Feature("mediaoutput", dev.stormovar.homeupnext.mediaoutput.SettingsActivity.class,
                    R.drawable.ic_feat_mediaoutput, 0xFF29A8E8,
                    "Media output", "Popup card · Player · Colours"),
            // No switch: opens the global backup screen.
            new Feature(null, BackupActivity.class,
                    R.drawable.ic_feat_backup, 0xFFE0A030,
                    "Back up and restore", "All settings in one file"),
    };

    private static final String HOME = "home", MASTER = "master", SAVED = "saved_";

    private M3.Colors col;
    private SharedPreferences home;
    private final List<Runnable> refreshers = new ArrayList<>();
    private M3Switch masterSwitch;
    private TextView masterLabel;

    @Override
    protected void onCreate(Bundle state) {
        requestWindowFeature(Window.FEATURE_NO_TITLE);
        super.onCreate(state);
        col = new M3.Colors(this);
        home = getSharedPreferences(HOME, MODE_PRIVATE);
        Window w = getWindow();
        w.setDecorFitsSystemWindows(false);
        w.setStatusBarColor(Color.TRANSPARENT);
        w.setNavigationBarColor(Color.TRANSPARENT);
        if (Build.VERSION.SDK_INT >= 29) w.setNavigationBarContrastEnforced(false);
        w.getDecorView().setBackgroundColor(col.surface);

        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        keepNewFeaturesOff();
        content.addView(header());
        content.addView(masterPill(), new LinearLayout.LayoutParams(-1, dp(64)));

        int gap = dp(10);
        LinearLayout row = null;
        for (int i = 0; i < FEATURES.length; i++) {
            boolean wide = i == FEATURES.length - 1 && FEATURES.length % 2 == 1;
            if (row == null || wide) {
                row = new LinearLayout(this);
                row.setOrientation(LinearLayout.HORIZONTAL);
                LinearLayout.LayoutParams rl = new LinearLayout.LayoutParams(-1, -2);
                rl.topMargin = gap;
                content.addView(row, rl);
            }
            LinearLayout.LayoutParams cl = new LinearLayout.LayoutParams(0, -1, 1f);
            if (row.getChildCount() > 0) cl.setMarginStart(gap);
            row.addView(card(FEATURES[i], wide), cl);
            if (row.getChildCount() == 2 || wide) row = null;
        }

        TextView foot = M3.text(this, "In Vector, enable HomeUp Next with One UI Home, System Framework "
                + "and System UI in its scope, then force stop One UI Home (System UI for Media output). "
                + "Tap a card for its options and preview.",
                13, 400, col.onSurfaceVariant);
        foot.setGravity(Gravity.CENTER);
        foot.setLineSpacing(0, 1.25f);
        foot.setPadding(dp(12), 0, dp(12), 0);
        LinearLayout.LayoutParams fl = new LinearLayout.LayoutParams(-1, -2);
        fl.topMargin = dp(24);
        content.addView(foot, fl);

        ScrollView sv = new ScrollView(this);
        sv.setBackgroundColor(col.surface);
        sv.setClipToPadding(false);
        sv.addView(content, new ViewGroup.LayoutParams(-1, -2));
        int side = dp(12);
        sv.setOnApplyWindowInsetsListener((v, in) -> {
            android.graphics.Insets b = in.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
            content.setPadding(side + b.left, b.top, side + b.right, b.bottom + dp(32));
            return WindowInsets.CONSUMED;
        });
        setContentView(sv);
        paintMaster(false);
    }

    @Override
    protected void onResume() {
        super.onResume();
        // A feature's own screen may have turned that feature on while everything was off: then
        // HomeUp Next is on again, and the other features keep the state they have now.
        if (!masterOn() && anyFeatureOn()) {
            SharedPreferences.Editor e = home.edit().putBoolean(MASTER, true);
            for (Feature f : FEATURES) if (f.prefs != null) e.remove(SAVED + f.prefs);
            e.apply();
        }
        paintMaster(false);
        for (Runnable r : refreshers) r.run();
    }

    // ---- header and master switch -----------------------------------------------------------------

    private View header() {
        LinearLayout h = new LinearLayout(this);
        h.setOrientation(LinearLayout.VERTICAL);
        h.setGravity(Gravity.CENTER);
        // Like One UI's big app bar: the title sits in the top third of the screen.
        int height = Math.round(getResources().getDisplayMetrics().heightPixels * 0.30f);
        h.setMinimumHeight(height);
        h.setPadding(dp(16), dp(24), dp(16), dp(24));

        TextView title = M3.text(this, "HomeUp Next", 40, 700, col.onSurface);
        title.setGravity(Gravity.CENTER);
        title.setLetterSpacing(-0.02f);
        h.addView(title);

        String version = "";
        try {
            version = "v" + getPackageManager().getPackageInfo(getPackageName(), 0).versionName;
        } catch (Exception ignored) {
        }
        TextView sub = M3.text(this, "Xposed module · " + version, 14, 500, col.onSurfaceVariant);
        sub.setGravity(Gravity.CENTER);
        sub.setPadding(0, dp(10), 0, 0);
        h.addView(sub);

        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, height);
        h.setLayoutParams(lp);
        return h;
    }

    private View masterPill() {
        LinearLayout pill = new LinearLayout(this);
        pill.setOrientation(LinearLayout.HORIZONTAL);
        pill.setGravity(Gravity.CENTER_VERTICAL);
        pill.setPadding(dp(28), 0, dp(20), 0);
        GradientDrawable bg = M3.rounded(col.surfaceContainerHighest, dp(32));
        pill.setBackground(bg);

        masterLabel = M3.text(this, "", 20, 600, col.primary);
        pill.addView(masterLabel, new LinearLayout.LayoutParams(0, -2, 1f));
        masterSwitch = new M3Switch(this, col);
        pill.addView(masterSwitch);

        masterSwitch.setListener(this::setMaster);
        View.OnClickListener toggle = v -> masterSwitch.toggle();
        masterSwitch.setOnClickListener(toggle);
        pill.setOnClickListener(toggle);
        pill.setOnTouchListener(M3.morphListener(pill, bg, dp(32), dp(20)));
        return pill;
    }

    private boolean masterOn() {
        return home.getBoolean(MASTER, true);
    }

    private boolean anyFeatureOn() {
        for (Feature f : FEATURES) if (f.prefs != null && prefs(f).getBoolean("enabled", true)) return true;
        return false;
    }

    /**
     * After an update that adds a feature while the master switch is off: the new one has no
     * "enabled" value and would count as on, which would turn the master back on. Store it as off,
     * to come back on with the others.
     */
    private void keepNewFeaturesOff() {
        if (masterOn()) return;
        for (Feature f : FEATURES) {
            if (f.prefs == null || prefs(f).contains("enabled")) continue;
            prefs(f).edit().putBoolean("enabled", false).apply();
            home.edit().putBoolean(SAVED + f.prefs, true).apply();
        }
    }

    /** Master off: remember each feature, switch all off. Master on: bring the states back. */
    private void setMaster(boolean on) {
        if (on == masterOn()) return;
        SharedPreferences.Editor h = home.edit().putBoolean(MASTER, on);
        for (Feature f : FEATURES) {
            if (f.prefs == null) continue;
            SharedPreferences p = prefs(f);
            if (on) {
                p.edit().putBoolean("enabled", home.getBoolean(SAVED + f.prefs, true)).apply();
                h.remove(SAVED + f.prefs);
            } else {
                h.putBoolean(SAVED + f.prefs, p.getBoolean("enabled", true));
                p.edit().putBoolean("enabled", false).apply();
            }
        }
        h.apply();
        paintMaster(true);
        for (Runnable r : refreshers) r.run();
    }

    private void paintMaster(boolean animate) {
        boolean on = masterOn();
        masterSwitch.setOn(on, animate);
        masterLabel.setText(on ? "On" : "Off");
        masterLabel.setTextColor(on ? col.primary : col.onSurfaceVariant);
        ((View) masterLabel.getParent()).setStateDescription(on ? "On" : "Off");
    }

    // ---- feature cards ----------------------------------------------------------------------------

    private View card(Feature f, boolean wide) {
        if (f.prefs == null) return backupCard(f, wide);
        SharedPreferences p = prefs(f);
        int fill = col.dark ? M3.mix(f.hue, 0xFF000000, 0.68f) : M3.mix(f.hue, 0xFFFFFFFF, 0.82f);
        int accent = col.dark ? f.hue : M3.mix(f.hue, 0xFF000000, 0.25f);
        int titleColor = col.dark ? 0xFFFFFFFF : M3.mix(f.hue, 0xFF000000, 0.8f);
        int subColor = col.dark ? 0xB3FFFFFF : M3.alpha(titleColor, 0.7f);

        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(20), dp(20), dp(18), dp(22));
        card.setMinimumHeight(dp(wide ? 148 : 188));
        GradientDrawable bg = M3.rounded(fill, dp(28));
        card.setBackground(bg);

        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);
        ImageView icon = new ImageView(this);
        Drawable d = getDrawable(f.icon).mutate();
        d.setTint(accent);
        icon.setImageDrawable(d);
        top.addView(icon, new LinearLayout.LayoutParams(dp(30), dp(30)));
        top.addView(new View(this), new LinearLayout.LayoutParams(0, 1, 1f));
        M3Switch sw = new M3Switch(this, col);
        top.addView(sw);
        card.addView(top, new LinearLayout.LayoutParams(-1, -2));

        card.addView(new View(this), new LinearLayout.LayoutParams(-1, 0, 1f));

        TextView title = M3.text(this, f.title, 18, 700, titleColor);
        LinearLayout.LayoutParams tl = new LinearLayout.LayoutParams(-1, -2);
        tl.topMargin = dp(wide ? 24 : 36);
        card.addView(title, tl);
        TextView sub = M3.text(this, f.sub, 14, 400, subColor);
        sub.setLineSpacing(0, 1.2f);
        sub.setPadding(0, dp(8), 0, 0);
        card.addView(sub);

        Runnable paint = () -> {
            boolean on = p.getBoolean("enabled", true), master = masterOn();
            sw.setOn(on, false);
            sw.setEnabled(master);
            // With everything off the cards fade back but still open their screens.
            card.animate().alpha(master ? 1f : 0.45f).setDuration(200).start();
            card.setStateDescription(!master ? "Off (HomeUp Next is off)" : on ? "On" : "Off");
        };
        paint.run();
        refreshers.add(paint);
        sw.setListener(on -> {
            p.edit().putBoolean("enabled", on).apply();
            card.setStateDescription(on ? "On" : "Off");
        });
        sw.setOnClickListener(v -> {
            if (masterOn()) sw.toggle();
        });
        card.setContentDescription(f.title + ". " + f.sub);
        card.setOnClickListener(v -> startActivity(new Intent(this, f.screen)));
        card.setOnTouchListener(M3.morphListener(card, bg, dp(28), dp(18)));
        return card;
    }

    /** The backup card: same look, no switch, and it stays bright when everything is off. */
    private View backupCard(Feature f, boolean wide) {
        LinearLayout card = cardShell(f, wide);
        TextView sub = (TextView) card.getChildAt(card.getChildCount() - 1);
        Runnable paint = () -> sub.setText(f.sub + " · Last: "
                + BackupActivity.when(home.getLong(BackupActivity.LAST_BACKUP, 0)));
        paint.run();
        refreshers.add(paint);
        card.setContentDescription(f.title + ". " + f.sub);
        card.setOnClickListener(v -> startActivity(new Intent(this, f.screen)));
        return card;
    }

    /** Tinted card with icon, a spacer, title and subtitle (the last child). */
    private LinearLayout cardShell(Feature f, boolean wide) {
        int fill = col.dark ? M3.mix(f.hue, 0xFF000000, 0.68f) : M3.mix(f.hue, 0xFFFFFFFF, 0.82f);
        int accent = col.dark ? f.hue : M3.mix(f.hue, 0xFF000000, 0.25f);
        int titleColor = col.dark ? 0xFFFFFFFF : M3.mix(f.hue, 0xFF000000, 0.8f);
        int subColor = col.dark ? 0xB3FFFFFF : M3.alpha(titleColor, 0.7f);
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(20), dp(20), dp(18), dp(22));
        card.setMinimumHeight(dp(wide ? 148 : 188));
        GradientDrawable bg = M3.rounded(fill, dp(28));
        card.setBackground(bg);
        ImageView icon = new ImageView(this);
        Drawable d = getDrawable(f.icon).mutate();
        d.setTint(accent);
        icon.setImageDrawable(d);
        card.addView(icon, new LinearLayout.LayoutParams(dp(30), dp(32)));
        card.addView(new View(this), new LinearLayout.LayoutParams(-1, 0, 1f));
        TextView title = M3.text(this, f.title, 18, 700, titleColor);
        LinearLayout.LayoutParams tl = new LinearLayout.LayoutParams(-1, -2);
        tl.topMargin = dp(wide ? 24 : 36);
        card.addView(title, tl);
        TextView sub = M3.text(this, f.sub, 14, 400, subColor);
        sub.setLineSpacing(0, 1.2f);
        sub.setPadding(0, dp(8), 0, 0);
        card.addView(sub);
        card.setOnTouchListener(M3.morphListener(card, bg, dp(28), dp(18)));
        return card;
    }

    private SharedPreferences prefs(Feature f) {
        return getSharedPreferences(f.prefs, MODE_PRIVATE);
    }

    private int dp(float v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }
}
