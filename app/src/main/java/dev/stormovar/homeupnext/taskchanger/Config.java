package dev.stormovar.homeupnext.taskchanger;

import android.content.Context;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.Bundle;

/**
 * Task changer settings, shared by the settings screen, the preview and the hook inside One UI
 * Home (which reads them through {@link SettingsProvider} each time the task changer opens).
 */
public final class Config {

    public static final String PKG = "dev.stormovar.homeupnext";
    public static final String FILE = "taskchanger";
    public static final String STATUS_FILE = "taskchanger_status";
    public static final Uri URI = Uri.parse("content://" + PKG + ".taskchanger");

    public static final String ENABLED = "enabled";
    public static final String STYLE = "style";
    public static final String OPEN = "open";
    public static final String INTENSITY = "intensity";   // percent, 25..200
    public static final String DIM = "dim";               // percent, 0..80
    public static final String BLUR = "blur";             // dp, 0..24
    public static final String MONO = "mono";             // side cards in black and white
    public static final String SATELLITES = "satellites"; // move icons/labels with their card
    public static final String CLOSE = "close";           // swipe-to-close effect
    public static final String SWAY = "sway";             // cards swing with the swipe
    public static final String DEBUG = "debug";

    public boolean enabled = true;
    public int style = Fx.COVER_FLOW;
    public int open = Fx.OPEN_SPREAD;
    public int close = Fx.CLOSE_SHRINK;
    public boolean sway = false;
    public int intensity = 100, dim = 25, blur = 0;
    public boolean mono = false, satellites = true, debug = false;

    public static Config from(SharedPreferences p) {
        Config c = new Config();
        c.enabled = p.getBoolean(ENABLED, c.enabled);
        c.style = p.getInt(STYLE, c.style);
        c.open = p.getInt(OPEN, c.open);
        c.intensity = p.getInt(INTENSITY, c.intensity);
        c.dim = p.getInt(DIM, c.dim);
        c.blur = p.getInt(BLUR, c.blur);
        c.mono = p.getBoolean(MONO, c.mono);
        c.satellites = p.getBoolean(SATELLITES, c.satellites);
        c.debug = p.getBoolean(DEBUG, c.debug);
        c.close = p.getInt(CLOSE, c.close);
        c.sway = p.getBoolean(SWAY, c.sway);
        return c;
    }

    public static Config from(Bundle b) {
        Config c = new Config();
        if (b == null) return c;
        c.enabled = b.getBoolean(ENABLED, c.enabled);
        c.style = b.getInt(STYLE, c.style);
        c.open = b.getInt(OPEN, c.open);
        c.intensity = b.getInt(INTENSITY, c.intensity);
        c.dim = b.getInt(DIM, c.dim);
        c.blur = b.getInt(BLUR, c.blur);
        c.mono = b.getBoolean(MONO, c.mono);
        c.satellites = b.getBoolean(SATELLITES, c.satellites);
        c.debug = b.getBoolean(DEBUG, c.debug);
        c.close = b.getInt(CLOSE, c.close);
        c.sway = b.getBoolean(SWAY, c.sway);
        return c;
    }

    public Bundle toBundle() {
        Bundle b = new Bundle();
        b.putBoolean(ENABLED, enabled);
        b.putInt(STYLE, style);
        b.putInt(OPEN, open);
        b.putInt(INTENSITY, intensity);
        b.putInt(DIM, dim);
        b.putInt(BLUR, blur);
        b.putBoolean(MONO, mono);
        b.putBoolean(SATELLITES, satellites);
        b.putBoolean(DEBUG, debug);
        b.putInt(CLOSE, close);
        b.putBoolean(SWAY, sway);
        return b;
    }

    /** Hook side: reads the settings from this app; defaults if it can't be reached. */
    public static Config load(Context ctx) {
        try {
            Bundle b = ctx.getContentResolver().call(URI, "get", null, null);
            if (b != null) return from(b);
        } catch (Throwable ignored) {
        }
        return new Config();
    }

    /** True when anything at all would change on screen. */
    public boolean active() {
        return enabled && (style != Fx.NONE || open != Fx.OPEN_NONE || close != Fx.CLOSE_NONE || sway || dim > 0 || blur > 0 || mono);
    }
}
