package dev.stormovar.homeupnext.mediaoutput;

import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;

import java.lang.ref.WeakReference;

import de.robv.android.xposed.IXposedHookLoadPackage;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;
import de.robv.android.xposed.callbacks.XC_LoadPackage;

/**
 * Media output panel. Runs inside SystemUI (com.android.systemui), where One UI builds its own
 * Compose panel in com.android.systemui.media.mediaoutput.
 *
 * Class and method names were read from the decompiled SystemUI of build S948U1UEU6ZZKU (One UI 9.5)
 * and are not part of any public API, so they can move in other builds. Every hook looks its class up
 * with findClassIfExists and fails soft: if a name is missing the panel just looks stock.
 *
 * What is hooked:
 *  - MediaOutputWindow.show(Intent): reload the settings and, if a corner radius is set, put it
 *    into the intent. BaseWindow reads "extra_rounded_corner" with getIntExtra (and itself writes a
 *    float, which getIntExtra ignores), so only an int extra changes the radius. It only matters in
 *    the floating popover, which is the case where BaseWindow also has "extra_rect".
 *  - compose.theme.ColorKt.mediaPrimaryColor / audioDeviceForeground: plain static functions
 *    returning a Compose Color as a long, so their result can be changed without touching the
 *    compose code. mediaPrimaryColor tints the controls (icons, play button, text accents);
 *    audioDeviceForeground is the fill behind the selected device row.
 *  - MediaOutputView.onAttachedToWindow: the panel's own view, used for the overall opacity. The
 *    card behind the rows is drawn by inline Compose code, not by a colour function, so this is the
 *    only way to fade it. (ColorKt.cardBackground is used only by the settings and selector lists.)
 *  - SpannableGridTileScope.animateToScene: the media player's output button calls it with the
 *    media output scene key. With the "card" setting on, it is redirected to
 *    SecQSDetailInteractor.showTileDetail(MediaOutputTile), which opens the quick panel's popup card
 *    (the frame the Wi-Fi and Bluetooth details use). Prototype: any failure falls back to the
 *    original behaviour.
 *  - SecQSDetailInteractor.showMediaOutputDetail: what the "Media output" button under the
 *    brightness slider calls. Redirected to the same card.
 *  - CardCompose: makes that card the Compose DetailPage, the same frame the Wi-Fi and Bluetooth
 *    details use, when its pieces are available. Otherwise the View card below is used.
 *  - MediaOutputDetailAdapter.createDetailView: the View card puts the adapter's view into a ScrollView,
 *    which measures it with unlimited height, and the media output Compose list throws on that
 *    ("Vertically scrollable component was measured with an infinity maximum height" and SystemUI
 *    crashes). With the card setting on, the view is wrapped in a container that forces a fixed height.
 */
public class MainHook implements IXposedHookLoadPackage {

    static final String TAG = "MediaOutput: ";
    static final String SYSTEMUI = "com.android.systemui";
    static final String BASE = "com.android.systemui.media.";

    /** Latest settings. Read on the UI thread by the colour hooks, replaced whole when the panel opens. */
    static volatile Config cfg = new Config();

    /** The quick settings tile factory, captured when SystemUI creates it. */
    static volatile WeakReference<Object> qsFactory;
    static boolean redirectFailedLogged;
    /** False when the height fix could not be installed; the redirect then stays off. */
    static volatile boolean cardSafe = true;

    /**
     * Height of the card body in dp: the player header and the list together. It has to fit the card's
     * scroll area; taller and the card scrolls as a whole, which cuts the list in the wrong place.
     */
    static final int CARD_HEIGHT_DP = 385;
    /** Extra list height so it ends as close to Done as the Bluetooth card's list does (measured on screen). */
    static final int LIST_TO_DONE_DP = 17;

