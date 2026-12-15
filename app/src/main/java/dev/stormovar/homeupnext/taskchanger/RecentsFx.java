package dev.stormovar.homeupnext.taskchanger;

import android.content.Context;
import android.os.Bundle;
import android.os.SystemClock;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewParent;
import android.view.ViewTreeObserver;

import java.util.ArrayList;
import java.util.List;
import java.util.WeakHashMap;

import de.robv.android.xposed.XposedBridge;

/**
 * Runs inside One UI Home, one per window. Finds the task changer by looking for its cards, then
 * styles them every frame from a pre-draw listener.
 *
 * The cards are found by class: One UI's task thumbnail view, TaskSceneView (a class One UI Home
 * shares with Home Up), or failing that any view whose class name says it is a task card. Their
 * lowest common parent is the task changer, and its children that hold a thumbnail are the cards.
 * Nothing in One UI Home is hooked or changed for this; only the cards' extra animation layer.
 */
final class RecentsFx implements ViewTreeObserver.OnPreDrawListener {

    static final String TAG = "TaskFx: ";
    private static final long SCAN_EVERY_MS = 150, CONFIG_EVERY_MS = 400;

    /** Set by MainHook from One UI Home's class loader; null if this version doesn't have it. */
    static Class<?> sceneClass;

    private static final WeakHashMap<View, RecentsFx> BY_ROOT = new WeakHashMap<>();

    private final View root;
    private final CardEngine engine = new CardEngine();
    private final WeakHashMap<View, Boolean> cardCache = new WeakHashMap<>();
    private ViewGroup container;
    private Config cfg = new Config();
    private long lastScan, cfgAt;
    private boolean shown, reportNext;
    private int errors;
    private String lastReported;

    private RecentsFx(View root) {
        this.root = root;
    }

