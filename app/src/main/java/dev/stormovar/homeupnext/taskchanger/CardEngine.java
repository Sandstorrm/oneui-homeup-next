package dev.stormovar.homeupnext.taskchanger;

import android.graphics.ColorMatrix;
import android.graphics.ColorMatrixColorFilter;
import android.graphics.Matrix;
import android.graphics.RenderEffect;
import android.graphics.Shader;
import android.view.View;
import android.view.ViewGroup;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;

/**
 * Applies the styles to the cards of one task changer, once per frame. Shared by the hook (on One
 * UI Home's real cards) and the settings preview (on drawn ones), so both look the same.
 *
 * It never touches the properties One UI animates (translation, scale, rotation, alpha). The style
 * goes into each card's animation matrix and the colours into its render effect: two extra layers
 * the system composes on top, which One UI doesn't use, so nothing fights over them and switching
 * off restores the card exactly.
 */
public final class CardEngine {

    /** Says which direct children of the container are cards. */
    /** One UI's gesture layer, drawn over the real list while Recents opens from an app. */
    static volatile java.lang.ref.WeakReference<View> gestureLayer = new java.lang.ref.WeakReference<>(null);
    private long sessionStart, overlayGoneAt = -1;
    private boolean overlaySeen;
    private float strength = 1f, refSize, refAcross;

    /** Logs every card's geometry each frame to logcat (tag TaskFx), for the debug option. */
    public static volatile boolean trace;

    public interface CardTest {
        boolean isCard(View child);
    }

    private static final class Applied {
        final Matrix matrix = new Matrix();
        boolean hasMatrix, turned;  // turned: One UI's thumbnail tilt held at 0
        float ps;                   // 3D cube: position, smoothed while Recents opens
        long psSession = -1;
        long effectKey = Long.MIN_VALUE;
    }

    private final Map<View, Applied> touched = new WeakHashMap<>();
    private final Fx.Result res = new Fx.Result();
    private final Matrix anim = new Matrix(), whole = new Matrix(), viewMat = new Matrix();
    private final float[] pt = new float[2];
    private long openStart = -1;
    private final Fx.Motion motion = new Fx.Motion();
    private final Fx.Sway sway = new Fx.Sway();
    private float vel, lastMidP;
    private View lastMid;
    private long lastNs;
    private boolean haveOrientation;
    private int sessionFrames;
    private final Map<View, Long> firstSeen = new WeakHashMap<>(), openAt = new WeakHashMap<>();
    private final Map<View, View> iconOwner = new WeakHashMap<>();
    private static final float FADE_IN_MS = 160f;
    private final Matrix own = new Matrix(), ownInv = new Matrix();
    private int lastCards;
    private boolean lastVertical;
    private float lastStep;

    /** The task changer just opened: forget the last time, and play the opening if asked. */
    public void newSession(long now, boolean open) {
        envLogged = false;
        openStart = open ? now : -1;
        sessionStart = now;
        overlaySeen = false;
        overlayGoneAt = -1;
        openAt.clear();
        firstSeen.clear();
        iconOwner.clear();
        haveOrientation = false;
        sessionFrames = 0;
        vel = 0;
        lastNs = 0;
        lastMid = null;
        sway.reset();
    }

    /** Plays the opening again (preview). */
    public void startOpen(long now) {
        newSession(now, true);
    }

    /** Fractional rank of position {@code x} among sorted positions {@code a[0..m)}. */
    private static float rankAt(float[] a, int m, float x, float size) {
        if (m == 1) return (x - a[0]) / size;
        // Past either end, count in at least 0.6 card per card: in a stack the end gap can be a
        // tenth of a card, and a card One UI is still sliding in from outside the list would
        // otherwise read as several cards away and get a big tilt for a moment.
        float floor = size * 0.6f;
        if (x <= a[0]) return (x - a[0]) / Math.max(a[1] - a[0], floor);
        if (x >= a[m - 1]) return (m - 1) + (x - a[m - 1]) / Math.max(a[m - 1] - a[m - 2], floor);
        int lo = 0, hi = m - 1;
        while (hi - lo > 1) {
            int mid = (lo + hi) >>> 1;
            if (a[mid] <= x) lo = mid;
            else hi = mid;
        }
        float g = a[hi] - a[lo];
        return lo + (g <= 0.5f ? 0f : (x - a[lo]) / g);
    }

    private final float[] vals = new float[9];
    private static final float[] IDENT = {1, 0, 0, 0, 1, 0, 0, 0, 1};

