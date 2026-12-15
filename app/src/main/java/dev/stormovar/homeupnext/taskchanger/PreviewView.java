package dev.stormovar.homeupnext.taskchanger;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Outline;
import android.graphics.Paint;
import android.graphics.RectF;
import android.os.SystemClock;
import android.view.MotionEvent;
import android.view.VelocityTracker;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;
import android.view.ViewTreeObserver;
import android.widget.FrameLayout;

import dev.stormovar.homeupnext.ui.M3;

/**
 * A pretend task changer: a row of made-up app cards, each with its icon above it, that you can
 * drag. The same {@link CardEngine} as the hook styles it, so what you see here is what One UI
 * Home will do (One UI's own card spacing and size differ a little per layout type).
 */
public final class PreviewView extends FrameLayout implements ViewTreeObserver.OnPreDrawListener {

    private static final int[][] APPS = {
            {0xFF4285F4, 0xFFE8F0FE}, {0xFF34A853, 0xFFE6F4EA}, {0xFFFB8C00, 0xFFFFF3E0},
            {0xFF8E24AA, 0xFFF3E5F5}, {0xFFE53935, 0xFFFFEBEE}, {0xFF00897B, 0xFFE0F2F1},
            {0xFF3949AB, 0xFFE8EAF6},
    };

    private final FrameLayout row;
    private final CardEngine engine = new CardEngine();
    private final float dp;
    private final int cardW, cardH, step, iconSize;
    private Config cfg = new Config();
    private float lastX, downX, downScroll;
    private boolean dragging, closing;
    private float downY;
    private ValueAnimator closeAnim;
    private VelocityTracker vt;
    private ValueAnimator settle;

    public PreviewView(Context c) {
        super(c);
        dp = getResources().getDisplayMetrics().density;
        cardW = Math.round(118 * dp);
        cardH = Math.round(250 * dp);
        step = Math.round(134 * dp);
        iconSize = Math.round(30 * dp);
        setClipChildren(false);

        row = new FrameLayout(c) {
            @Override
            protected void onLayout(boolean changed, int l, int t, int r, int b) {
                int cy = (b - t) / 2 + Math.round(14 * dp);
                int x0 = (r - l) / 2;
                int n = getChildCount() / 2;
                for (int i = 0; i < n; i++) {
                    View card = getChildAt(i * 2), icon = getChildAt(i * 2 + 1);
                    int cx = x0 + i * step;
                    card.layout(cx - cardW / 2, cy - cardH / 2, cx + cardW / 2, cy + cardH / 2);
                    int iy = cy - cardH / 2 - iconSize - Math.round(10 * dp);
                    icon.layout(cx - iconSize / 2, iy, cx + iconSize / 2, iy + iconSize);
                }
            }
        };
        row.setClipChildren(false);
        row.setClipToPadding(false);
        for (int i = 0; i < APPS.length; i++) {
            View card = new FakeApp(c, APPS[i][0], APPS[i][1], i);
            card.setTag("card");
            card.setOutlineProvider(new ViewOutlineProvider() {
                @Override
                public void getOutline(View v, Outline o) {
                    o.setRoundRect(0, 0, v.getWidth(), v.getHeight(), 22 * dp);
                }
            });
            card.setClipToOutline(true);
            row.addView(card, new LayoutParams(cardW, cardH));
            View icon = new Icon(c, APPS[i][0]);
            row.addView(icon, new LayoutParams(iconSize, iconSize));
        }
        addView(row, new LayoutParams(-1, -1));
        post(() -> row.scrollTo(step * (APPS.length - 1), 0)); // most recent app, like One UI
        getViewTreeObserver().addOnPreDrawListener(this);
    }

    public void setConfig(Config c) {
        cfg = c;
        invalidate();
        row.invalidate();
    }

    /** Plays the opening animation again. */
    public void replay() {
        if (settle != null) settle.cancel();
        row.scrollTo(step * (APPS.length - 1), 0);
        engine.startOpen(SystemClock.uptimeMillis());
        row.postInvalidateOnAnimation();
    }

    /** The card in the middle and its icon. */
    private View[] middle() {
        int i = Math.round(row.getScrollX() / (float) step);
        i = Math.max(0, Math.min(APPS.length - 1, i));
        return new View[]{row.getChildAt(i * 2), row.getChildAt(i * 2 + 1)};
    }

    private void push(float ty) {
        for (View v : middle()) v.setTranslationY(ty);
        row.invalidate();
    }

    /** Shows the swipe-to-close effect: the middle card goes most of the way up and comes back. */
    public void demoClose() {
        if (closeAnim != null) closeAnim.cancel();
        if (settle != null) settle.cancel();
        row.scrollTo(Math.round(row.getScrollX() / (float) step) * step, 0);
        closeAnim = ValueAnimator.ofFloat(0f, -0.8f * cardH, -0.8f * cardH, 0f);
        closeAnim.setDuration(1300);
        closeAnim.setInterpolator(new android.view.animation.AccelerateDecelerateInterpolator());
        closeAnim.addUpdateListener(a -> push((float) a.getAnimatedValue()));
        closeAnim.start();
    }

    @Override
    public boolean onPreDraw() {
        Config c = cfg;
        boolean anim = engine.frame(row, v -> "card".equals(v.getTag()), c, SystemClock.uptimeMillis(), dp);
        if (anim) row.postInvalidateOnAnimation();
        return true;
    }