    @Override
    public void handleLoadPackage(XC_LoadPackage.LoadPackageParam lpparam) {
        if (!SYSTEMUI.equals(lpparam.packageName)) return;
        if (lpparam.processName != null && lpparam.processName.contains(":")) return;
        ClassLoader cl = lpparam.classLoader;
        XposedBridge.log(TAG + "loaded into " + lpparam.processName);

        hookCardRedirect(cl);

        Class<?> window = XposedHelpers.findClassIfExists(BASE + "mediaoutput.activity.MediaOutputWindow", cl);
        if (window == null) {
            XposedBridge.log(TAG + "MediaOutputWindow not found, window hook skipped");
        } else {
            try {
                XposedBridge.hookAllMethods(window, "show", new XC_MethodHook() {
                    @Override
                    protected void beforeHookedMethod(MethodHookParam param) {
                        if (param.args.length != 1 || !(param.args[0] instanceof Intent)) return;
                        try {
                            onShow(param.thisObject, (Intent) param.args[0]);
                        } catch (Throwable t) {
                            XposedBridge.log(TAG + "show hook failed: " + t);
                        }
                    }
                });
            } catch (Throwable t) {
                XposedBridge.log(TAG + "cannot hook show: " + t);
            }
        }

        Class<?> view = XposedHelpers.findClassIfExists(BASE + "mediaoutput.MediaOutputView", cl);
        if (view == null) {
            XposedBridge.log(TAG + "MediaOutputView not found, opacity hook skipped");
        } else {
            try {
                XposedBridge.hookAllMethods(view, "onAttachedToWindow", new XC_MethodHook() {
                    @Override
                    protected void afterHookedMethod(MethodHookParam param) {
                        Config c = cfg;
                        if (!c.enabled || c.panelAlpha >= 100 || !(param.thisObject instanceof View)) return;
                        ((View) param.thisObject).setAlpha(Math.max(0.1f, c.panelAlpha / 100f));
                    }
                });
            } catch (Throwable t) {
                XposedBridge.log(TAG + "cannot hook MediaOutputView: " + t);
            }
        }

        Class<?> colors = XposedHelpers.findClassIfExists(BASE + "mediaoutput.compose.theme.ColorKt", cl);
        if (colors == null) {
            XposedBridge.log(TAG + "ColorKt not found, colour hooks skipped");
            return;
        }
        hookColor(colors, "audioDeviceForeground", new XC_MethodHook() {
            @Override
            protected void afterHookedMethod(MethodHookParam param) {
                Config c = cfg;
                if (!c.enabled || param.args.length < 1 || !Boolean.TRUE.equals(param.args[0])) return; // selected row only
                if (c.rowAlpha == Config.STOCK_ROW_ALPHA && !c.accent) return;
                int a = Math.max(0, Math.min(255, Math.round(c.rowAlpha * 2.55f)));
                param.setResult(composeColor((a << 24) | (c.accentArgb() & 0x00FFFFFF)));
            }
        });
        hookColor(colors, "mediaPrimaryColor", new XC_MethodHook() {
            @Override
            protected void afterHookedMethod(MethodHookParam param) {
                Config c = cfg;
                if (!c.enabled || !c.accent) return;
                param.setResult(composeColor(c.accentArgb()));
            }
        });
    }

    private static final String QS_UI = "com.android.systemui.samsung.quicksetting.ui.";

