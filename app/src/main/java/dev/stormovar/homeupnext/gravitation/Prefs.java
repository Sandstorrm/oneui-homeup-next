package dev.stormovar.homeupnext.gravitation;

import android.content.Context;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.Bundle;

/** Setting keys, defaults, and the bridge that lets One UI Home read them from this app. */
public final class Prefs {
    public static final String PKG = "dev.stormovar.homeupnext";
    public static final String LAUNCHER = "com.sec.android.app.launcher";
    public static final String FILE = "gravitation";
    public static final Uri URI = Uri.parse("content://" + PKG + ".gravitation");
    public static final String ACTION_TOGGLE = PKG + ".gravitation.TOGGLE";

    public static final String ENABLED = "enabled";
    public static final String SHAKE = "shake";
    public static final String FINGER = "finger";
    public static final String DOCK = "dock";
    public static final String WIDGETS = "widgets";
    public static final String ROTATE = "rotate";
    public static final String TAP_OPEN = "tap_open";    // taps on unhinged icons still open apps
    public static final String STRENGTH = "strength";       // percent, 25..300
    public static final String BOUNCE = "bounce";           // percent, 0..90
    public static final String FRICTION = "friction";       // percent, 0..100
    public static final String SIZE = "size";               // percent of cell, 40..110
    public static final String SENSITIVITY = "sensitivity"; // 1..10

    public boolean enabled = true, shake = true, finger = true, dock = true, widgets = false, rotate = true, tapOpen = false;
    public int strength = 100, bounce = 35, friction = 40, size = 72, sensitivity = 5;

    public static Prefs from(SharedPreferences sp) {
        Prefs p = new Prefs();
        p.enabled = sp.getBoolean(ENABLED, p.enabled);
        p.shake = sp.getBoolean(SHAKE, p.shake);
        p.finger = sp.getBoolean(FINGER, p.finger);
        p.dock = sp.getBoolean(DOCK, p.dock);
        p.widgets = sp.getBoolean(WIDGETS, p.widgets);
        p.rotate = sp.getBoolean(ROTATE, p.rotate);
        p.tapOpen = sp.getBoolean(TAP_OPEN, p.tapOpen);
        p.strength = sp.getInt(STRENGTH, p.strength);
        p.bounce = sp.getInt(BOUNCE, p.bounce);
        p.friction = sp.getInt(FRICTION, p.friction);
        p.size = sp.getInt(SIZE, p.size);
        p.sensitivity = sp.getInt(SENSITIVITY, p.sensitivity);
        return p;
    }

    public Bundle toBundle() {
        Bundle b = new Bundle();
        b.putBoolean(ENABLED, enabled);
        b.putBoolean(SHAKE, shake);
        b.putBoolean(FINGER, finger);
        b.putBoolean(DOCK, dock);
        b.putBoolean(WIDGETS, widgets);
        b.putBoolean(ROTATE, rotate);
        b.putBoolean(TAP_OPEN, tapOpen);
        b.putInt(STRENGTH, strength);
        b.putInt(BOUNCE, bounce);
        b.putInt(FRICTION, friction);
        b.putInt(SIZE, size);
        b.putInt(SENSITIVITY, sensitivity);
        return b;
    }

    public static Prefs from(Bundle b) {
        Prefs p = new Prefs();
        if (b == null) return p;
        p.enabled = b.getBoolean(ENABLED, p.enabled);
        p.shake = b.getBoolean(SHAKE, p.shake);
        p.finger = b.getBoolean(FINGER, p.finger);
        p.dock = b.getBoolean(DOCK, p.dock);
        p.widgets = b.getBoolean(WIDGETS, p.widgets);
        p.rotate = b.getBoolean(ROTATE, p.rotate);
        p.tapOpen = b.getBoolean(TAP_OPEN, p.tapOpen);
        p.strength = b.getInt(STRENGTH, p.strength);
        p.bounce = b.getInt(BOUNCE, p.bounce);
        p.friction = b.getInt(FRICTION, p.friction);
        p.size = b.getInt(SIZE, p.size);
        p.sensitivity = b.getInt(SENSITIVITY, p.sensitivity);
        return p;
    }

    /** Reads settings from this app's provider; defaults if the app can't be reached. */
    public static Prefs load(Context ctx) {
        try {
            Bundle b = ctx.getContentResolver().call(URI, "get", null, null);
            if (b != null) return from(b);
        } catch (Throwable ignored) {
        }
        return new Prefs();
    }

    /** Applies these settings to a world, with density dp (px per dp). */
    public void apply(Physics w, float dp) {
        w.restitution = bounce / 100f;
        w.friction = friction / 100f * 1.2f;
        w.rotation = rotate ? 1f : 0f;
        w.fingerAccel = 6000f * dp * Math.max(0.5f, strength / 100f);
        w.fingerRadius = 90f * dp;
        w.restSpeed = 40f * dp;
    }

    /** Full-tilt gravity in px/s^2 (the iOS tweak used 3x UIKit gravity, about 3000 pt/s^2). */
    public float gravity(float dp) {
        return 3000f * dp * strength / 100f;
    }

    /** Linear acceleration (m/s^2 beyond gravity) that counts as a shake jolt. */
    public float shakeThreshold() {
        return 22f - sensitivity * 1.6f; // 1 -> 20.4, 5 -> 14, 10 -> 6
    }
}