    @Override
    protected void onDetachedFromWindow() {
        getViewTreeObserver().removeOnPreDrawListener(this);
        super.onDetachedFromWindow();
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        getViewTreeObserver().removeOnPreDrawListener(this);
        getViewTreeObserver().addOnPreDrawListener(this);
    }

    // ---- dragging -------------------------------------------------------------------------------

    @Override
    public boolean onInterceptTouchEvent(MotionEvent e) {
        return true;
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                if (settle != null) settle.cancel();
                if (closeAnim != null) closeAnim.cancel();
                push(0f);
                closing = false;
                downY = e.getY();
                downX = lastX = e.getX();
                downScroll = row.getScrollX();
                dragging = false;
                vt = VelocityTracker.obtain();
                vt.addMovement(e);
                return true;
            case MotionEvent.ACTION_MOVE: {
                if (vt != null) vt.addMovement(e);
                float dy = e.getY() - downY;
                if (!dragging && !closing && dy < -6 * dp && Math.abs(dy) > Math.abs(e.getX() - downX)) {
                    // Swiping the middle card up: try the swipe-to-close effect (it comes back).
                    closing = true;
                    ViewGroup p = (ViewGroup) getParent();
                    if (p != null) p.requestDisallowInterceptTouchEvent(true);
                }
                if (closing) {
                    push(Math.min(0f, dy));
                    return true;
                }
                if (!dragging && Math.abs(e.getX() - downX) > 6 * dp) {
                    dragging = true;
                    ViewGroup p = (ViewGroup) getParent();
                    if (p != null) p.requestDisallowInterceptTouchEvent(true);
                }
                if (dragging) {
                    float target = downScroll - (e.getX() - downX);
                    float max = step * (APPS.length - 1);
                    // Rubber band past the ends.
                    if (target < 0) target = target / 3f;
                    else if (target > max) target = max + (target - max) / 3f;
                    row.scrollTo(Math.round(target), 0);
                }
                lastX = e.getX();
                return true;
            }
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL: {
                if (closing) {
                    closing = false;
                    if (vt != null) {
                        vt.recycle();
                        vt = null;
                    }
                    float from = middle()[0].getTranslationY();
                    if (closeAnim != null) closeAnim.cancel();
                    closeAnim = ValueAnimator.ofFloat(from, 0f);
                    closeAnim.setInterpolator(new M3.Spring(0.7f, 260f));
                    closeAnim.setDuration(new M3.Spring(0.7f, 260f).durationMs);
                    closeAnim.addUpdateListener(a -> push((float) a.getAnimatedValue()));
                    closeAnim.start();
                    return true;
                }
                float v = 0;
                if (vt != null) {
                    vt.addMovement(e);
                    vt.computeCurrentVelocity(1000);
                    v = vt.getXVelocity();
                    vt.recycle();
                    vt = null;
                }
                float projected = row.getScrollX() - v * 0.18f;
                int idx = Math.round(projected / step);
                idx = Math.max(0, Math.min(APPS.length - 1, idx));
                float from = row.getScrollX(), to = idx * step;
                settle = M3.spring(from, to, 0.85f, 220f, x -> row.scrollTo(Math.round(x), 0));
                return true;
            }
            default:
                return true;
        }
    }

    // ---- made-up apps ---------------------------------------------------------------------------

    private static final class FakeApp extends View {
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final int accent, tint, kind;
        private final RectF r = new RectF();

        FakeApp(Context c, int accent, int tint, int kind) {
            super(c);
            this.accent = accent;
            this.tint = tint;
            this.kind = kind;
        }

        @Override
        protected void onDraw(Canvas c) {
            float w = getWidth(), h = getHeight(), d = getResources().getDisplayMetrics().density;
            c.drawColor(tint);
            p.setColor(accent);
            c.drawRect(0, 0, w, h * 0.16f, p);
            p.setColor(0x33FFFFFF);
            r.set(w * 0.08f, h * 0.06f, w * 0.6f, h * 0.1f);
            c.drawRoundRect(r, 4 * d, 4 * d, p);
            if (kind % 2 == 0) {
                p.setColor(M3.alpha(accent, 0.35f));
                r.set(w * 0.08f, h * 0.2f, w * 0.92f, h * 0.48f);
                c.drawRoundRect(r, 10 * d, 10 * d, p);
            } else {
                for (int i = 0; i < 3; i++) {
                    p.setColor(M3.alpha(accent, 0.25f + i * 0.12f));
                    c.drawCircle(w * (0.22f + i * 0.28f), h * 0.3f, w * 0.1f, p);
                }
            }
            p.setColor(0x22000000);
            for (int i = 0; i < 6; i++) {
                float y = h * (0.55f + i * 0.065f);
                r.set(w * 0.08f, y, w * (i % 3 == 2 ? 0.55f : 0.92f), y + 5 * d);
                c.drawRoundRect(r, 3 * d, 3 * d, p);
            }
        }
    }

    private static final class Icon extends View {
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final int color;

        Icon(Context c, int color) {
            super(c);
            this.color = color;
        }

        @Override
        protected void onDraw(Canvas c) {
            float w = getWidth(), h = getHeight();
            p.setColor(color);
            c.drawRoundRect(0, 0, w, h, w * 0.32f, h * 0.32f, p);
            p.setColor(0xCCFFFFFF);
            c.drawCircle(w / 2, h / 2, w * 0.2f, p);
        }
    }
}