    private static void hookCardRedirect(ClassLoader cl) {
        Class<?> factory = XposedHelpers.findClassIfExists("com.android.systemui.qs.tileimpl.QSFactoryImpl", cl);
        Class<?> scope = XposedHelpers.findClassIfExists(QS_UI + "base.spannablegrid.SpannableGridTileScope", cl);
        Class<?> keys = XposedHelpers.findClassIfExists(QS_UI + "common.configure.SecQSSceneKeys", cl);
        if (factory == null || scope == null || keys == null) {
            XposedBridge.log(TAG + "card redirect skipped, classes missing (factory=" + (factory != null)
                    + " scope=" + (scope != null) + " keys=" + (keys != null) + ")");
            return;
        }
        try {
            XposedBridge.hookAllConstructors(factory, new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam param) {
                    qsFactory = new WeakReference<>(param.thisObject);
                }
            });
            XposedBridge.hookAllMethods(scope, "animateToScene", new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam param) {
                    try {
                        if (param.args.length < 1 || param.args[0] == null) return;
                        Object mediaKey = XposedHelpers.getStaticObjectField(keys, "SecMediaOutputSceneKey");
                        if (param.args[0] != mediaKey) return;
                        Config c = load(appContext());
                        cfg = c;
                        if (!c.enabled || !c.card || !cardSafe) return;
                        if (openAsCard(cl)) param.setResult(null);   // handled, skip the original
                    } catch (Throwable t) {
                        logRedirectFailure(t);
                    }
                }
            });
            Class<?> adapter = XposedHelpers.findClassIfExists(
                    "com.android.systemui.qs.tiles.detail.MediaOutputDetailAdapter", cl);
            if (adapter != null) {
                XposedBridge.hookAllMethods(adapter, "createDetailView", new XC_MethodHook() {
                    @Override
                    protected void afterHookedMethod(MethodHookParam param) {
                        try {
                            Config c = cfg;
                            Object r = param.getResult();
                            if (!c.enabled || !c.card || !(r instanceof View)) return;
                            param.setResult(boundHeight((View) r));
                        } catch (Throwable t) {
                            XposedBridge.log(TAG + "cannot bound the card height: " + t);
                        }
                    }
                });
                // The card falls back to the raw tile name as its title when the adapter has none.
                Class<?> base = XposedHelpers.findClassIfExists("com.android.systemui.qs.FullScreenDetailAdapter", cl);
                if (base != null) {
                    XposedBridge.hookMethod(base.getDeclaredMethod("getTitle"), new XC_MethodHook() {
                        @Override
                        protected void afterHookedMethod(MethodHookParam param) {
                            if (param.getResult() != null || !cfg.card || !cfg.enabled) return;
                            if (!param.thisObject.getClass().getName().endsWith("MediaOutputDetailAdapter")) return;
                            param.setResult(mediaOutputTitle());
                        }
                    });
                }
            } else {
                XposedBridge.log(TAG + "MediaOutputDetailAdapter not found, the card would crash, redirect off");
                cardSafe = false;
            }
            // The "Media output" button under the brightness slider (MediaDevicesBar) and the old media
            // panel open the output scene through the detail interactor instead.
            Class<?> details = XposedHelpers.findClassIfExists(QS_UI + "details.SecQSDetailInteractor", cl);
            if (details != null) {
                XposedBridge.hookAllMethods(details, "showMediaOutputDetail", new XC_MethodHook() {
                    @Override
                    protected void beforeHookedMethod(MethodHookParam param) {
                        try {
                            Config c = load(appContext());
                            cfg = c;
                            if (!c.enabled || !c.card || !cardSafe) return;
                            if (openAsCard(cl)) param.setResult(null);   // handled, skip the original
                        } catch (Throwable t) {
                            logRedirectFailure(t);
                        }
                    }
                });
            }
            CardCompose.install(cl);
            XposedBridge.log(TAG + "card redirect hooked");
        } catch (Throwable t) {
            XposedBridge.log(TAG + "cannot hook card redirect: " + t);
        }
    }

    /** Opens the media output tile in the popup card. Returns false (nothing done) on any problem. */
    private static boolean openAsCard(ClassLoader cl) {
        try {
            WeakReference<Object> ref = qsFactory;
            Object factory = ref != null ? ref.get() : null;
            if (factory == null) {
                logRedirectFailure(new IllegalStateException("tile factory not captured"));
                return false;
            }
            Object tile = XposedHelpers.callMethod(factory, "createTile", "MediaOutput");
            if (tile == null) {
                logRedirectFailure(new IllegalStateException("factory returned no MediaOutput tile"));
                return false;
            }
            Object dependency = XposedHelpers.getStaticObjectField(
                    XposedHelpers.findClass("com.android.systemui.Dependency", cl), "sDependency");
            Class<?> interactorClass = XposedHelpers.findClass(QS_UI + "details.SecQSDetailInteractor", cl);
            Object interactor = XposedHelpers.callMethod(dependency, "getDependencyInner", interactorClass);
            if (interactor == null) {
                logRedirectFailure(new IllegalStateException("no SecQSDetailInteractor"));
                return false;
            }
            CardCompose.reset(tile);
            boolean compose = CardCompose.prepare(tile);
            XposedBridge.log(TAG + "opening media output as card, tile=" + tile.getClass().getSimpleName()
                    + ", frame=" + (compose ? "compose DetailPage" : "view ViewDetailPage"));
            XposedHelpers.callMethod(interactor, "showTileDetail", tile);
            return true;
        } catch (Throwable t) {
            logRedirectFailure(t);
            return false;
        }
    }

    /** Wraps a view in a container with a fixed height so Compose inside it gets a bounded height. */
    static View boundHeight(View v) {
        if (v instanceof FixedHeightBox) return v;
        Context ctx = v.getContext();
        ViewGroup parent = v.getParent() instanceof ViewGroup ? (ViewGroup) v.getParent() : null;
        if (parent != null) parent.removeView(v);
        float density = ctx.getResources().getDisplayMetrics().density;
        int h = Math.round((cfg.listOnly ? CARD_HEIGHT_DP + CardCompose.GROW_DP - PlayerHeader.HEIGHT_DP - CardCompose.BLEED_DP + LIST_TO_DONE_DP : CARD_HEIGHT_DP) * density);
        FixedHeightBox box = new FixedHeightBox(ctx, h);
        box.addView(v, new FrameLayout.LayoutParams(-1, -1));
        box.setLayoutParams(new ViewGroup.LayoutParams(-1, h));
        return box;
    }

    /**
     * ScrollView measures its child with an unspecified height whatever the child's layout params
     * say, so the height has to be forced here for the Compose list inside to get a bounded one.
     */
    static final class FixedHeightBox extends FrameLayout {
        private final int fixedHeight;

        FixedHeightBox(Context c, int fixedHeight) {
            super(c);
            this.fixedHeight = fixedHeight;
        }

        @Override
        protected void onMeasure(int widthSpec, int heightSpec) {
            super.onMeasure(widthSpec, MeasureSpec.makeMeasureSpec(fixedHeight, MeasureSpec.EXACTLY));
        }
    }

    private static void logRedirectFailure(Throwable t) {
        if (redirectFailedLogged && !cfg.debug) return;
        redirectFailedLogged = true;
        XposedBridge.log(TAG + "card redirect failed, using the stock scene: " + t);
    }

    /** SystemUI's own "Media output" label, so the card title is not the raw tile name. */
    private static String mediaOutputTitle() {
        try {
            Context c = appContext();
            int id = c.getResources().getIdentifier("sec_qs_media_player_media_output", "string", c.getPackageName());
            if (id != 0) return c.getString(id);
        } catch (Throwable ignored) {
        }
        return "Media output";
    }

    private static Context appContext() {
        try {
            return (Context) XposedHelpers.callStaticMethod(
                    XposedHelpers.findClass("android.app.ActivityThread", null), "currentApplication");
        } catch (Throwable t) {
            return null;
        }
    }

    private static void hookColor(Class<?> colors, String name, XC_MethodHook hook) {
        try {
            XposedBridge.hookAllMethods(colors, name, hook);
        } catch (Throwable t) {
            XposedBridge.log(TAG + "cannot hook " + name + ": " + t);
        }
    }

    private static void onShow(Object window, Intent intent) {
        Context ctx = null;
        try {
            ctx = (Context) XposedHelpers.getObjectField(window, "context");
        } catch (Throwable ignored) {
        }
        if (ctx == null) ctx = appContext();
        Config c = load(ctx);
        cfg = c;
        if (c.debug) {
            XposedBridge.log(TAG + "show from=" + intent.getIntExtra("extra_from", -1)
                    + " hasRect=" + intent.hasExtra("extra_rect") + " cfg radius=" + c.radiusDp
                    + " panel=" + c.panelAlpha + " row=" + c.rowAlpha + " accent=" + c.accent);
        }
        if (c.enabled && c.radiusDp > 0 && !intent.hasExtra("extra_rounded_corner")) {
            float density = ctx != null ? ctx.getResources().getDisplayMetrics().density : 3f;
            intent.putExtra("extra_rounded_corner", Math.round(c.radiusDp * density)); // int on purpose
        }
    }

    /** Reads the settings from HomeUp Next's provider. Falls back to the last good settings. */
    private static Config load(Context ctx) {
        if (ctx == null) return cfg;
        try {
            Bundle b = ctx.getContentResolver().call(SettingsProvider.URI, "get", null, null);
            if (b != null) return Config.from(b);
        } catch (Throwable t) {
            XposedBridge.log(TAG + "settings unavailable: " + t);
        }
        return cfg;
    }

    /**
     * Compose packs an sRGB colour into a long as the ARGB int shifted up by 32 bits, which is also
     * what ColorKt.Color(int) does, so no compose class is needed.
     */
    static long composeColor(int argb) {
        return ((long) argb) << 32;
    }
}