    static void attach(View root) {
        if (root == null || BY_ROOT.containsKey(root)) return;
        RecentsFx fx = new RecentsFx(root);
        BY_ROOT.put(root, fx);
        root.getViewTreeObserver().addOnPreDrawListener(fx);
        // A window's observer is replaced when it is attached: listen on the new one too.
        root.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
            @Override
            public void onViewAttachedToWindow(View v) {
                v.getViewTreeObserver().removeOnPreDrawListener(fx);
                v.getViewTreeObserver().addOnPreDrawListener(fx);
            }

            @Override
            public void onViewDetachedFromWindow(View v) {
                fx.engine.resetAll();
                fx.container = null;
                fx.shown = false;
            }
        });
    }

    // ---- per frame ------------------------------------------------------------------------------

    @Override
    public boolean onPreDraw() {
        if (errors > 5) return true;
        try {
            frame();
        } catch (Throwable t) {
            errors++;
            XposedBridge.log(TAG + "frame failed (" + errors + "): " + android.util.Log.getStackTraceString(t));
            try {
                engine.resetAll();
            } catch (Throwable ignored) {
            }
        }
        return true;
    }

    private void frame() {
        long now = SystemClock.uptimeMillis();
        ViewGroup c = container;
        if (c != null && (!c.isAttachedToWindow() || c.getRootView() != root)) {
            engine.resetAll();
            container = null;
            c = null;
            shown = false;
        }
        if (c == null) {
            if (now - lastScan < SCAN_EVERY_MS) return;
            lastScan = now;
            c = scan();
            if (c == null) return;
            container = c;
        }

        boolean visible = c.isShown() && c.getWidth() > 0 && c.getAlpha() > 0.01f;
        if (!visible) {
            if (shown) {
                shown = false;
                engine.resetAll();
                if (cfg.debug) XposedBridge.log(TAG + "task changer hidden");
            }
            return;
        }
        if (!shown) {
            shown = true;
            if (now - cfgAt > CONFIG_EVERY_MS) {
                cfg = Config.load(root.getContext());
                cfgAt = now;
            }
            engine.newSession(now, cfg.active() && cfg.open != Fx.OPEN_NONE);
            reportNext = cfg.debug;
        }
        if (!cfg.active()) {
            if (engine.hasTouched()) engine.resetAll();
            return;
        }
        CardEngine.trace = cfg.debug;
        boolean animating = engine.frame(c, this::isCard, cfg, now, root.getResources().getDisplayMetrics().density);
        if (animating) c.postInvalidateOnAnimation();
        if (reportNext && engine.cardCount() > 0) {
            reportNext = false;
            report(c, false);
        }
    }

    // ---- finding the task changer -----------------------------------------------------------------

    private boolean isScene(View v) {
        if (sceneClass != null) return sceneClass.isInstance(v);
        String n = v.getClass().getSimpleName();
        return n.contains("TaskScene") || n.equals("TaskView") || n.contains("TaskThumbnail");
    }

    /** A child of the task changer is a card when it is, or holds, a task thumbnail. */
    private boolean isCard(View child) {
        Boolean b = cardCache.get(child);
        if (b == null) {
            b = holdsScene(child, 0);
            cardCache.put(child, b);
        }
        return b;
    }

    private boolean holdsScene(View v, int depth) {
        if (isScene(v)) return true;
        if (depth > 6 || !(v instanceof ViewGroup)) return false;
        ViewGroup g = (ViewGroup) v;
        for (int i = 0; i < g.getChildCount(); i++) if (holdsScene(g.getChildAt(i), depth + 1)) return true;
        return false;
    }

    private ViewGroup scan() {
        List<View> scenes = new ArrayList<>();
        collect(root, scenes, 0);
        if (scenes.size() < 2) return null;
        // Lowest common parent of all thumbnails.
        List<ViewParent> chain = new ArrayList<>();
        for (ViewParent p = scenes.get(0).getParent(); p != null; p = p.getParent()) chain.add(p);
        int best = 0;
        for (int i = 1; i < scenes.size(); i++) {
            int idx = -1;
            for (ViewParent p = scenes.get(i).getParent(); p != null; p = p.getParent()) {
                idx = chain.indexOf(p);
                if (idx >= 0) break;
            }
            if (idx < 0) return null;
            best = Math.max(best, idx);
        }
        ViewParent lca = chain.get(best);
        if (!(lca instanceof ViewGroup)) return null;
        ViewGroup g = (ViewGroup) lca;
        int cardChildren = 0;
        cardCache.clear();
        for (int i = 0; i < g.getChildCount(); i++) if (isCard(g.getChildAt(i))) cardChildren++;
        if (cardChildren < 2) return null; // e.g. one split-screen pair: wait for more cards
        // While Recents opens from an app, One UI's gesture layer (com.honeyspace.gesture...) draws
        // its own row of full-screen "cards" holding the shrinking app window. Styling those
        // swapped the side cards for a frame at the hand-over: leave that layer alone.
        boolean gesture = g.getClass().getName().contains(".gesture.");
        for (int i = 0; i < g.getChildCount() && !gesture; i++) {
            View ch = g.getChildAt(i);
            if (isCard(ch) && ch.getWidth() >= root.getWidth() * 0.9f && ch.getHeight() >= root.getHeight() * 0.8f) gesture = true;
        }
        if (gesture) {
            // Remember it, so the real list can wait for it to go before showing its style.
            CardEngine.gestureLayer = new java.lang.ref.WeakReference<>(g);
            return null;
        }
        watchAdds(g);
        report(g, true);
        return g;
    }

    /** Pre-hides cards One UI adds to the list (see {@link CardEngine#preHide}). */
    private final class AddWatcher implements ViewGroup.OnHierarchyChangeListener {
        final ViewGroup.OnHierarchyChangeListener inner;

        AddWatcher(ViewGroup.OnHierarchyChangeListener inner) {
            this.inner = inner;
        }

        @Override
        public void onChildViewAdded(View parent, View child) {
            if (inner != null) inner.onChildViewAdded(parent, child);
            try {
                if (shown && cfg.active() && parent == container) engine.preHide(child);
            } catch (Throwable ignored) {
            }
        }

        @Override
        public void onChildViewRemoved(View parent, View child) {
            if (inner != null) inner.onChildViewRemoved(parent, child);
        }
    }

    private void watchAdds(ViewGroup g) {
        try {
            Object old = de.robv.android.xposed.XposedHelpers.getObjectField(g, "mOnHierarchyChangeListener");
            if (old instanceof AddWatcher) return;
            g.setOnHierarchyChangeListener(new AddWatcher((ViewGroup.OnHierarchyChangeListener) old));
        } catch (Throwable t) {
            XposedBridge.log(TAG + "can't watch card adds: " + t);
        }
    }

    private void collect(View v, List<View> out, int depth) {
        if (v.getVisibility() != View.VISIBLE || depth > 40) return;
        if (isScene(v)) {
            if (v.getWidth() > 0 && v.isShown()) out.add(v);
            return;
        }
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) collect(g.getChildAt(i), out, depth + 1);
        }
    }

    // ---- status for the settings screen and the Vector log ---------------------------------------

    private void report(ViewGroup c, boolean found) {
        StringBuilder chain = new StringBuilder(c.getClass().getName());
        int up = 0;
        for (ViewParent p = c.getParent(); p != null && up < 4; p = p.getParent(), up++) {
            chain.append(" < ").append(p.getClass().getSimpleName());
        }
        String card = "?";
        for (int i = 0; i < c.getChildCount(); i++) {
            if (isCard(c.getChildAt(i))) {
                card = c.getChildAt(i).getClass().getName();
                break;
            }
        }
        String s = "Found the task changer: " + c.getClass().getSimpleName() + ", cards " + card
                + (sceneClass != null ? "" : " (found by name)")
                + (found ? "" : ", " + engine.cardCount() + " cards, " + (engine.vertical() ? "vertical" : "horizontal")
                + ", step " + Math.round(engine.step()) + " px");
        if (s.equals(lastReported)) return;
        lastReported = s;
        XposedBridge.log(TAG + s + " | " + chain);
        Context ctx = root.getContext();
        try {
            Bundle b = new Bundle();
            b.putString("container", chain.toString());
            ctx.getContentResolver().call(Config.URI, "status", s, b);
        } catch (Throwable ignored) {
        }
    }
}
