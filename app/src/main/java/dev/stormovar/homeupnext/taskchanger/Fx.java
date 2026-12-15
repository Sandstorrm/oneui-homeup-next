package dev.stormovar.homeupnext.taskchanger;

import android.graphics.Camera;
import android.graphics.Matrix;

/**
 * The math behind every style and opening animation. Pure functions of a card's position, so the
 * hook inside One UI Home and the preview in the settings app draw exactly the same thing.
 *
 * Positions are in "steps": p = 0 is the card in the middle of the task changer, p = 1 the next
 * card along the scroll direction, p = -1 the previous one, with fractions while scrolling. Every
 * transform is built for a horizontal list in card-centred coordinates; vertical lists get the same
 * transform turned a quarter turn (see {@link #transform}).
 */
public final class Fx {

    private Fx() {
    }

    // ---- styles ---------------------------------------------------------------------------------

    public static final int NONE = 0, COVER_FLOW = 1, CAROUSEL = 2, CUBE = 3, ARC = 4, FAN = 5,
            DEPTH = 6, WAVE = 7, TUMBLE = 8, SPIRAL = 9, ACCORDION = 10, ELASTIC = 11, CUBE_3D = 12;

    public static final String[] STYLE_NAMES = {
            "None", "Cover flow", "Carousel", "Cube", "Arc", "Fan", "Depth", "Wave", "Tumble", "Spiral",
            "Accordion", "Elastic", "3D cube",
    };
    public static final String[] STYLE_HINTS = {
            "One UI's own layout, untouched",
            "Side cards turn away like album covers",
            "Cards line the inside of a ring around you",
            "Cards fold over each other like faces of a cube",
            "Cards ride a gentle smile-shaped curve",
            "Cards spread like a hand of playing cards",
            "Cards sink into the distance away from the middle",
            "Cards bob up and down on a wave as you scroll",
            "Side cards tip back like a flip chart",
            "Cards twist around their centre as they pass",
            "Side cards fold up in a zigzag, like a folding screen",
            "Cards stretch apart and lean into a fast swipe, then spring back",
            "The cards are the sides of a solid cube that turns as you swipe",
    };

    // ---- swipe to close -------------------------------------------------------------------------

    public static final int CLOSE_NONE = 0, CLOSE_SHRINK = 1, CLOSE_SPIN = 2, CLOSE_FLING = 3, CLOSE_DISSOLVE = 4;

    public static final String[] CLOSE_NAMES = {"None", "Shrink", "Spin away", "Fling back", "Dissolve"};
    public static final String[] CLOSE_HINTS = {
            "The card slides away as One UI shows it",
            "The card shrinks and fades as you push it away",
            "The card spins and shrinks on its way out",
            "The card tips back into the distance",
            "The card blurs and fades into nothing",
    };

    /** Per-card motion the hook measures: list position, swipe speed, sway and swipe-to-close. */
    public static final class Motion {
        /** The card's place in the list, for styles that alternate (Accordion). */
        public int index;
        /** Scroll speed in cards per second, + = cards moving right (or down). */
        public float vel;
        /** Sway angle in degrees (see {@link Sway}). */
        public float sway;
        /** 0..1 how far the card has been pushed away to close it. */
        public float close;
        /** The card's real distance from the middle along the list, px, when {@link #hasOffset}. */
        public float offset;
        public boolean hasOffset;
        /** Size along the list of the card nearest the middle, px (0 = unknown). */
        public float refSize;
        /** The same across the list (card height in a sideways list), px (0 = unknown). */
        public float refAcross;

        void clear() {
            index = 0;
            vel = sway = close = 0f;
        }
    }

    private static final Motion STILL = new Motion();

    /**
     * Cards hang from a pin above their top edge and swing against the swipe, then settle: a
     * damped spring driven by the scroll speed.
     */
    public static final class Sway {
        public float angle, speed; // degrees, degrees/s

        public void step(float vel, float dt, int intensity) {
            dt = Math.min(dt, 0.05f);
            float target = clamp(-vel * 2.6f * intensity / 100f, -26f, 26f);
            for (int i = 0; i < 4; i++) {
                float h = dt / 4;
                speed += (120f * (target - angle) - 9f * speed) * h;
                angle += speed * h;
            }
            if (target == 0 && Math.abs(angle) < 0.01f && Math.abs(speed) < 0.05f) angle = speed = 0;
        }

