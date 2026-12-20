package dev.stormovar.homeupnext.mediaoutput;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffXfermode;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.media.AudioManager;
import android.media.MediaMetadata;
import android.media.session.MediaController;
import android.media.session.MediaSessionManager;
import android.media.session.PlaybackState;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.List;

import de.robv.android.xposed.XposedBridge;

/**
 * The player at the top of the media output card: album art behind the app icon, title and artist,
 * a progress bar that seeks, and previous / play / next. Plain Android views fed by the current
 * media session (SystemUI may list sessions), in the style of the older full screen panel.
 * It runs inside SystemUI, so nothing here may throw out of a callback.
 */
final class PlayerHeader extends FrameLayout {

    static final int HEIGHT_DP = 150;

    private final float density;
    private final float[] corners;
    private final Path outside = new Path();
    private final Paint erase = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final ImageView art, appIcon;
    private final View scrim;
    private final TextView title, artist;
    private final Progress progress;
    private final Button previous, play, next;

    private final Handler main = new Handler(Looper.getMainLooper());
    private MediaController controller;

    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            safely(PlayerHeader.this::renderProgress);
            main.postDelayed(this, 500);
        }
    };
    private final Runnable rebind = () -> safely(this::bind);
    private final MediaController.Callback callback = new MediaController.Callback() {
        @Override
        public void onPlaybackStateChanged(PlaybackState state) {
            safely(PlayerHeader.this::render);
        }

        @Override
        public void onMetadataChanged(MediaMetadata metadata) {
            safely(PlayerHeader.this::render);
        }

        @Override
        public void onSessionDestroyed() {
            main.post(rebind);
        }
    };
    private final MediaSessionManager.OnActiveSessionsChangedListener sessionsChanged =
            list -> main.post(rebind);

    PlayerHeader(Context c) {
        super(c);
        density = c.getResources().getDisplayMetrics().density;
        setBackgroundColor(0x1FFFFFFF);

        // The top corners follow the card's curve just inside its outline; the bottom ones are the user's.
        float topRadius = px(CardCompose.CARD_RADIUS_DP - CardCompose.CARD_OUTLINE_DP);
        float bottomRadius = MainHook.cfg.playerRound ? px(MainHook.cfg.playerRadiusDp) : 0;
        corners = new float[]{topRadius, topRadius, topRadius, topRadius,
                bottomRadius, bottomRadius, bottomRadius, bottomRadius};
        erase.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.DST_OUT));

        art = new ImageView(c);
        art.setScaleType(ImageView.ScaleType.CENTER_CROP);
        addView(art, new LayoutParams(-1, -1));
        scrim = new View(c);
        scrim.setBackground(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{0x99000000, 0x66000000, 0xB3000000}));
        addView(scrim, new LayoutParams(-1, -1));

        LinearLayout column = new LinearLayout(c);
        column.setOrientation(LinearLayout.VERTICAL);
        column.setPadding(px(16), px(12 + CardCompose.BLEED_DP), px(16), px(6));
        addView(column, new LayoutParams(-1, -1));

        LinearLayout top = new LinearLayout(c);
        top.setGravity(Gravity.CENTER_VERTICAL);
        appIcon = new ImageView(c);
        top.addView(appIcon, new LinearLayout.LayoutParams(px(30), px(30)));
        LinearLayout texts = new LinearLayout(c);
        texts.setOrientation(LinearLayout.VERTICAL);
        texts.setPadding(px(12), 0, 0, 0);
        title = line(c, 16, Color.WHITE, true);
        artist = line(c, 13, 0xB3FFFFFF, false);
        texts.addView(title);
        texts.addView(artist);
        top.addView(texts, new LinearLayout.LayoutParams(0, -2, 1f));
        column.addView(top, new LinearLayout.LayoutParams(-1, px(44)));

        progress = new Progress(c);
        column.addView(progress, new LinearLayout.LayoutParams(-1, px(28)));

        LinearLayout buttons = new LinearLayout(c);
        buttons.setGravity(Gravity.CENTER);
        previous = new Button(c, Button.PREVIOUS);
        play = new Button(c, Button.PLAY);
        next = new Button(c, Button.NEXT);
        LinearLayout.LayoutParams each = new LinearLayout.LayoutParams(px(72), -1);
        buttons.addView(previous, each);
        buttons.addView(play, new LinearLayout.LayoutParams(px(72), -1));
        buttons.addView(next, new LinearLayout.LayoutParams(px(72), -1));
        column.addView(buttons, new LinearLayout.LayoutParams(-1, 0, 1f));

        previous.setOnClickListener(v -> safely(() -> {
            if (controller != null) controller.getTransportControls().skipToPrevious();
        }));
        next.setOnClickListener(v -> safely(() -> {
            if (controller != null) controller.getTransportControls().skipToNext();
        }));
        play.setOnClickListener(v -> safely(this::togglePlay));
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldW, int oldH) {
        super.onSizeChanged(w, h, oldW, oldH);
        outside.reset();
        outside.addRoundRect(new RectF(0, 0, w, h), corners, Path.Direction.CW);
        outside.setFillType(Path.FillType.INVERSE_WINDING);
    }

    /**
     * Draws into a layer and erases what lies outside the rounded shape. An outline can only clip
     * with one radius for all corners, and clipPath would leave jagged edges.
     */
    @Override
    public void draw(Canvas canvas) {
        int layer = canvas.saveLayer(0, 0, getWidth(), getHeight(), null);
        super.draw(canvas);
        canvas.drawPath(outside, erase);
        canvas.restoreToCount(layer);
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        safely(() -> sessions().addOnActiveSessionsChangedListener(sessionsChanged, null, main));
        safely(this::bind);
        main.post(tick);
    }

    @Override
    protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        main.removeCallbacks(tick);
        main.removeCallbacks(rebind);
        safely(() -> sessions().removeOnActiveSessionsChangedListener(sessionsChanged));
        if (controller != null) controller.unregisterCallback(callback);
        controller = null;
    }

    private MediaSessionManager sessions() {
        return getContext().getSystemService(MediaSessionManager.class);
    }

    /** Follows the playing session, or else the most recent one. */
    private void bind() {
        List<MediaController> all = sessions().getActiveSessions(null);
        MediaController pick = all.isEmpty() ? null : all.get(0);
        for (MediaController c : all) {
            if (playing(c.getPlaybackState())) {
                pick = c;
                break;
            }
        }
        if (controller != null) controller.unregisterCallback(callback);
        controller = pick;
        if (controller != null) controller.registerCallback(callback, main);
        render();
    }

    private static boolean playing(PlaybackState s) {
        return s != null && (s.getState() == PlaybackState.STATE_PLAYING || s.getState() == PlaybackState.STATE_BUFFERING);
    }

    private void togglePlay() {
        if (controller != null) {
            if (playing(controller.getPlaybackState())) controller.getTransportControls().pause();
            else controller.getTransportControls().play();
        } else {   // nothing active: a media key resumes the last player
            AudioManager audio = getContext().getSystemService(AudioManager.class);
            audio.dispatchMediaKeyEvent(new KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_MEDIA_PLAY));
            audio.dispatchMediaKeyEvent(new KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_MEDIA_PLAY));
            main.postDelayed(rebind, 1500);
        }
    }

    private void render() {
        MediaMetadata m = controller != null ? controller.getMetadata() : null;
        CharSequence name = m != null ? m.getText(MediaMetadata.METADATA_KEY_TITLE) : null;
        if (name == null && m != null) name = m.getText(MediaMetadata.METADATA_KEY_DISPLAY_TITLE);
        CharSequence by = m != null ? m.getText(MediaMetadata.METADATA_KEY_ARTIST) : null;
        if (by == null && m != null) by = m.getText(MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE);
        setText(title, controller == null ? "Nothing playing" : name != null ? name : "Unknown title");
        setText(artist, controller == null ? "Tap play to resume" : by != null ? by : "");

        Bitmap cover = null;
        if (m != null) {
            cover = m.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART);
            if (cover == null) cover = m.getBitmap(MediaMetadata.METADATA_KEY_ART);
            if (cover == null) cover = m.getBitmap(MediaMetadata.METADATA_KEY_DISPLAY_ICON);
        }
        art.setImageBitmap(cover);
        scrim.setVisibility(cover != null ? VISIBLE : GONE);

        Drawable icon = null;
        if (controller != null) {
            try {
                icon = getContext().getPackageManager().getApplicationIcon(controller.getPackageName());
            } catch (Exception ignored) {
            }
        }
        appIcon.setImageDrawable(icon);
        appIcon.setVisibility(icon != null ? VISIBLE : GONE);

        boolean on = controller != null && playing(controller.getPlaybackState());
        play.setType(on ? Button.PAUSE : Button.PLAY);
        previous.setAlpha(controller != null ? 1f : 0.35f);
        next.setAlpha(controller != null ? 1f : 0.35f);
        renderProgress();
    }

    /** Assigns only on change, so a long title keeps scrolling instead of starting over. */
    private static void setText(TextView view, CharSequence text) {
        if (!TextUtils.equals(view.getText(), text)) view.setText(text);
    }

    private long duration() {
        MediaMetadata m = controller != null ? controller.getMetadata() : null;
        return m != null ? m.getLong(MediaMetadata.METADATA_KEY_DURATION) : 0;
    }

    private void renderProgress() {
        if (progress.dragging) return;
        long total = duration();
        PlaybackState s = controller != null ? controller.getPlaybackState() : null;
        if (total <= 0 || s == null) {
            progress.set(0f);
            return;
        }
        long position = s.getPosition();
        if (s.getState() == PlaybackState.STATE_PLAYING) {
            position += (long) ((SystemClock.elapsedRealtime() - s.getLastPositionUpdateTime()) * s.getPlaybackSpeed());
        }
        progress.set(Math.max(0f, Math.min(1f, position / (float) total)));
    }

    private void safely(Runnable r) {
        try {
            r.run();
        } catch (Throwable t) {
            XposedBridge.log(MainHook.TAG + "player header: " + t);
        }
    }

    private TextView line(Context c, int sp, int color, boolean bold) {
        TextView t = new TextView(c);
        t.setTextSize(sp);
        t.setTextColor(color);
        t.setTypeface(Typeface.create("sec", bold ? Typeface.BOLD : Typeface.NORMAL));
        t.setSingleLine(true);
        t.setEllipsize(TextUtils.TruncateAt.MARQUEE);
        t.setMarqueeRepeatLimit(-1);
        t.setSelected(true);
        return t;
    }

    private int px(float dp) {
        return Math.round(dp * density);
    }

    /** A thin rounded progress bar; drag or tap to seek. */
    private final class Progress extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private float fraction;
        boolean dragging;

        Progress(Context c) {
            super(c);
        }

        void set(float f) {
            fraction = f;
            invalidate();
        }

        @Override
        protected void onDraw(Canvas canvas) {
            float h = px(5), y = (getHeight() - h) / 2f;
            paint.setColor(0x40FFFFFF);
            canvas.drawRoundRect(new RectF(0, y, getWidth(), y + h), h / 2, h / 2, paint);
            paint.setColor(Color.WHITE);
            if (fraction > 0) {
                canvas.drawRoundRect(new RectF(0, y, Math.max(h, getWidth() * fraction), y + h), h / 2, h / 2, paint);
            }
        }

        @Override
        public boolean onTouchEvent(MotionEvent e) {
            if (duration() <= 0) return false;
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    dragging = true;
                    getParent().requestDisallowInterceptTouchEvent(true);
                    // fall through
                case MotionEvent.ACTION_MOVE:
                    set(Math.max(0f, Math.min(1f, e.getX() / getWidth())));
                    return true;
                case MotionEvent.ACTION_UP:
                    dragging = false;
                    safely(() -> {
                        if (controller != null) controller.getTransportControls().seekTo((long) (fraction * duration()));
                    });
                    return true;
                default:
                    dragging = false;
                    return true;
            }
        }
    }

    /** A media button drawn as plain shapes, so no SystemUI resources are needed. */
    private final class Button extends View {
        static final int PREVIOUS = 0, PLAY = 1, PAUSE = 2, NEXT = 3;

        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path path = new Path();
        private int type;

        Button(Context c, int type) {
            super(c);
            this.type = type;
            paint.setColor(Color.WHITE);
            setClickable(true);
            setContentDescription(type == PREVIOUS ? "Previous" : type == NEXT ? "Next" : "Play");
        }

        void setType(int t) {
            if (type == t) return;
            type = t;
            setContentDescription(t == PAUSE ? "Pause" : "Play");
            invalidate();
        }

        @Override
        protected void onDraw(Canvas canvas) {
            float cx = getWidth() / 2f, cy = getHeight() / 2f, r = px(type == PLAY || type == PAUSE ? 11 : 8);
            path.reset();
            if (type == PLAY) {
                triangle(cx - r * 0.7f, cx + r, cy, r);
            } else if (type == PAUSE) {
                path.addRoundRect(new RectF(cx - r * 0.8f, cy - r, cx - r * 0.2f, cy + r), px(1), px(1), Path.Direction.CW);
                path.addRoundRect(new RectF(cx + r * 0.2f, cy - r, cx + r * 0.8f, cy + r), px(1), px(1), Path.Direction.CW);
            } else {
                int dir = type == NEXT ? 1 : -1;
                triangle(cx - dir * r, cx + dir * r * 0.6f, cy, r);
                float bar = cx + dir * r * 0.6f;
                path.addRect(Math.min(bar, bar + dir * px(3)), cy - r, Math.max(bar, bar + dir * px(3)), cy + r, Path.Direction.CW);
            }
            canvas.drawPath(path, paint);
        }

        /** A triangle with its flat side at {@code back} and its point at {@code tip}. */
        private void triangle(float back, float tip, float cy, float r) {
            path.moveTo(back, cy - r);
            path.lineTo(tip, cy);
            path.lineTo(back, cy + r);
            path.close();
        }
    }
}
