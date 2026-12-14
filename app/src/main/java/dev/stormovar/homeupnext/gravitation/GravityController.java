package dev.stormovar.homeupnext.gravitation;

import android.animation.ValueAnimator;
import android.app.Activity;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.Rect;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.os.SystemClock;
import android.view.Choreographer;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.view.animation.OvershootInterpolator;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Per home-activity state: listens for shakes, and while "unhinged" runs a physics world for
 * the icons of the current home page (and the dock), moving them with translation + rotation.
 * Layout is never touched, so restoring just animates translation and rotation back to zero.
 */
final class GravityController implements SensorEventListener, Choreographer.FrameCallback {

    /** One physics box: a view group whose children are the icons. */
    private static final class World {
        final ViewGroup holder;
        final Physics physics;
        final List<View> views = new ArrayList<>();
        final int[] screenPos = new int[2];

        World(ViewGroup holder, Physics physics) {
            this.holder = holder;
            this.physics = physics;
        }
    }

    private final Activity activity;
    private final SensorManager sensors;
    private final float dp;
    private Prefs prefs = new Prefs();

    private boolean resumed, active, listening, receiverOn;
    private final List<World> worlds = new ArrayList<>();
    private ValueAnimator restoring;
    /** Translation and rotation each view had before unhinging (One UI Home places some views with them). */
    private final java.util.HashMap<View, float[]> orig = new java.util.HashMap<>();

    // accelerometer state, device axes, m/s^2
    private float ax, ay = 9.81f, az;
    private long lastFrame;
    private int frames;
    private final long[] jolts = new long[3];
    private int joltCount;
    private long lastJolt, lastToggle;