        public boolean settled() {
            return angle == 0 && speed == 0;
        }

        public void reset() {
            angle = speed = 0;
        }
    }

    // ---- opening animations ---------------------------------------------------------------------

    public static final int OPEN_NONE = 0, OPEN_SPREAD = 1, OPEN_RISE = 2, OPEN_POP = 3, OPEN_SWING = 4,
            OPEN_DEAL = 5;

    public static final String[] OPEN_NAMES = {"None", "Spread", "Rise", "Pop", "Swing", "Deal"};
    public static final String[] OPEN_HINTS = {
            "Cards appear the way One UI shows them",
            "Cards start stacked in the middle and fan out",
            "Cards float up from below, one after another",
            "Cards pop in with a little bounce",
            "Cards swing down from their top edge",
            "Cards fly in from the side like a dealt deck",
    };

    /** Delay between neighbouring cards in an opening animation. */
    public static final long STAGGER_MS = 55;

    // ---- result ---------------------------------------------------------------------------------

    /** What to do to one card: a transform about its centre, and how its colours change. */
    public static final class Result {
        public final Matrix matrix = new Matrix();
        /** 1 = normal brightness, 0 = black. */
        public float brightness = 1f;
        /** 1 = full colour, 0 = black and white. */
        public float saturation = 1f;
        public float alpha = 1f;
        /** Blur radius in pixels. */
        public float blurPx = 0f;
    }

    // ---- 3D helpers -----------------------------------------------------------------------------

    private static final Camera CAM = new Camera();
    private static final Matrix TMP = new Matrix(), ROT = new Matrix();
    /** Sign of Camera.rotateY that makes the right edge go away from you (and rotateX the bottom). */
    private static final float RIGHT_AWAY_Y, BOTTOM_AWAY_X;

    static {
        RIGHT_AWAY_Y = edgeAwaySign(true);
        BOTTOM_AWAY_X = edgeAwaySign(false);
    }

    /** Works the sign out numerically, so no assumption about Camera's conventions is needed. */
    private static float edgeAwaySign(boolean yAxis) {
        Camera c = new Camera();
        c.save();
        if (yAxis) c.rotateY(20);
        else c.rotateX(20);
        Matrix m = new Matrix();
        c.getMatrix(m);
        c.restore();
        // Length of the right (or bottom) edge versus the left (or top) edge after the turn.
        float[] pts = yAxis
                ? new float[]{100, -100, 100, 100, -100, -100, -100, 100}
                : new float[]{-100, 100, 100, 100, -100, -100, 100, -100};
        m.mapPoints(pts);
        float far = Math.abs(yAxis ? pts[3] - pts[1] : pts[2] - pts[0]);
        float near = Math.abs(yAxis ? pts[7] - pts[5] : pts[6] - pts[4]);
        return far < near ? 1f : -1f;
    }

    /**
     * Turns the card about the vertical axis through x = pivotX so that the edge on side
     * {@code awaySide} (+1 right, -1 left) moves away from you by {@code deg} degrees.
     */
    private static void turnY(Matrix out, float awaySide, float deg, float pivotX, float dist) {
        if (deg == 0f) return;
        CAM.save();
        CAM.setLocation(0, 0, -dist / 72f);
        CAM.rotateY(deg * awaySide * RIGHT_AWAY_Y);
        CAM.getMatrix(ROT);
        CAM.restore();
        ROT.preTranslate(-pivotX, 0);
        ROT.postTranslate(pivotX, 0);
        out.postConcat(ROT);
    }

    /** Same about the horizontal axis through y = pivotY; {@code awaySide} +1 bottom, -1 top. */
    private static void turnX(Matrix out, float awaySide, float deg, float pivotY, float dist) {
        if (deg == 0f) return;
        CAM.save();
        CAM.setLocation(0, 0, -dist / 72f);
        CAM.rotateX(deg * awaySide * BOTTOM_AWAY_X);
        CAM.getMatrix(ROT);
        CAM.restore();
        ROT.preTranslate(0, -pivotY);
        ROT.postTranslate(0, pivotY);
        out.postConcat(ROT);
    }

    /** Sign of Camera.translate's z that moves a card away from you. */
    private static final float Z_AWAY;