    private void styleCard(Card c, View target, Config cfg, float step, boolean vertical, float density) {
        // The 3D cube draws each face itself and replaces One UI's own transform (its side-card
        // scale and any 3D tilt), so it is computed on the card's untransformed size.
        boolean replace = cfg.style == Fx.CUBE_3D && target == c.v;
        float rw = replace ? c.v.getWidth() : c.w, rh = replace ? c.v.getHeight() : c.h;
        float along = vertical ? rh : rw, across = vertical ? rw : rh;
        motion.index = c.index;
        motion.vel = vel;
        motion.sway = sway.angle;
        motion.close = c.push;
        motion.offset = c.offset;
        motion.hasOffset = true;
        motion.refSize = refSize;
        motion.refAcross = refAcross;
        float p = c.p;
        if (replace) {
            // One UI spreads its cards while Recents opens and their positions wobble for a few
            // frames; the cube turns a whole face per card, so that read as a one-frame jump.
            // Follow the position softly at first, exactly from 400 ms on.
            Applied a = touched.get(target);
            if (a == null) {
                a = new Applied();
                touched.put(target, a);
            }
            float since = frameNow - sessionStart;
            if (a.psSession != sessionStart) {
                a.psSession = sessionStart;
                a.ps = p;
            } else {
                a.ps += (p - a.ps) * Math.max(0.25f, Math.min(1f, since / 400f));
            }
            p = a.ps;
        }
        Fx.transform(cfg, p, along, across, step, vertical, c.e, motion, res);
        res.alpha *= c.fade;
        // Far cards fade out before One UI recycles them at the edge (styles like Cube still
        // draw them on screen, and they vanished in one frame when One UI dropped them).
        float ap = Math.abs(p);
        if (ap > 2.6f) res.alpha *= Math.max(0f, 1f - (ap - 2.6f) / 0.7f);
        if (strength < 1f) {
            // Ease the style in: blend from untouched toward the full style.
            float t = strength;
            if (!replace) {
                res.matrix.getValues(vals);
                for (int i = 0; i < 9; i++) vals[i] = IDENT[i] + (vals[i] - IDENT[i]) * t;
                res.matrix.setValues(vals);
            }
            res.alpha = 1f + (res.alpha - 1f) * t;
            res.brightness = 1f + (res.brightness - 1f) * t;
            res.saturation = 1f + (res.saturation - 1f) * t;
            res.blurPx *= t;
        }
        if (replace) {
            // Faces turned edge-on (or past it) stay hidden even while the style eases in: a
            // blend of an edge-on face and the untouched card drew as a flat, half-mirrored card
            // at the screen edge when Recents opened from an app.
            if (ap >= 0.97f) res.alpha = 0f;
            else if (ap > 0.85f) res.alpha *= (0.97f - ap) / 0.12f;
        }
        // Card-centred transform -> the container's coordinates.
        whole.set(res.matrix);
        if (replace) {
            untilt(c.v);
            // Untransformed card (its own coordinates, centred) -> the style -> the container,
            // then cancel One UI's transform, which RenderNode applies after ours:
            // left/top · animation matrix · own transform.
            View v = c.v;
            whole.preTranslate(-v.getWidth() / 2f, -v.getHeight() / 2f);
            whole.postTranslate(c.cx, c.cy);
            if (v.getMatrix().invert(own)) whole.preConcat(own);
            whole.preTranslate(-v.getLeft(), -v.getTop());
            if (strength < 1f) {
                whole.getValues(vals);
                for (int i = 0; i < 9; i++) vals[i] = IDENT[i] + (vals[i] - IDENT[i]) * strength;
                whole.setValues(vals);
            }
        } else {
            whole.preTranslate(-c.cx, -c.cy);
            whole.postTranslate(c.cx, c.cy);
        }
        if (!replace) {
            Applied a0 = touched.get(target);
            if (a0 != null) unturn(target, a0);
        }
        apply(target, whole, res, density);
        if (trace && replace) {
            traceCorners(c);
            if (!envLogged) {
                envLogged = true;
                traceEnv(c.v);
            }
        }
    }


    /**
     * One UI's Tilt stack fakes a 3D lean inside each thumbnail: TaskSceneView skews its own
     * drawing by {@code tiltRadian} (a keystone in local coordinates). On the 3D cube's left faces
     * that lean is the opposite of the cube's real perspective and cancelled it, so the face
     * looked flat. The cube holds it at 0 (a hook on setTiltRadian catches One UI setting it as it
     * scrolls) and puts back the last value One UI asked for when the card leaves the cube.
     */
    /** Thumbnails whose tilt the cube holds at 0, with the last value One UI asked for. */
    static final Map<View, Double> HELD_TILT = new WeakHashMap<>();