    private final BroadcastReceiver toggleReceiver = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) {
            MainHook.log("toggle broadcast (" + id() + ", active=" + active + ")");
            MainHook.safe(GravityController.this::toggle);
        }
    };

    GravityController(Activity activity) {
        this.activity = activity;
        this.sensors = (SensorManager) activity.getSystemService(Context.SENSOR_SERVICE);
        this.dp = activity.getResources().getDisplayMetrics().density;
    }

    // ---- lifecycle -------------------------------------------------------------------------

    void onResume() {
        resumed = true;
        prefs = Prefs.load(activity);
        if (!receiverOn) {
            activity.registerReceiver(toggleReceiver, new IntentFilter(Prefs.ACTION_TOGGLE), Context.RECEIVER_EXPORTED);
            receiverOn = true;
        }
        updateSensor();
    }

    void onPause() {
        resumed = false;
        if (active) stop(false, "activity paused");
        if (receiverOn) {
            try { activity.unregisterReceiver(toggleReceiver); } catch (Throwable ignored) { }
            receiverOn = false;
        }
        updateSensor();
    }

    void onHomePressed() {
        if (active) stop(true, "home pressed");
    }

    private void updateSensor() {
        boolean want = resumed && prefs.enabled && (prefs.shake || active);
        if (want == listening) return;
        Sensor acc = sensors == null ? null : sensors.getDefaultSensor(Sensor.TYPE_ACCELEROMETER);
        if (acc == null) return;
        if (want) sensors.registerListener(this, acc, SensorManager.SENSOR_DELAY_GAME);
        else sensors.unregisterListener(this);
        listening = want;
    }

    // ---- shake -----------------------------------------------------------------------------

    @Override
    public void onSensorChanged(SensorEvent e) {
        float x = e.values[0], y = e.values[1], z = e.values[2];
        // Light smoothing. The raw reading is what an icon "feels" inside the phone, so
        // shaking the phone also throws the icons around, as real objects would be.
        ax += (x - ax) * 0.5f;
        ay += (y - ay) * 0.5f;
        az += (z - az) * 0.5f;

        if (!prefs.shake) return;
        float jolt = Math.abs((float) Math.sqrt(x * x + y * y + z * z) - SensorManager.GRAVITY_EARTH);
        long now = SystemClock.uptimeMillis();
        if (jolt > prefs.shakeThreshold() && now - lastJolt > 90) {
            lastJolt = now;
            jolts[joltCount % jolts.length] = now;
            joltCount++;
            long oldest = jolts[joltCount % jolts.length];
            if (joltCount >= jolts.length && now - oldest < 1000 && now - lastToggle > 1500) {
                joltCount = 0;
                MainHook.log("shake detected (" + id() + ", jolt " + jolt + ")");
                MainHook.safe(this::toggle);
            }
        }
    }

    @Override public void onAccuracyChanged(Sensor sensor, int accuracy) { }

    void toggle() {
        lastToggle = SystemClock.uptimeMillis();
        if (active) stop(true, "toggled");
        else if (resumed && prefs.enabled) start();
        else MainHook.log("toggle ignored: resumed=" + resumed + " enabled=" + prefs.enabled);
    }

    // ---- start / stop ----------------------------------------------------------------------

    private void start() {
        if (restoring != null) restoring.end();
        worlds.clear();
        View decor = activity.getWindow().getDecorView();

        View page = best(decor, n -> n.contains("CellLayout") && !n.contains("Hotseat") && !n.contains("Folder"));
        if (page == null) page = best(decor, n -> n.contains("Workspace") && n.contains("Page"));
        ViewGroup pageHolder = page == null ? null : iconHolder(page);
        if (pageHolder != null) addWorld(pageHolder);

        if (prefs.dock) {
            View dock = best(decor, n -> n.contains("Hotseat"));
            ViewGroup dockHolder = dock == null ? null : iconHolder(dock);
            if (dockHolder != null && dockHolder != pageHolder && !isAncestor(dockHolder, pageHolder)) addWorld(dockHolder);
        }

        int icons = 0;
        for (World w : worlds) icons += w.views.size();
        MainHook.log("unhinged (" + id() + ") " + icons + " icons in " + worlds.size() + " box(es); page="
                + (page == null ? "none" : page.getClass().getName())
                + " holder=" + (pageHolder == null ? "none" : pageHolder.getClass().getName() + " " + pageHolder.getWidth() + "x" + pageHolder.getHeight()));
        if (icons == 0) {
            Toast.makeText(activity, "Gravitation: no icons found on this page", Toast.LENGTH_SHORT).show();
            dump(decor, 0);
            worlds.clear();
            return;
        }
        active = true;
        for (World w : worlds) w.physics.kick(500f * dp, SystemClock.uptimeMillis() + w.views.size());
        lastFrame = 0;
        frames = 0;
        Choreographer.getInstance().postFrameCallback(this);
        updateSensor();
    }

    private void addWorld(ViewGroup holder) {
        int n = holder.getChildCount();
        List<View> kids = new ArrayList<>();
        StringBuilder sb = new StringBuilder("children of " + holder.getClass().getSimpleName() + " (widgets=" + prefs.widgets + "):");
        for (int i = 0; i < n; i++) {
            View c = holder.getChildAt(i);
            sb.append("\n  ").append(c.getClass().getName()).append(' ').append(c.getWidth()).append('x').append(c.getHeight())
                    .append(" @").append(c.getLeft()).append(',').append(c.getTop());
            if (c.getVisibility() != View.VISIBLE || c.getAlpha() < 0.05f) { sb.append(" hidden"); continue; }
            if (c.getWidth() < 16 * dp || c.getHeight() < 16 * dp) { sb.append(" tiny"); continue; }
            String w = widgetClass(c, 0);
            if (w != null) {
                sb.append(" widget:").append(w);
                if (!prefs.widgets) continue;
            }
            kids.add(c);
        }
        MainHook.log(sb.toString());
        if (kids.isEmpty() || holder.getWidth() <= 0 || holder.getHeight() <= 0) return;

        float medW = median(kids, true), medH = median(kids, false);
        Physics physics = new Physics(holder.getWidth(), holder.getHeight());
        prefs.apply(physics, dp);
        World world = new World(holder, physics);
        for (View c : kids) {
            boolean big = c.getWidth() > medW * 1.6f || c.getHeight() > medH * 1.6f;
            if (big && !prefs.widgets) {
                MainHook.log("skipping big child " + c.getClass().getName() + " " + c.getWidth() + "x" + c.getHeight());
                continue;
            }
            float r = Math.min(c.getWidth(), c.getHeight()) * prefs.size / 200f;
            if (r * 2 > physics.width || r * 2 > physics.height) r = Math.min(physics.width, physics.height) / 2f - 1;
            float[] o = orig.get(c);
            if (o == null) {
                o = new float[]{c.getTranslationX(), c.getTranslationY(), c.getRotation()};
                orig.put(c, o);
            }
            physics.add(c, c.getLeft() + o[0] + c.getWidth() / 2f, c.getTop() + o[1] + c.getHeight() / 2f, r);
            world.views.add(c);
        }
        if (world.views.isEmpty()) return;
        holder.getLocationOnScreen(world.screenPos);
        worlds.add(world);
    }

    private void stop(boolean animate, String why) {
        MainHook.log("restoring (" + id() + "): " + why);
        active = false;
        Choreographer.getInstance().removeFrameCallback(this);
        updateSensor();
        final List<View> views = new ArrayList<>();
        final List<float[]> from = new ArrayList<>();
        for (World w : worlds) {
            for (View v : w.views) {
                views.add(v);
                float rot = v.getRotation() % 360f;
                if (rot > 180) rot -= 360;
                if (rot < -180) rot += 360;
                float[] o = orig.get(v);
                if (o == null) o = new float[3];
                from.add(new float[]{v.getTranslationX(), v.getTranslationY(), rot, o[0], o[1], o[2]});
            }
        }
        worlds.clear();
        if (!animate) {
            for (int i = 0; i < views.size(); i++) reset(views.get(i), from.get(i));
            orig.clear();
            return;
        }
        restoring = ValueAnimator.ofFloat(1f, 0f);
        restoring.setDuration(700);
        restoring.setInterpolator(new OvershootInterpolator(1.1f));
        restoring.addUpdateListener(a -> {
            float f = (float) a.getAnimatedValue();
            for (int i = 0; i < views.size(); i++) {
                float[] s = from.get(i);
                View v = views.get(i);
                v.setTranslationX(s[3] + (s[0] - s[3]) * f);
                v.setTranslationY(s[4] + (s[1] - s[4]) * f);
                v.setRotation(s[5] + (s[2] - s[5]) * f);
            }
        });
        restoring.addListener(new android.animation.AnimatorListenerAdapter() {
            @Override public void onAnimationEnd(android.animation.Animator a) {
                for (int i = 0; i < views.size(); i++) reset(views.get(i), from.get(i));
                orig.clear();
                restoring = null;
            }
        });
        restoring.start();
    }

    private static void reset(View v, float[] s) {
        v.setTranslationX(s[3]);
        v.setTranslationY(s[4]);
        v.setRotation(s[5]);
    }

    /** Class name of an app widget (or widget-type view) at or under v, else null. */
    private static String widgetClass(View v, int depth) {
        String n = v.getClass().getName();
        if (n.contains("Widget") || n.contains("Stack") || v instanceof android.appwidget.AppWidgetHostView) return v.getClass().getSimpleName();
        if (depth >= 8 || !(v instanceof ViewGroup)) return null;
        ViewGroup g = (ViewGroup) v;
        for (int i = 0; i < g.getChildCount(); i++) {
            String w = widgetClass(g.getChildAt(i), depth + 1);
            if (w != null) return w;
        }
        return null;
    }

    // ---- frame loop ------------------------------------------------------------------------

    @Override
    public void doFrame(long frameTimeNanos) {
        if (!active) return;
        float dt = lastFrame == 0 ? 1f / 120f : (frameTimeNanos - lastFrame) / 1e9f;
        lastFrame = frameTimeNanos;
        try {
            int rotation = activity.getDisplay() == null ? 0 : activity.getDisplay().getRotation();
            float[] g = Physics.screenGravity(ax, ay, rotation);
            float scale = prefs.gravity(dp) / SensorManager.GRAVITY_EARTH;
            int[] pos = new int[2];
            for (World w : worlds) {
                w.holder.getLocationOnScreen(pos);
                if (!w.holder.isAttachedToWindow()) {
                    stop(false, "page view detached");
                    return;
                }
                // Page swiped away: put everything back. Only horizontal moves of a third of the
                // page count, so the launcher's own small resume/scale animations don't end it.
                if (Math.abs(pos[0] - w.screenPos[0]) > w.holder.getWidth() / 3) {
                    stop(true, "page moved " + (pos[0] - w.screenPos[0]) + "px");
                    return;
                }
                w.physics.gx = g[0] * scale;
                w.physics.gy = g[1] * scale;
                w.physics.advance(dt);
                for (Physics.Body b : w.physics.bodies) {
                    View v = (View) b.tag;
                    float[] o = orig.get(v);
                    float ox = o == null ? 0 : o[0], oy = o == null ? 0 : o[1], orot = o == null ? 0 : o[2];
                    v.setTranslationX(ox + b.dx());
                    v.setTranslationY(oy + b.dy());
                    v.setRotation(orot + b.degrees());
                }
            }
            frames++;
            if (frames == 1 || frames == 60) {
                Physics.Body b0 = worlds.get(0).physics.bodies.get(0);
                MainHook.log("frame " + frames + ": g=(" + (int) g[0] + "," + (int) g[1] + ") icon0 offset=("
                        + (int) b0.dx() + "," + (int) b0.dy() + ")");
            }
        } catch (Throwable t) {
            MainHook.log("frame: " + android.util.Log.getStackTraceString(t));
            stop(false, "error");
            return;
        }
        Choreographer.getInstance().postFrameCallback(this);
    }

    private String id() {
        return activity.getClass().getSimpleName() + "@" + Integer.toHexString(System.identityHashCode(activity));
    }

    // ---- finger gravity --------------------------------------------------------------------

    /** Returns true to swallow the touch (icons are unhinged and finger gravity is on). */
    boolean onTouch(MotionEvent e) {
        if (injecting || !active || !prefs.finger) return false;
        int action = e.getActionMasked();
        boolean down = action != MotionEvent.ACTION_UP && action != MotionEvent.ACTION_CANCEL;
        if (prefs.tapOpen && trackTap(e)) down = false; // a press on an icon doesn't pull icons
        int[] pos = new int[2];
        for (World w : worlds) {
            w.holder.getLocationOnScreen(pos);
            w.physics.fingerDown = down;
            w.physics.fingerX = e.getRawX() - pos[0];
            w.physics.fingerY = e.getRawY() - pos[1];
        }
        return true;
    }

    // ---- tap to open ------------------------------------------------------------------------

    private boolean injecting;
    private View tapTarget;
    private float tapX, tapY;
    private long tapDown;

    /**
     * Follows a possible tap on an unhinged icon. Returns true while the press could still be a
     * tap on an icon. On a clean tap (short, barely moved) the icon is clicked.
     */
    private boolean trackTap(MotionEvent e) {
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                tapTarget = iconAt(e.getRawX(), e.getRawY());
                tapX = e.getRawX();
                tapY = e.getRawY();
                tapDown = e.getEventTime();
                return tapTarget != null;
            case MotionEvent.ACTION_MOVE:
                if (tapTarget != null && Math.hypot(e.getRawX() - tapX, e.getRawY() - tapY)
                        > ViewConfiguration.get(activity).getScaledTouchSlop()) tapTarget = null;
                return tapTarget != null;
            case MotionEvent.ACTION_POINTER_DOWN:
            case MotionEvent.ACTION_CANCEL:
                tapTarget = null;
                return false;
            case MotionEvent.ACTION_UP:
                View v = tapTarget;
                tapTarget = null;
                if (v == null || e.getEventTime() - tapDown > ViewConfiguration.getLongPressTimeout()) return false;
                final float x = e.getRawX(), y = e.getRawY();
                // Post so the launcher sees the click after this touch stream has finished.
                activity.getWindow().getDecorView().post(() -> MainHook.safe(() -> openIcon(v, x, y)));
                return true;
            default:
                return tapTarget != null;
        }
    }

    /** The unhinged icon drawn under a screen point, using its current translation and rotation. */
    private View iconAt(float rawX, float rawY) {
        int[] pos = new int[2];
        android.graphics.Matrix inv = new android.graphics.Matrix();
        float[] pt = new float[2];
        for (int i = worlds.size() - 1; i >= 0; i--) {
            World w = worlds.get(i);
            w.holder.getLocationOnScreen(pos);
            for (int j = w.views.size() - 1; j >= 0; j--) {
                View v = w.views.get(j);
                pt[0] = rawX - pos[0] - v.getLeft();
                pt[1] = rawY - pos[1] - v.getTop();
                if (!v.getMatrix().invert(inv)) continue;
                inv.mapPoints(pt);
                if (pt[0] >= 0 && pt[1] >= 0 && pt[0] < v.getWidth() && pt[1] < v.getHeight()) return v;
            }
        }
        return null;
    }

    /**
     * Opens what a tapped icon stands for. Tries the icon's own click listener first; if it has
     * none, replays the tap through the window so the launcher handles it as a normal touch
     * (Android's hit testing follows the icon's translation and rotation).
     */
    private void openIcon(View icon, float rawX, float rawY) {
        if (!active || !icon.isAttachedToWindow()) return;
        View clickable = clickableIn(icon, 0);
        if (clickable != null && clickable.performClick()) {
            MainHook.log("tap opened " + icon.getClass().getSimpleName() + " via " + clickable.getClass().getSimpleName() + ".performClick");
            return;
        }
        View decor = activity.getWindow().getDecorView();
        int[] d = new int[2];
        decor.getLocationOnScreen(d);
        float x = rawX - d[0], y = rawY - d[1];
        long t = SystemClock.uptimeMillis();
        MotionEvent down = MotionEvent.obtain(t, t, MotionEvent.ACTION_DOWN, x, y, 0);
        MotionEvent up = MotionEvent.obtain(t, t + 40, MotionEvent.ACTION_UP, x, y, 0);
        down.setSource(android.view.InputDevice.SOURCE_TOUCHSCREEN);
        up.setSource(android.view.InputDevice.SOURCE_TOUCHSCREEN);
        injecting = true;
        try {
            activity.dispatchTouchEvent(down);
            activity.dispatchTouchEvent(up);
        } finally {
            injecting = false;
            down.recycle();
            up.recycle();
        }
        MainHook.log("tap opened " + icon.getClass().getSimpleName() + " via replayed touch");
    }

    /** The icon itself if it is clickable, else its largest clickable descendant. */
    private static View clickableIn(View v, int depth) {
        if (v.isClickable() && v.hasOnClickListeners()) return v;
        if (depth >= 6 || !(v instanceof ViewGroup)) return null;
        ViewGroup g = (ViewGroup) v;
        View best = null;
        for (int i = 0; i < g.getChildCount(); i++) {
            View c = clickableIn(g.getChildAt(i), depth + 1);
            if (c != null && (best == null || c.getWidth() * c.getHeight() > best.getWidth() * best.getHeight())) best = c;
        }
        return best;
    }

    // ---- view search -----------------------------------------------------------------------

    private interface NameTest { boolean test(String className); }

    /** The shown view whose class matches, with the largest on-screen area. */
    private static View best(View root, NameTest t) {
        List<View> found = new ArrayList<>();
        collect(root, t, found, 0);
        View best = null;
        long bestArea = 0;
        Rect r = new Rect();
        for (View v : found) {
            if (!v.isShown() || !v.getGlobalVisibleRect(r)) continue;
            long area = (long) r.width() * r.height();
            if (area > bestArea) { bestArea = area; best = v; }
        }
        return best;
    }

    private static void collect(View v, NameTest t, List<View> out, int depth) {
        if (depth > 40) return;
        if (t.test(v.getClass().getName())) out.add(v);
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) collect(g.getChildAt(i), t, out, depth + 1);
        }
    }

    /** The view group under (or at) v with the most visible, icon-sized children. */
    private ViewGroup iconHolder(View v) {
        ViewGroup best = null;
        int bestCount = 0;
        List<View> level = new ArrayList<>();
        level.add(v);
        for (int depth = 0; depth < 8 && !level.isEmpty(); depth++) {
            List<View> next = new ArrayList<>();
            for (View x : level) {
                if (!(x instanceof ViewGroup)) continue;
                ViewGroup g = (ViewGroup) x;
                int count = 0;
                for (int i = 0; i < g.getChildCount(); i++) {
                    View c = g.getChildAt(i);
                    if (c.getVisibility() == View.VISIBLE && c.getWidth() >= 16 * dp && c.getHeight() >= 16 * dp) count++;
                    next.add(c);
                }
                if (count > bestCount) { bestCount = count; best = g; }
            }
            level = next;
        }
        return best;
    }

    private static boolean isAncestor(View a, View b) {
        if (a == null || b == null) return false;
        for (Object p = b.getParent(); p instanceof View; p = ((View) p).getParent()) if (p == a) return true;
        return false;
    }

    private static float median(List<View> views, boolean width) {
        float[] s = new float[views.size()];
        for (int i = 0; i < s.length; i++) s[i] = width ? views.get(i).getWidth() : views.get(i).getHeight();
        Arrays.sort(s);
        return s[s.length / 2];
    }

    private void dump(View v, int depth) {
        if (depth > 12) return;
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < depth; i++) sb.append("  ");
        sb.append(v.getClass().getName()).append(' ').append(v.getWidth()).append('x').append(v.getHeight());
        if (!v.isShown()) sb.append(" hidden");
        MainHook.log(sb.toString());
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount() && i < 12; i++) dump(g.getChildAt(i), depth + 1);
        }
    }
}