    static {
        Camera c = new Camera();
        c.save();
        c.translate(0, 0, 200);
        Matrix m = new Matrix();
        c.getMatrix(m);
        c.restore();
        float[] pt = {100, 0};
        m.mapPoints(pt);
        Z_AWAY = Math.abs(pt[0]) < 100 ? 1f : -1f;
    }

    /**
     * A face of a cube {@code size} wide seen from outside, turned {@code deg} (+ = right edge
     * away) about the cube's vertical axis, which sits {@code size / 2} behind the screen at the
     * middle of the list. {@code natural} is where the card really is, relative to that middle:
     * the projection is centred on the middle, not on the card, so both visible faces share one
     * vanishing point and meet exactly at their common edge.
     */
    private static void cubeFace(Matrix out, float deg, float size, float back, float natural, float dist) {
        double th = Math.toRadians(deg);
        float r = size / 2f;
        float x = (float) (r * Math.sin(th));
        float z = (float) (r * (1 - Math.cos(th))) + back; // away from you
        CAM.save();
        CAM.setLocation(0, 0, -dist / 72f);
        CAM.translate(x, 0, z * Z_AWAY);
        CAM.rotateY(deg * RIGHT_AWAY_Y);
        CAM.getMatrix(ROT);
        CAM.restore();
        ROT.postTranslate(-natural, 0);
        out.postConcat(ROT);
    }

    private static float clamp(float v, float lo, float hi) {
        return v < lo ? lo : (v > hi ? hi : v);
    }

    // ---- the transform --------------------------------------------------------------------------

    /**
     * Fills {@code r} for a card at position {@code p}.
     *
     * @param w        card size along the scroll direction (px)
     * @param h        card size across it (px)
     * @param step     distance between neighbouring card centres (px)
     * @param vertical the list scrolls up and down
     * @param openE    opening animation progress for this card, 0..1 (may overshoot), or 1 when done
     */
    public static void transform(Config cfg, float p, float w, float h, float step, boolean vertical,
                                 float openE, Result r) {
        transform(cfg, p, w, h, step, vertical, openE, STILL, r);
    }