    /** From the TaskSceneView.setTiltRadian hook: One UI sets the lean while it scrolls. */
    static boolean holdTilt(View thumb, double asked) {
        if (!HELD_TILT.containsKey(thumb)) return false;
        HELD_TILT.put(thumb, asked);
        return true;
    }

    private void untilt(View card) {
        View th = findThumb(card, 0);
        if (th == null) return;
        java.lang.reflect.Field f = tiltField(th.getClass());
        if (f == null) return;
        Applied a = touched.get(card);
        if (a == null) {
            a = new Applied();
            touched.put(card, a);
        }
        if (HELD_TILT.containsKey(th)) {
            a.turned = true;
            return;
        }
        try {
            HELD_TILT.put(th, f.getDouble(th));
            f.setDouble(th, 0d);
            th.invalidate();
            a.turned = true;
        } catch (Throwable ignored) {
        }
    }

    private void unturn(View v, Applied a) {
        if (!a.turned) return;
        a.turned = false;
        View th = findThumb(v, 0);
        if (th == null) return;
        Double was = HELD_TILT.remove(th);
        java.lang.reflect.Field f = tiltField(th.getClass());
        if (f == null || was == null) return;
        try {
            f.setDouble(th, was);
            th.invalidate();
        } catch (Throwable ignored) {
        }
    }

    private static Class<?> tiltClass;
    private static java.lang.reflect.Field tiltFieldCache;

    private static java.lang.reflect.Field tiltField(Class<?> k) {
        if (k == tiltClass) return tiltFieldCache;
        tiltClass = k;
        tiltFieldCache = null;
        for (Class<?> c = k; c != null && c != View.class; c = c.getSuperclass()) {
            for (java.lang.reflect.Field f : c.getDeclaredFields()) {
                if ((f.getType() == double.class || f.getType() == float.class) && f.getName().toLowerCase(java.util.Locale.US).contains("tilt")) {
                    f.setAccessible(true);
                    tiltFieldCache = f;
                    android.util.Log.i("TaskFx", "tilt field " + c.getName() + "." + f.getName());
                    return f;
                }
            }
        }
        android.util.Log.i("TaskFx", "no tilt field in " + k.getName());
        return null;
    }

    private final float[] corners = new float[8];
    private int overwrites;

    /** Something else (One UI, a running view Animation) replaced the matrix we set. */
    private boolean overwritten(View v, Applied a) {
        Matrix now = v.getAnimationMatrix();
        if (now != null && now.equals(a.matrix)) return false;
        overwrites++;
        return true;
    }
    private boolean envLogged;