    /** As above, with the card's measured motion (index, swipe speed, sway, swipe-to-close). */
    public static void transform(Config cfg, float p, float w, float h, float step, boolean vertical,
                                 float openE, Motion mo, Result r) {
        Matrix m = r.matrix;
        m.reset();
        r.brightness = 1f;
        r.saturation = 1f;
        r.alpha = 1f;
        r.blurPx = 0f;
        if (!cfg.enabled) return;

        float k = cfg.intensity / 100f;
        float ap = Math.abs(p), s = Math.signum(p), a1 = Math.min(ap, 1f), a2 = Math.min(ap, 2f);
        float dist = Math.max(w, h) * 3.2f; // camera distance: mild, natural perspective
        float alphaMul = 1f, closeBlur = 0f, shade = 1f;
        // Where the card really is, relative to the middle (styles that place cards themselves
        // undo this). Home Up's layouts don't space cards evenly, so p * step is only a guess.
        float natural = mo.hasOffset ? mo.offset : p * step;

        // Swipe to close, in the card's own plane before the style places it.
        float d = clamp(mo.close, 0f, 1f);
        if (d > 0f) {
            switch (cfg.close) {
                case CLOSE_SHRINK:
                    m.postScale(1f - 0.5f * d, 1f - 0.5f * d);
                    alphaMul *= 1f - 0.6f * d;
                    break;
                case CLOSE_SPIN:
                    m.postRotate(((mo.index & 1) == 0 ? 1f : -1f) * d * 55f);
                    m.postScale(1f - 0.35f * d, 1f - 0.35f * d);
                    break;
                case CLOSE_FLING:
                    turnX(m, -1f, d * 60f, 0, dist);
                    m.postScale(1f - 0.25f * d, 1f - 0.25f * d);
                    alphaMul *= 1f - 0.4f * d;
                    break;
                case CLOSE_DISSOLVE:
                    m.postScale(1f + 0.12f * d, 1f + 0.12f * d);
                    closeBlur = 28f * d;
                    alphaMul *= 1f - 0.8f * d;
                    break;
                default:
                    break;
            }
        }

        // Sway: hung from a pin just above the card's top edge.
        if (cfg.sway && mo.sway != 0f) m.postRotate(mo.sway, 0, -h / 2f - h * 0.15f);

        switch (cfg.style) {
            case COVER_FLOW: {
                turnY(m, s, a1 * 55f * k, 0, dist);
                float sc = 1f - 0.08f * a2 * k;
                m.postScale(sc, sc);
                m.postTranslate(-s * w * 0.10f * a1 * k, 0);
                break;
            }
            case CAROUSEL: {
                turnY(m, -s, clamp(ap * 30f * k, 0f, 75f), 0, dist);
                float sc = 1f - 0.06f * a2 * k;
                m.postScale(sc, sc);
                break;
            }
            case CUBE: {
                // Hinged on the edge that faces the middle card.
                turnY(m, s, Math.min(a1 * 70f * k, 85f), -s * w / 2f, dist);
                break;
            }
            case ARC: {
                // The dip grows with distance, but gently past two cards, so a card coming in from
                // the edge doesn't swoop down from far below.
                float pc = clamp(p, -3f, 3f), apc = Math.abs(pc);
                float dip = apc <= 1.5f ? apc * apc : 2.25f + (apc - 1.5f) * 1.2f;
                m.postRotate(pc * 7f * k);
                m.postTranslate(0, dip * h * 0.045f * k);
                break;
            }
            case FAN: {
                m.postRotate(clamp(p, -4f, 4f) * 6f * k, 0, h * 1.25f);
                break;
            }
            case DEPTH: {
                float sc = Math.max(0.3f, 1f - Math.min(ap, 2.5f) * 0.13f * k);
                m.postScale(sc, sc);
                break;
            }
            case WAVE: {
                // Zig-zag at rest (up, down, up...), a rolling wave with a wobble while scrolling.
                m.postRotate((float) Math.sin(p * Math.PI) * 4f * k);
                m.postTranslate(0, (float) -Math.sin(p * Math.PI / 2) * h * 0.07f * k);
                break;
            }
            case TUMBLE: {
                turnX(m, -1f, a1 * 35f * k, 0, dist);
                float sc = 1f - 0.05f * a1;
                m.postScale(sc, sc);
                break;
            }
            case SPIRAL: {
                m.postRotate(clamp(p, -4f, 4f) * 20f * k);
                float sc = 1f - 0.10f * a2 * k;
                m.postScale(sc, sc);
                break;
            }
            case ACCORDION: {
                // Neighbours fold the opposite way, so their shared edges meet in a zigzag, and the
                // folded cards close up next to the middle one.
                float fold = 68f * Math.min(k, 1.3f);
                turnY(m, (mo.index & 1) == 0 ? 1f : -1f, fold * a1, 0, dist);
                float cos = (float) Math.cos(Math.toRadians(fold));
                float x = ap <= 1f ? s * a1 * (w / 2f + w * cos / 2f) : s * (w / 2f + (ap - 0.5f) * w * cos);
                m.postTranslate(x - natural, 0);
                break;
            }
            case CUBE_3D: {
                // Only the two faces turning through the middle show; a face turned edge-on is
                // gone. The cube backs off a little mid-turn so its edge never pokes out of the
                // screen, and turned faces darken as they face away from the light.
                float u = clamp(p, -1f, 1f);
                if (ap >= 1f) {
                    alphaMul = 0f;
                    break;
                }
                // All faces the size of the middle card, so neighbours One UI draws a little
                // bigger or smaller still meet it edge to edge.
                // Height too: One UI's side cards aren't always the same shape as the front one,
                // and a cube's shared edge has to be the same length on both faces.
                float face = mo.refSize > 0f ? mo.refSize : w;
                float faceH = mo.refAcross > 0f ? mo.refAcross : h * face / w;
                if (face != w || faceH != h) m.postScale(face / w, faceH / h);
                float back = (float) Math.sin(Math.abs(u) * Math.PI) * face * 0.28f * Math.min(k, 1.5f);
                // One camera for every face (from the face size, not each card's own size), or
                // the two faces get different perspective and their shared edge splits.
                float camDist = Math.max(face, faceH) * 3.2f;
                cubeFace(m, u * 90f, face, back, natural, camDist);
                shade = 0.35f + 0.65f * (float) Math.cos(Math.toRadians(u * 90f));
                break;
            }
            case ELASTIC: {
                float speed = Math.min(Math.abs(mo.vel), 8f);
                float skew = clamp(-mo.vel * 0.035f * k, -0.28f, 0.28f);
                m.postSkew(skew, 0);
                m.postScale(1f + Math.abs(skew) * 0.15f, 1f - Math.abs(skew) * 0.25f);
                m.postTranslate(natural * speed * 0.07f * k, 0);
                break;
            }
            default:
                break;
        }

        // Opening animation on top of the style.
        if (openE < 1f || openE > 1f) {
            float inv = 1f - openE;
            switch (cfg.open) {
                case OPEN_SPREAD: {
                    m.postTranslate(-natural * inv, 0);
                    float sc = 0.9f + 0.1f * openE;
                    m.postScale(sc, sc);
                    r.alpha = ap < 0.5f ? 1f : clamp(openE * 1.6f, 0f, 1f);
                    break;
                }
                case OPEN_RISE: {
                    // "Rise" is along the cross axis: up in a horizontal list.
                    m.postTranslate(0, inv * h * 0.45f);
                    r.alpha = clamp(openE * 1.4f, 0f, 1f);
                    break;
                }
                case OPEN_POP: {
                    float sc = Math.max(0.05f, 0.55f + 0.45f * openE);
                    m.postScale(sc, sc);
                    r.alpha = clamp(openE * 2f, 0f, 1f);
                    break;
                }
                case OPEN_SWING: {
                    turnX(m, -1f, clamp(inv, 0f, 1f) * 75f, h / 2f, dist);
                    r.alpha = clamp(openE * 1.8f, 0f, 1f);
                    break;
                }
                case OPEN_DEAL: {
                    m.postRotate(inv * -14f);
                    m.postTranslate(inv * -(w * 1.6f + Math.abs(natural)), inv * h * 0.15f);
                    r.alpha = clamp(openE * 2.5f, 0f, 1f);
                    break;
                }
                default:
                    break;
            }
        }

        // Colour: dim, black and white, and blur grow with distance from the middle.
        float far = Math.min(ap, 1.5f) / 1.5f;
        r.brightness = (1f - cfg.dim / 100f * far) * shade;
        if (cfg.mono) r.saturation = 1f - a1;
        if (cfg.blur > 0) r.blurPx = cfg.blur * a1; // dp, the caller converts
        r.blurPx = Math.max(r.blurPx, closeBlur);
        r.alpha *= alphaMul;

        if (vertical) {
            // The horizontal transform, turned a quarter turn: x (scroll axis) becomes y.
            TMP.setRotate(-90);
            TMP.postConcat(m);
            TMP.postRotate(90);
            m.set(TMP);
        }
    }