    /** Once: who could be clipping a card (parents' draw overrides, clip flags, layers). */
    private static void traceEnv(View card) {
        StringBuilder sb = new StringBuilder("cube env");
        View x = card;
        for (int i = 0; i < 5 && x != null; i++) {
            sb.append(" | ").append(x.getClass().getName());
            for (Class<?> k = x.getClass(); k != null && k != View.class && k != ViewGroup.class
                    && !k.getName().startsWith("android."); k = k.getSuperclass()) {
                for (java.lang.reflect.Method m : k.getDeclaredMethods()) {
                    String n = m.getName();
                    if (n.equals("drawChild") || n.equals("dispatchDraw") || n.equals("draw") || n.equals("onDraw"))
                        sb.append(' ').append(k.getSimpleName()).append('.').append(n);
                }
            }
            sb.append(" layer").append(x.getLayerType())
                    .append(" outlineClip").append(x.getClipToOutline())
                    .append(" clipB").append(x.getClipBounds());
            if (x instanceof ViewGroup) {
                ViewGroup g = (ViewGroup) x;
                try {
                    java.lang.reflect.Field f = ViewGroup.class.getDeclaredField("mGroupFlags");
                    f.setAccessible(true);
                    sb.append(" staticTf").append((f.getInt(g) & 0x800) != 0);
                } catch (Throwable ignored) {
                }
                sb.append(" clipCh").append(g.getClipChildren()).append(" clipPad").append(g.getClipToPadding());
            }
            x = x.getParent() instanceof View ? (View) x.getParent() : null;
        }
        if (card instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) card;
            for (int i = 0; i < g.getChildCount(); i++) {
                View ch = g.getChildAt(i);
                sb.append(" || child ").append(ch.getClass().getName()).append(' ')
                        .append(ch.getLeft()).append(',').append(ch.getTop()).append(' ')
                        .append(ch.getWidth()).append('x').append(ch.getHeight())
                        .append(" layer").append(ch.getLayerType())
                        .append(" outlineClip").append(ch.getClipToOutline())
                        .append(" clipB").append(ch.getClipBounds());
            }
        }
        android.util.Log.i("TaskFx", sb.toString());
    }

    /** Where the card's corners really land (left/top · animation matrix · own transform). */
    private void traceCorners(Card c) {
        View v = c.v;
        Matrix t = new Matrix(v.getMatrix());
        Matrix am = v.getAnimationMatrix();
        if (am != null) t.postConcat(am);
        t.postTranslate(v.getLeft(), v.getTop());
        float w = v.getWidth(), h = v.getHeight();
        corners[0] = 0; corners[1] = 0; corners[2] = w; corners[3] = 0;
        corners[4] = 0; corners[5] = h; corners[6] = w; corners[7] = h;
        t.mapPoints(corners);
        android.view.animation.Animation an = v.getAnimation();
        Matrix live = v.getAnimationMatrix();
        float[] lv = new float[9];
        if (live != null) live.getValues(lv);
        StringBuilder sb = new StringBuilder("cube st").append(String.format(java.util.Locale.US, "%.2f", strength))
                .append(" ow").append(overwrites)
                .append(" fx").append(touched.get(v) != null && touched.get(v).effectKey != (((long) 64 << 48) | ((long) 64 << 32) | ((long) 64 << 16)) ? 1 : 0).append(" z").append(Math.round(v.getZ()))
                .append(String.format(java.util.Locale.US, " am[%.3f %.3f %.0f; %.3f %.3f %.0f; %.6f %.6f %.3f]",
                        lv[0], lv[1], lv[2], lv[3], lv[4], lv[5], lv[6], lv[7], lv[8]))
                .append(an != null ? " anim " + an.getClass().getName() : "")
                .append(" p").append(String.format(java.util.Locale.US, "%.2f", c.p))
                .append(" cx").append(Math.round(c.cx)).append(" off").append(Math.round(c.offset));
        sb.append(String.format(java.util.Locale.US, " TL%.0f,%.0f TR%.0f,%.0f BL%.0f,%.0f BR%.0f,%.0f",
                corners[0], corners[1], corners[2], corners[3], corners[4], corners[5], corners[6], corners[7]));
        // The thumbnail inside the card, which is what shows on screen.
        View th = findThumb(v, 0);
        if (th != null) {
            int[] o = {0, 0};
            View x = th;
            while (x != v && x.getParent() instanceof View) {
                o[0] += x.getLeft(); o[1] += x.getTop();
                x = (View) x.getParent();
            }
            sb.append(" thumb ").append(o[0]).append(',').append(o[1]).append(' ')
                    .append(th.getWidth()).append('x').append(th.getHeight())
                    .append(String.format(java.util.Locale.US, " s%.2f", th.getScaleX()));
            java.lang.reflect.Field tf = tiltField(th.getClass());
            try {
                if (tf != null) sb.append(String.format(java.util.Locale.US, " tilt%.4f was%.4f", tf.getDouble(th),
                        HELD_TILT.containsKey(th) ? HELD_TILT.get(th) : Double.NaN));
            } catch (Throwable ignored) {
            }
        }
        android.util.Log.i("TaskFx", sb.toString());
    }

    private static View findThumb(View v, int depth) {
        if (v.getClass().getName().endsWith("TaskSceneView")) return v;
        if (depth > 6 || !(v instanceof ViewGroup)) return null;
        ViewGroup g = (ViewGroup) v;
        for (int i = 0; i < g.getChildCount(); i++) {
            View r = findThumb(g.getChildAt(i), depth + 1);
            if (r != null) return r;
        }
        return null;
    }

    public boolean opening(Config cfg, long now) {
        return openStart >= 0 && now - openStart < Fx.openTotalMs(cfg, Math.max(lastCards, 1)) + 32;
    }

    public int cardCount() {
        return lastCards;
    }

    public boolean vertical() {
        return lastVertical;
    }

    public float step() {
        return lastStep;
    }

    private static final class Card {
        View v;
        float cx, cy, w, h; // centre in the container's content coordinates, visual size
        float p;
        float push;         // the card's own translation across the list (swipe to close)
        float offset;       // distance from the middle along the list, px
        float e = 1f, fade = 1f;
        int index;
    }

    private final List<Card> cards = new ArrayList<>();
    private final List<Card> pool = new ArrayList<>();

    private Card card(int i) {
        while (pool.size() <= i) pool.add(new Card());
        return pool.get(i);
    }

    private void measure(View v, Card c) {
        c.v = v;
        pt[0] = v.getWidth() / 2f;
        pt[1] = v.getHeight() / 2f;
        v.getMatrix().mapPoints(pt);
        c.cx = v.getLeft() + pt[0];
        c.cy = v.getTop() + pt[1];
        c.w = v.getWidth() * Math.abs(v.getScaleX());
        c.h = v.getHeight() * Math.abs(v.getScaleY());
        c.push = 0f;
    }

    /**
     * One frame. {@code density} converts the blur setting (dp) to pixels.
     *
     * @return true while something is still animating on its own (the opening), so the caller
     * keeps frames coming
     */
    private long frameNow;

    public boolean frame(ViewGroup container, CardTest test, Config cfg, long now, float density) {
        frameNow = now;
        cards.clear();
        int n = container.getChildCount();
        List<View> others = null;
        for (int i = 0; i < n; i++) {
            View ch = container.getChildAt(i);
            if (ch.getVisibility() != View.VISIBLE || ch.getWidth() == 0) continue;
            if (test.isCard(ch)) {
                Card c = card(cards.size());
                measure(ch, c);
                c.index = cards.size();
                cards.add(c);
            } else if (cfg.satellites) {
                if (others == null) others = new ArrayList<>();
                others.add(ch);
            }
        }
        lastCards = cards.size();
        if (cards.isEmpty() || !cfg.enabled) {
            resetAll();
            return false;
        }

        // Which way the list runs: decided once per opening, from the first frame with two or
        // more cards. Deciding every frame flipped it when a card was dragged up to close it in
        // Home Up's Tilt stack (cards only a quarter card apart sideways), and every card jumped.
        if (!haveOrientation && cards.size() > 1) {
            float minX = Float.MAX_VALUE, maxX = -Float.MAX_VALUE, minY = Float.MAX_VALUE, maxY = -Float.MAX_VALUE;
            for (Card c : cards) {
                minX = Math.min(minX, c.cx);
                maxX = Math.max(maxX, c.cx);
                minY = Math.min(minY, c.cy);
                maxY = Math.max(maxY, c.cy);
            }
            lastVertical = (maxY - minY) > (maxX - minX);
            haveOrientation = true;
        }
        boolean vertical = lastVertical;

        // Swipe to close: a card pushed across the list (up, or sideways in a vertical list),
        // measured against the median so a layout that offsets every card doesn't count.
        float[] push = new float[cards.size()];
        for (int i = 0; i < push.length; i++) {
            View v = cards.get(i).v;
            push[i] = vertical ? v.getTranslationX() : v.getTranslationY();
        }
        float[] sortedPush = push.clone();
        Arrays.sort(sortedPush);
        float median = sortedPush.length >= 3 ? sortedPush[sortedPush.length / 2] : 0f;
        for (int i = 0; i < push.length; i++) {
            float off = push[i] - median;
            Card c = cards.get(i);
            float across = vertical ? c.w : c.h;
            // Horizontal lists close upward; vertical ones either way.
            float amount = vertical ? Math.abs(off) : -off;
            c.push = amount > 0f ? Math.min(1f, amount / Math.max(1f, across * 0.9f)) : 0f;
        }

        // Each card's place in the list, in cards from the middle, continuous while scrolling.
        // Cards are numbered in layout order (where One UI lays them out, before its own
        // animations move them), so a card's number never changes while Home Up slides cards over
        // each other: in the Tilt stack opening the front card slides in across a pile of cards
        // still stacked on one spot, and ranking by where cards were drawn made it jump three
        // places in one frame. The middle of the screen is then placed among the cards' drawn
        // positions, made increasing in layout order (each at least a little past the one
        // before), so it moves smoothly with scrolling and with One UI's animations. A card being
        // pushed away to close is left out and placed by its own position.
        Card first = cards.get(0);
        float size = Math.max(1f, vertical ? first.h : first.w);
        List<Card> order = new ArrayList<>(cards.size());
        for (Card c : cards) if (c.push < 0.05f) order.add(c);
        if (order.isEmpty()) order.add(first);
        final boolean vert = vertical;
        order.sort((x, y) -> {
            float lx = vert ? x.v.getTop() + x.v.getHeight() / 2f : x.v.getLeft() + x.v.getWidth() / 2f;
            float ly = vert ? y.v.getTop() + y.v.getHeight() / 2f : y.v.getLeft() + y.v.getWidth() / 2f;
            return lx != ly ? Float.compare(lx, ly) : Integer.compare(x.index, y.index);
        });
        int m = order.size();
        float[] axis = new float[m];
        float minGap = size * 0.05f;
        for (int j = 0; j < m; j++) {
            Card c = order.get(j);
            float pos = vertical ? c.cy : c.cx;
            axis[j] = j == 0 ? pos : Math.max(pos, axis[j - 1] + minGap);
        }
        float ref = vertical ? container.getScrollY() + container.getHeight() / 2f
                : container.getScrollX() + container.getWidth() / 2f;
        float refRank = rankAt(axis, m, ref, size);
        // While Home Up's opening still has cards faded in a pile, their drawn positions say
        // little about order, and ranking against the pile held the front card at 1.4 cards off
        // centre. Blend from plain distance / card size toward the rank as the cards fade in.
        float minAlpha = 1f;
        for (Card c : order) minAlpha = Math.min(minAlpha, c.v.getAlpha()); // not a card being closed
        float w = Math.max(0f, Math.min(1f, (minAlpha - 0.25f) / 0.65f));
        w = w * w * (3f - 2f * w);
        for (Card c : cards) {
            float pos = vertical ? c.cy : c.cx;
            int j = order.indexOf(c);
            float ranked = (j >= 0 ? j : rankAt(axis, m, pos, size)) - refRank;
            float plain = (pos - ref) / size;
            c.p = w >= 1f ? ranked : plain + (ranked - plain) * w;
            c.offset = pos - ref;
        }
        // A nominal spacing, for the status line and styles that need a size.
        float step = m > 1 ? Math.max((axis[m - 1] - axis[0]) / (m - 1), size * 0.15f) : size;
        lastStep = step;

        if (trace) {
            StringBuilder sb = new StringBuilder(96 + cards.size() * 90);
            sb.append("f ").append(System.nanoTime() / 1_000_000 % 100_000)
                    .append(" scroll ").append(container.getScrollX()).append(',').append(container.getScrollY())
                    .append(" step ").append(Math.round(step)).append(vertical ? " V" : " H");
            for (Card c : cards) {
                View v = c.v;
                sb.append(String.format(java.util.Locale.US, " | #%d %s l%d t%d %dx%d tx%.0f ty%.0f s%.2f r%.1f rx%.1f ry%.1f cd%.0f pv%.0f,%.0f a%.2f cx%.0f p%.2f",
                        container.indexOfChild(v), Integer.toHexString(System.identityHashCode(v) & 0xfff),
                        v.getLeft(), v.getTop(), v.getWidth(), v.getHeight(), v.getTranslationX(), v.getTranslationY(), v.getScaleX(),
                        v.getRotation(), v.getRotationX(), v.getRotationY(), v.getCameraDistance(),
                        v.getPivotX(), v.getPivotY(), v.getAlpha(), c.cx, c.p));
            }
            android.util.Log.i("TaskFx", sb.toString()); // One UI Home drops debug-level lines
        }

        // Swipe speed in cards per second (+ = cards moving right or down), from the card nearest
        // the middle, followed from frame to frame. Smoothed.
        Card mid = cards.get(0);
        for (Card c : cards) if (Math.abs(c.p) < Math.abs(mid.p)) mid = c;
        long ns = System.nanoTime();
        if (lastNs != 0 && mid.v == lastMid) {
            float dt = (ns - lastNs) / 1e9f;
            if (dt > 0f && dt < 0.1f) {
                float dp = mid.p - lastMidP;
                float inst = Math.abs(dp) > 0.8f ? vel : dp / dt;
                vel += (inst - vel) * Math.min(1f, dt * 16f);
                if (dp == 0f && Math.abs(vel) < 0.02f) vel = 0f;
                if (cfg.sway) sway.step(vel, dt, cfg.intensity);
            }
        } else if (lastNs != 0) {
            // The middle card changed: keep the speed, step the sway.
            float dt = (ns - lastNs) / 1e9f;
            if (cfg.sway && dt > 0f && dt < 0.1f) sway.step(vel, dt, cfg.intensity);
        }
        lastNs = ns;
        lastMid = mid.v;
        lastMidP = mid.p;
        if (!cfg.sway) sway.reset();

        // Opening. Each card starts its own animation when One UI first shows it (the card in the
        // middle only appears once One UI has finished turning the app's window into it), at the
        // earliest its staggered slot; the middle card is left alone so that hand-off stays clean.
        boolean opening = openStart >= 0;
        if (opening && now - openStart > Fx.openTotalMs(cfg, 8) + 900) {
            openStart = -1;
            opening = false;
        }
        boolean stillOpening = false;
        // Face size for the 3D cube: the cards' laid-out size, the same for every card and every
        // frame (taking the nearest card's drawn size jumped 5% halfway through each swipe, when
        // the nearest card changed and One UI draws neighbours a little bigger).
        refSize = 0f;
        refAcross = 0f;
        for (Card c : cards) {
            refSize = Math.max(refSize, vertical ? c.v.getHeight() : c.v.getWidth());
            refAcross = Math.max(refAcross, vertical ? c.v.getWidth() : c.v.getHeight());
        }
        // Opening from an app: One UI's gesture layer covers the list, unstyled. Hold the style
        // back while it's there and ease it in over 220 ms once it goes, instead of all at once.
        View gl = gestureLayer.get();
        boolean overlay = now - sessionStart < 2000 && gl != null && gl.isAttachedToWindow()
                && gl.isShown() && gl.getAlpha() > 0.01f;
        if (overlay) {
            overlaySeen = true;
            strength = 0f;
            stillOpening = true;
        } else if (overlaySeen) {
            if (overlayGoneAt < 0) overlayGoneAt = now;
            float t = Math.min(1f, (now - overlayGoneAt) / 220f);
            strength = t * t * (3f - 2f * t);
            if (t < 1f) stillOpening = true;
        } else {
            strength = 1f;
        }
        // Cards (and their icons) One UI adds after the first frame fade in instead of popping.
        boolean firstFrame = sessionFrames++ == 0;

        for (Card c : cards) {
            View v = c.v;
            Long seen = firstSeen.get(v);
            if (seen == null) {
                seen = firstFrame ? Long.MIN_VALUE : now;
                firstSeen.put(v, seen);
            }
            float e = 1f;
            if (opening) {
                Long start = openAt.get(v);
                if (start == null && v.getAlpha() > 0.05f) {
                    start = Math.abs(c.p) < 0.5f ? Long.MIN_VALUE
                            : Math.max(now, openStart + openAt.size() * Fx.STAGGER_MS);
                    openAt.put(v, start);
                }
                if (start == null) {
                    e = 0f;
                    stillOpening = true;
                } else if (start != Long.MIN_VALUE) {
                    e = Fx.openProgress(cfg, now - start, 0);
                    if (now - start < Fx.openTotalMs(cfg, 0)) stillOpening = true;
                }
            }
            float fade = seen == Long.MIN_VALUE ? 1f : Math.min(1f, (now - seen) / FADE_IN_MS);
            if (fade < 1f) stillOpening = true;
            c.e = e;
            c.fade = fade;
            styleCard(c, c.v, cfg, step, vertical, density);
        }

        // Icons and labels that sit on or just above a card move with it. Each one is tied to its
        // card the first time it's seen (while the cards are still where One UI put them), so it
        // can't jump to a neighbour mid-swipe.
        if (others != null) {
            for (View o : others) {
                View ownerView = iconOwner.get(o);
                Card owner = null;
                if (ownerView != null) {
                    for (Card c : cards) if (c.v == ownerView) owner = c;
                }
                if (owner == null) {
                    owner = ownerOf(o, vertical);
                    if (owner != null) iconOwner.put(o, owner.v);
                }
                if (owner == null) {
                    reset(o);
                    continue;
                }
                styleCard(owner, o, cfg, step, vertical, density);
            }
        }

        // Pre-hidden views this frame didn't style (not a card or icon, e.g. Clear all): show.
        for (Map.Entry<View, Applied> en : new ArrayList<>(touched.entrySet())) {
            if (en.getValue().effectKey == Long.MIN_VALUE + 1) reset(en.getKey());
        }

        // Views that were cards before but aren't now (dismissed, recycled).
        if (touched.size() > cards.size() + (others == null ? 0 : others.size())) {
            for (View v : new ArrayList<>(touched.keySet())) {
                if (v.getParent() != container) reset(v);
            }
        }
        return stillOpening || vel != 0f || !sway.settled();
    }

    private final Card probe = new Card();

    private Card ownerOf(View o, boolean vertical) {
        measure(o, probe);
        Card best = null;
        float bestD = Float.MAX_VALUE;
        for (Card c : cards) {
            // Small next to the card, centred over it along the list, and on it or just above it.
            if (probe.w * probe.h > 0.35f * c.w * c.h) continue;
            float alongD = vertical ? Math.abs(probe.cy - c.cy) : Math.abs(probe.cx - c.cx);
            float alongHalf = (vertical ? c.h : c.w) / 2f;
            if (alongD > alongHalf) continue;
            if (vertical) {
                float left = c.cx - c.w / 2f, right = c.cx + c.w / 2f;
                if (probe.cx < left - c.w * 0.25f || probe.cx > right) continue;
            } else {
                float top = c.cy - c.h / 2f, bottom = c.cy + c.h / 2f;
                if (probe.cy < top - c.h * 0.25f || probe.cy > bottom) continue;
            }
            if (alongD < bestD) {
                bestD = alongD;
                best = c;
            }
        }
        return best;
    }


    private void apply(View v, Matrix inContainer, Fx.Result r, float density) {
        Applied a = touched.get(v);
        if (a == null) {
            a = new Applied();
            touched.put(v, a);
        }
        // The animation matrix works in the view's own frame, offset by its left/top.
        viewMat.set(inContainer);
        viewMat.preTranslate(v.getLeft(), v.getTop());
        viewMat.postTranslate(-v.getLeft(), -v.getTop());
        // RenderNode draws a view as left/top · animation matrix · its own transform (One UI's
        // translation, scale, rotation), so the animation matrix already lands on top of what One
        // UI does, in the parent's coordinates: no conjugation. (1.1.1-1.2.1 conjugated by the
        // card's transform, which applied One UI's side-card scale twice and kept the 3D cube's
        // faces from meeting.)
        if (viewMat.isIdentity()) {
            if (a.hasMatrix) {
                v.setAnimationMatrix(null);
                a.hasMatrix = false;
            }
        } else if (!a.hasMatrix || !a.matrix.equals(viewMat) || overwritten(v, a)) {
            a.matrix.set(viewMat);
            anim.set(viewMat);
            v.setAnimationMatrix(new Matrix(anim));
            a.hasMatrix = true;
        }

        // Colours, quantised so a slow scroll doesn't rebuild the effect every frame.
        int qb = Math.round(r.brightness * 64), qs = Math.round(r.saturation * 64),
                qa = Math.round(r.alpha * 64), qr = Math.round(r.blurPx * density * 2);
        long key = ((long) qb << 48) | ((long) qs << 32) | ((long) qa << 16) | (qr & 0xFFFF);
        if (key == a.effectKey) return;
        a.effectKey = key;
        boolean plain = qb == 64 && qs == 64 && qa == 64 && qr == 0;
        if (plain) {
            v.setRenderEffect(null);
            return;
        }
        RenderEffect fx = null;
        if (qr > 0) {
            float rad = qr / 2f;
            fx = RenderEffect.createBlurEffect(rad, rad, Shader.TileMode.DECAL);
        }
        if (qb != 64 || qs != 64 || qa != 64) {
            ColorMatrix cm = new ColorMatrix();
            cm.setSaturation(qs / 64f);
            float b = qb / 64f;
            ColorMatrix dim = new ColorMatrix(new float[]{
                    b, 0, 0, 0, 0,
                    0, b, 0, 0, 0,
                    0, 0, b, 0, 0,
                    0, 0, 0, qa / 64f, 0});
            cm.postConcat(dim);
            ColorMatrixColorFilter f = new ColorMatrixColorFilter(cm);
            fx = fx == null ? RenderEffect.createColorFilterEffect(f) : RenderEffect.createColorFilterEffect(f, fx);
        }
        v.setRenderEffect(fx);
    }

    /**
     * A card One UI just added: hide it until the next frame styles it. One UI can add a card
     * after this frame's styling already ran, and it was drawn unstyled for one frame (a grey
     * slab at the screen edge in 3D cube).
     */
    public void preHide(View v) {
        if (touched.containsKey(v)) return;
        Applied a = new Applied();
        a.effectKey = Long.MIN_VALUE + 1; // matches no real effect, so the next frame replaces it
        touched.put(v, a);
        ColorMatrix cm = new ColorMatrix();
        cm.setScale(1, 1, 1, 0);
        v.setRenderEffect(RenderEffect.createColorFilterEffect(new ColorMatrixColorFilter(cm)));
    }

    public void reset(View v) {
        Applied a = touched.remove(v);
        if (a == null) return;
        if (a.hasMatrix) v.setAnimationMatrix(null);
        unturn(v, a);
        if (a.effectKey != Long.MIN_VALUE) v.setRenderEffect(null);
    }

    /** Puts every card back exactly as One UI left it. */
    public void resetAll() {
        for (View v : new ArrayList<>(touched.keySet())) reset(v);
        touched.clear();
    }

    public boolean hasTouched() {
        return !touched.isEmpty();
    }
}