    /** Opening animation progress for a card {@code rank} places from the middle. */
    public static float openProgress(Config cfg, long sinceOpenMs, int rank) {
        if (cfg.open == OPEN_NONE) return 1f;
        android.animation.TimeInterpolator spring = springFor(cfg.open);
        long dur = durationFor(cfg.open);
        long t = sinceOpenMs - rank * STAGGER_MS;
        if (t <= 0) return 0f;
        if (t >= dur) return 1f;
        return spring.getInterpolation(t / (float) dur);
    }

    /** How long the whole opening runs with {@code cards} cards. */
    public static long openTotalMs(Config cfg, int cards) {
        if (cfg.open == OPEN_NONE) return 0;
        return durationFor(cfg.open) + Math.min(cards, 8) * STAGGER_MS;
    }

    private static dev.stormovar.homeupnext.ui.M3.Spring SPRING_SOFT, SPRING_BOUNCY;

    private static android.animation.TimeInterpolator springFor(int open) {
        if (SPRING_SOFT == null) {
            SPRING_SOFT = new dev.stormovar.homeupnext.ui.M3.Spring(0.82f, 220f);
            SPRING_BOUNCY = new dev.stormovar.homeupnext.ui.M3.Spring(0.5f, 320f);
        }
        return open == OPEN_POP || open == OPEN_SWING ? SPRING_BOUNCY : SPRING_SOFT;
    }

    private static long durationFor(int open) {
        springFor(open);
        return open == OPEN_POP || open == OPEN_SWING ? SPRING_BOUNCY.durationMs : SPRING_SOFT.durationMs;
    }
}
