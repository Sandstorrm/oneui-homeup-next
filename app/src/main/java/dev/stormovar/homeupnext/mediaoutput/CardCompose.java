package dev.stormovar.homeupnext.mediaoutput;

import android.content.Context;
import android.view.View;
import android.widget.LinearLayout;

import java.lang.reflect.Field;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;

import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;

/**
 * Puts the media output list into the quick panel's Compose detail card, the one the Wi-Fi and
 * Bluetooth details use (DetailPage), instead of the View based fallback (ViewDetailPage).
 *
 * How the card is built (names from SystemUI S948U1UEU6ZZKU):
 *  - PopupDetailMain picks DetailPage only when the tile spec is in DetailComposeRune.tilesList,
 *    a static final list that reflection cannot replace. So the media output tile is given the
 *    spec "Flashlight", which is in it (QSTileImpl.mTileSpec is a plain field).
 *  - DetailPage asks DetailViewModelFactory.get(spec) for a DetailViewModel, an interface with
 *    default methods. While DetailPage runs for the media output tile, get("Flashlight") returns a
 *    java.lang.reflect.Proxy instead: no header switch, the "Media output" title, no Details button.
 *  - DetailContent casts the view model to a concrete class per tile spec. When it receives that
 *    proxy it is given an inert FlashlightDetailViewModel instead (so the cast works), and
 *    FlashlightDetailContent, which draws the body, is replaced for that one instance by an
 *    AndroidView holding the media output view. The frame, the scroll area and the Done button stay
 *    Samsung's own.
 * Everything is keyed on the media output tile, the proxy, or the marked view model instance, so the
 * real flashlight card is untouched. If any piece is missing nothing is installed and the caller
 * keeps using the View based card.
 */
final class CardCompose {

    /**
     * With the player in the card, the card starts where the "Media output" title was. It is made
     * GROW_DP taller, which by itself moves its top up and its bottom down about equally (the page is
     * centred), and the page is offset SHIFT_DP upwards so the bottom, with Done, stays put.
     * Measured on the S26: the player then ends where the old header row's divider was.
     */
    static final int GROW_DP = 100;
    static final int SHIFT_DP = 48;

    /**
     * DetailPage pads the card body by this many dp at the top (when not a popover). For our card the
     * padding is removed and the player made as much taller, so the art starts at the card's top edge
     * and still ends in the same place.
     */
    static final int BLEED_DP = 12;

    /** Corner radius in dp of the detail card. */
    static final float CARD_RADIUS_DP = 34f;

    /** Width in dp of the outline around the detail card. */
    static final float CARD_OUTLINE_DP = 1f;

    /** The margin in dp the panel's layout keeps above and below its card. */
    static final float PANEL_MARGIN_DP = 10f;

    /** Padding in dp above the first row of the list in the card. */
    static final int LIST_PADDING_DP = 10;

    /** The spec the media output tile is given while its card is open. */
    static final String CARD_SPEC = "Flashlight";
    private static final String QS_UI = "com.android.systemui.samsung.quicksetting.ui.";
    private static final String TAG = MainHook.TAG;

    /** The tile created for the open card; its detail adapter supplies the media output view. */
    static volatile Object cardTile;
    /**
     * A FlashlightDetailViewModel handed to DetailContent so its cast succeeds. Samsung hands the same
     * flashlight view model instance to every caller, so this one is a separate instance made without
     * running the constructor, and every method of the class returns an empty answer for it. That
     * keeps it unique to the media output card and keeps the real flashlight card untouched.
     */
    private static volatile Object bodyVm;
    private static Class<?> flashVmClass;
    private static boolean installed;
    /** True while DetailPage is composing the media output card, on the main thread. */
    private static final ThreadLocal<Boolean> inCardPage = new ThreadLocal<>();

    private CardCompose() {
    }

    /** Installs the hooks. Returns false, and installs nothing it needs later, if a class is missing. */
    static synchronized boolean install(ClassLoader cl) {
        if (installed) return true;
        try {
            Class<?> factory = XposedHelpers.findClass(QS_UI + "details.DetailViewModelFactory", cl);
            Class<?> detailVm = XposedHelpers.findClass(QS_UI + "details.DetailViewModel", cl);
            Class<?> content = XposedHelpers.findClass(QS_UI + "details.DetailContentKt", cl);
            Class<?> page = XposedHelpers.findClass(QS_UI + "details.DetailPageKt", cl);
            Class<?> flashBody = XposedHelpers.findClass(QS_UI + "details.flashlight.FlashlightDetailContentKt", cl);
            Class<?> flashVm = XposedHelpers.findClass(QS_UI + "details.flashlight.FlashlightDetailViewModel", cl);
            XposedHelpers.findClass("androidx.compose.ui.viewinterop.AndroidView_androidKt", cl);
            XposedHelpers.findClass("kotlin.jvm.functions.Function1", cl);

            XposedBridge.hookAllMethods(page, "DetailPage", new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam param) {
                    inCardPage.set(isCardTile(param.args.length > 2 ? param.args[2] : null));
                }

                @Override
                protected void afterHookedMethod(MethodHookParam param) {
                    inCardPage.set(Boolean.FALSE);
                }
            });

            XposedBridge.hookAllMethods(factory, "get", new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam param) {
                    if (param.args.length != 1 || !CARD_SPEC.equals(param.args[0])) return;
                    if (!Boolean.TRUE.equals(inCardPage.get())) return;
                    try {
                        param.setResult(newViewModel(cl, detailVm));
                    } catch (Throwable t) {
                        XposedBridge.log(TAG + "card view model failed: " + t);
                    }
                }
            });

            XposedBridge.hookAllMethods(content, "DetailContent", new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam param) {
                    if (param.args.length < 3 || !CARD_SPEC.equals(param.args[1]) || !isCardViewModel(param.args[2])) return;
                    try {
                        param.args[2] = bodyViewModel();
                    } catch (Throwable t) {
                        XposedBridge.log(TAG + "card body view model failed: " + t);
                    }
                }
            });

            XposedBridge.hookAllMethods(flashBody, "FlashlightDetailContent", new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam param) {
                    Object vm = bodyVm;
                    if (vm == null || param.args.length < 2 || param.args[0] != vm) return;
                    try {
                        emitBody(cl, param.args[1]);
                        param.setResult(null);
                    } catch (Throwable t) {
                        XposedBridge.log(TAG + "card body failed: " + t);
                    }
                }
            });

            // Every method of the flashlight view model answers empty for the borrowed instance only.
            flashVmClass = flashVm;
            XC_MethodHook inert = new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam param) {
                    if (param.thisObject != null && param.thisObject == bodyVm) {
                        param.setResult(emptyAnswer(((Method) param.method).getReturnType()));
                    }
                }
            };
            for (Method m : flashVm.getDeclaredMethods()) {
                if (java.lang.reflect.Modifier.isStatic(m.getModifiers()) || m.isSynthetic()) continue;
                try {
                    XposedBridge.hookMethod(m, inert);
                } catch (Throwable t) {
                    XposedBridge.log(TAG + "cannot hook " + m.getName() + ": " + t);
                }
            }
            installed = true;
            XposedBridge.log(TAG + "compose card hooks installed");
            hookListOnly(cl);
            hookListBottom(cl);
            hookHideGear(cl);
            hookRaise(cl);
            hookBleed(cl);
        } catch (Throwable t) {
            XposedBridge.log(TAG + "compose card unavailable, using the View card: " + t);
        }
        return installed;
    }

    /**
     * "List only": inside the card, MediaCard (player header, thumbnail, scrim and the list) is
     * replaced by AudioPathSection, which is just the device list. MediaCard runs inside
     * MediaOutputView's own composition, which already provides everything AudioPathSection reads
     * (feature, layout spec, audio path interaction...), so it is called with those defaults.
     * The Feature has fromDetailAdapter set when the view was made by the detail adapter, which is
     * how the media output card is told apart from the full screen panel.
     */
    private static void hookListOnly(ClassLoader cl) {
        try {
            String media = "com.android.systemui.media.mediaoutput.compose.";
            Class<?> cardKt = XposedHelpers.findClass(media + "MediaCardKt", cl);
            Class<?> locals = XposedHelpers.findClass(media + "ext.CompositionLocalExtKt", cl);
            Object localFeature = XposedHelpers.getStaticObjectField(locals, "LocalFeature");
            XposedBridge.hookAllMethods(cardKt, "MediaCard", new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam param) {
                    if (!MainHook.cfg.enabled || !MainHook.cfg.card || !MainHook.cfg.listOnly) return;
                    if (param.args.length < 3) return;
                    Object composer = param.args[2];
                    Object modifier;
                    Object padding;
                    try {
                        Object feature = XposedHelpers.callMethod(composer, "consume", localFeature);
                        if (feature == null || !XposedHelpers.getBooleanField(feature, "fromDetailAdapter")) return;
                        // Not MediaCard's own modifier: callers pass it with a 32 dp rounded clip meant for the
                        // whole card. Without it, scrolled rows are cut off square at the header's divider.
                        modifier = XposedHelpers.getStaticObjectField(
                                XposedHelpers.findClass("androidx.compose.ui.Modifier", cl), "Companion");
                        // Padding inside the list: a gap under the header's divider while at the top, which
                        // scrolls away with the rows.
                        padding = listPadding(cl);
                    } catch (Throwable t) {
                        XposedBridge.log(TAG + "list only not applied, drawing the full card: " + t);
                        return;   // nothing was started yet, so the original can run safely
                    }
                    // From here on Compose groups are open: an error cannot be undone by falling back, so
                    // it is allowed to propagate instead of corrupting the composition.
                    XposedHelpers.callStaticMethod(cardKt, "AudioPathSection", modifier, padding, null, composer, 0);
                    param.setResult(null);
                }
            });
            XposedBridge.log(TAG + "list only hooked");
        } catch (Throwable t) {
            XposedBridge.log(TAG + "list only unavailable: " + t);
        }
    }

    /** The padding our list is given; AudioPathSection keeps it across recompositions. */
    private static volatile Object listPadding;
    /** True while AudioPathSection composes the list in the card. */
    private static final ThreadLocal<Boolean> inCardList = new ThreadLocal<>();

    private static Object listPadding(ClassLoader cl) {
        Object p = listPadding;
        if (p == null) {
            p = XposedHelpers.callStaticMethod(
                    XposedHelpers.findClass("androidx.compose.foundation.layout.PaddingKt", cl),
                    "PaddingValues-a9UjIt4$default", 0f, (float) LIST_PADDING_DP, 0f, 0f, 0);
            listPadding = p;
        }
        return p;
    }

    /**
     * Two things leave a wide gap between the list and Done, both meant for the full screen panel:
     * LayoutSpec places the card with a 10 dp margin above and below (here the top one is not used, so
     * the list ends 20 dp early), and AudioPathSection adds 26 dp after the last row.
     */
    private static void hookListBottom(ClassLoader cl) {
        try {
            String media = "com.android.systemui.media.mediaoutput.compose.";
            Class<?> spec = XposedHelpers.findClass(media + "container.LayoutSpec", cl);
            Class<?> dpRect = XposedHelpers.findClass("androidx.compose.ui.unit.DpRect", cl);
            XposedBridge.hookAllMethods(spec, "calculateCardLayout", new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam param) {
                    Object r = param.getResult();
                    if (r == null || !listInCard()) return;
                    try {
                        Object feature = XposedHelpers.getObjectField(param.thisObject, "feature");
                        if (!XposedHelpers.getBooleanField(feature, "fromDetailAdapter")
                                || XposedHelpers.getBooleanField(param.thisObject, "isPopOver")) return;
                        param.setResult(XposedHelpers.newInstance(dpRect,
                                XposedHelpers.getFloatField(r, "left"), XposedHelpers.getFloatField(r, "top"),
                                XposedHelpers.getFloatField(r, "right"),
                                XposedHelpers.getFloatField(r, "bottom") + 2 * PANEL_MARGIN_DP));
                    } catch (Throwable t) {
                        XposedBridge.log(TAG + "list keeps the panel's bottom margin: " + t);
                    }
                }
            });
            XposedBridge.hookAllMethods(XposedHelpers.findClass(media + "MediaCardKt", cl), "AudioPathSection",
                    new XC_MethodHook() {
                        @Override
                        protected void beforeHookedMethod(MethodHookParam param) {
                            inCardList.set(param.args.length > 1 && listPadding != null && param.args[1] == listPadding);
                        }

                        @Override
                        protected void afterHookedMethod(MethodHookParam param) {
                            inCardList.set(Boolean.FALSE);
                        }
                    });
            XposedBridge.hookAllMethods(XposedHelpers.findClass(media + "widget.ScrollbarLazyColumnKt", cl),
                    "ScrollbarLazyColumn", new XC_MethodHook() {
                        @Override
                        protected void beforeHookedMethod(MethodHookParam param) {
                            // Its content padding is AudioPathSection's, 26 dp at the bottom: use ours as is.
                            if (Boolean.TRUE.equals(inCardList.get()) && param.args.length > 2) {
                                param.args[2] = listPadding;
                            }
                        }
                    });
            XposedBridge.log(TAG + "list bottom hooked");
        } catch (Throwable t) {
            XposedBridge.log(TAG + "list bottom unchanged: " + t);
        }
    }

    private static boolean listInCard() {
        return MainHook.cfg.enabled && MainHook.cfg.card && MainHook.cfg.listOnly;
    }

    /**
     * The full screen panel has a settings gear at the top right. Inside the card it ends up as a
     * sliver at the edge, so it is not drawn there. SettingButton is a leaf composable, so skipping
     * it before it starts is safe.
     */
    private static void hookHideGear(ClassLoader cl) {
        try {
            String media = "com.android.systemui.media.mediaoutput.compose.";
            Class<?> buttonKt = XposedHelpers.findClass(media + "container.SettingButtonKt", cl);
            Class<?> locals = XposedHelpers.findClass(media + "ext.CompositionLocalExtKt", cl);
            Object localFeature = XposedHelpers.getStaticObjectField(locals, "LocalFeature");
            XposedBridge.hookAllMethods(buttonKt, "SettingButton", new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam param) {
                    if (!MainHook.cfg.enabled || !MainHook.cfg.card || param.args.length < 4) return;
                    try {
                        Object feature = XposedHelpers.callMethod(param.args[3], "consume", localFeature);
                        if (feature != null && XposedHelpers.getBooleanField(feature, "fromDetailAdapter")) {
                            param.setResult(null);
                        }
                    } catch (Throwable t) {
                        XposedBridge.log(TAG + "gear check failed, leaving it: " + t);
                    }
                }
            });
        } catch (Throwable t) {
            XposedBridge.log(TAG + "gear hook unavailable: " + t);
        }
    }

    /**
     * Raises the card for the media output page only. DetailPage sizes the title from what the card's
     * content height leaves over and applies landscapeDetailTopPadding to the whole page: the content
     * height is increased, and the page is offset upwards. Both are read while DetailPage runs.
     */
    private static void hookRaise(ClassLoader cl) {
        try {
            String ui = QS_UI;
            Class<?> layout = XposedHelpers.findClass(ui + "details.DetailSceneLayoutKt", cl);
            Class<?> offset = XposedHelpers.findClass("androidx.compose.foundation.layout.OffsetKt", cl);
            XposedBridge.hookAllMethods(layout, "landscapeDetailTopPadding", new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam param) {
                    if (!raised() || param.getResult() == null) return;
                    try {
                        param.setResult(XposedHelpers.callStaticMethod(offset, "offset-VpY3zN4",
                                param.getResult(), 0f, (float) -SHIFT_DP));
                    } catch (Throwable t) {
                        XposedBridge.log(TAG + "cannot raise the card: " + t);
                    }
                }
            });
            XC_MethodHook taller = new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam param) {
                    if (!raised() || !(param.getResult() instanceof Integer)) return;
                    float density = ((Context) param.args[0]).getResources().getDisplayMetrics().density;
                    param.setResult((Integer) param.getResult() + Math.round(GROW_DP * density));
                }
            };
            for (String name : new String[]{"popover.SecPopOverViewModelImpl", "popover.SecPopOverViewModelDisabled"}) {
                Class<?> k = XposedHelpers.findClassIfExists(ui + name, cl);
                if (k != null) XposedBridge.hookAllMethods(k, "getDetailContainerHeight", taller);
            }
        } catch (Throwable t) {
            XposedBridge.log(TAG + "card stays where it is: " + t);
        }
    }

    /** True while the card body of the media card is being composed. */
    private static final ThreadLocal<Boolean> inCardBody = new ThreadLocal<>();

    /**
     * Removes the top padding above the card body. The padding is set in a synthetic lambda of
     * DetailPage (build specific name) which runs during layout, so it is recognised by the view model
     * it captured, our proxy, and the padding call is changed only while it runs.
     */
    private static void hookBleed(ClassLoader cl) {
        try {
            Class<?> body = XposedHelpers.findClass(
                    QS_UI + "details.DetailPageKt$$ExternalSyntheticLambda13", cl);
            Class<?> padding = XposedHelpers.findClass("androidx.compose.foundation.layout.PaddingKt", cl);
            XposedBridge.hookAllMethods(body, "invoke", new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam param) {
                    boolean ours = false;
                    try {
                        ours = MainHook.cfg.listOnly
                                && isCardViewModel(XposedHelpers.getObjectField(param.thisObject, "f$0"));
                    } catch (Throwable ignored) {
                    }
                    inCardBody.set(ours);
                }

                @Override
                protected void afterHookedMethod(MethodHookParam param) {
                    inCardBody.set(Boolean.FALSE);
                }
            });
            int hooked = 0;
            for (Method m : padding.getDeclaredMethods()) {
                Class<?>[] p = m.getParameterTypes();
                if (!m.getName().startsWith("padding") || p.length != 7 || p[2] != float.class || p[5] != int.class) continue;
                XposedBridge.hookMethod(m, new XC_MethodHook() {
                    @Override
                    protected void beforeHookedMethod(MethodHookParam param) {
                        if (Boolean.TRUE.equals(inCardBody.get()) && (Float) param.args[2] == (float) BLEED_DP) {
                            param.args[2] = 0f;
                            if (MainHook.cfg.debug) XposedBridge.log(TAG + "card top padding removed");
                        }
                    }
                });
                hooked++;
            }
            XposedBridge.log(TAG + "bleed hooked, padding functions=" + hooked);
        } catch (Throwable t) {
            XposedBridge.log(TAG + "art stays below the card's top: " + t);
        }
    }

    /** True while DetailPage composes the media card with our player. */
    private static boolean raised() {
        return Boolean.TRUE.equals(inCardPage.get()) && MainHook.cfg.listOnly;
    }

    /** Gives the tile the Compose card's spec. Returns false when the Compose pieces are not installed. */
    static boolean prepare(Object tile) {
        if (!installed) return false;
        try {
            XposedHelpers.setObjectField(tile, "mTileSpec", CARD_SPEC);
            return true;
        } catch (Throwable t) {
            XposedBridge.log(TAG + "cannot set the tile spec: " + t);
            return false;
        }
    }

    static void reset(Object tile) {
        cardTile = tile;
        bodyVm = null;
    }

    private static boolean isCardTile(Object quickTile) {
        try {
            return quickTile != null && cardTile != null
                    && XposedHelpers.getObjectField(quickTile, "tile") == cardTile;
        } catch (Throwable t) {
            return false;
        }
    }

    private static boolean isCardViewModel(Object vm) {
        return vm != null && Proxy.isProxyClass(vm.getClass())
                && Proxy.getInvocationHandler(vm) instanceof MediaViewModel;
    }

    private static Object bodyViewModel() throws Exception {
        Object vm = bodyVm;
        if (vm == null) {
            Class<?> unsafeClass = Class.forName("sun.misc.Unsafe");
            Field theUnsafe = unsafeClass.getDeclaredField("theUnsafe");
            theUnsafe.setAccessible(true);
            Object unsafe = theUnsafe.get(null);
            vm = unsafeClass.getMethod("allocateInstance", Class.class).invoke(unsafe, flashVmClass);
            bodyVm = vm;
        }
        return vm;
    }

    private static Object emptyAnswer(Class<?> type) {
        if (type == void.class || !type.isPrimitive()) return null;
        if (type == boolean.class) return Boolean.FALSE;
        if (type == int.class) return 0;
        if (type == long.class) return 0L;
        if (type == float.class) return 0f;
        if (type == double.class) return 0d;
        if (type == short.class) return (short) 0;
        if (type == byte.class) return (byte) 0;
        return (char) 0;
    }

    /** A DetailViewModel for the card: no header switch, SystemUI's "Media output" title, no Details button. */
    private static Object newViewModel(ClassLoader cl, Class<?> detailVm) {
        return Proxy.newProxyInstance(cl, new Class<?>[]{detailVm}, new MediaViewModel(cl));
    }

    /**
     * Marks and answers for the proxy DetailViewModel: no header row (the card body brings its own
     * player). Android has no InvocationHandler.invokeDefault, so the interface's other default
     * answers are repeated here.
     */
    private static final class MediaViewModel implements InvocationHandler {
        private final ClassLoader cl;
        private Object falseFlow;

        MediaViewModel(ClassLoader cl) {
            this.cl = cl;
        }

        private Object falseFlow() {
            if (falseFlow == null) {
                falseFlow = XposedHelpers.callStaticMethod(
                        XposedHelpers.findClass("kotlinx.coroutines.flow.StateFlowKt", cl),
                        "MutableStateFlow", Boolean.FALSE);
            }
            return falseFlow;
        }

        @Override
        public Object invoke(Object proxy, Method method, Object[] args) {
            switch (method.getName()) {
                case "getHasHeader":
                case "getEnabled":
                    return Boolean.FALSE;
                case "getTitleResId":
                    return titleResId();
                case "getSettingsIntent":
                case "getSummary":
                    return null;
                case "getState":
                case "getShowHeaderProgress":
                case "isSatelliteEnabled":
                    return falseFlow();
                case "hashCode":
                    return System.identityHashCode(proxy);
                case "equals":
                    return proxy == args[0];
                case "toString":
                    return "MediaOutputDetailViewModel";
                default:   // onDoneClicked, setDetailListening, setToggleState
                    return null;
            }
        }
    }

    private static int titleResId() {
        try {
            Context c = (Context) XposedHelpers.callStaticMethod(
                    XposedHelpers.findClass("android.app.ActivityThread", null), "currentApplication");
            if (MainHook.cfg.listOnly) {   // the player takes the title's place: use an empty string
                int empty = c.getResources().getIdentifier("calendar_component_name", "string", c.getPackageName());
                if (empty != 0 && c.getString(empty).isEmpty()) return empty;
            }
            return c.getResources().getIdentifier("sec_qs_media_player_media_output", "string", c.getPackageName());
        } catch (Throwable t) {
            return 0;
        }
    }

    /** Emits an AndroidView holding the media output view into the composition being built. */
    private static void emitBody(ClassLoader cl, Object composer) {
        Class<?> fn1 = XposedHelpers.findClass("kotlin.jvm.functions.Function1", cl);
        Class<?> unit = XposedHelpers.findClass("kotlin.Unit", cl);
        Object unitValue = XposedHelpers.getStaticObjectField(unit, "INSTANCE");

        Object factory = Proxy.newProxyInstance(cl, new Class<?>[]{fn1}, (p, m, a) -> {
            if (!m.getName().equals("invoke")) return objectMethod(p, m, a);
            return mediaView((Context) a[0]);
        });
        Object update = Proxy.newProxyInstance(cl, new Class<?>[]{fn1}, (p, m, a) ->
                m.getName().equals("invoke") ? unitValue : objectMethod(p, m, a));

        Object companion = XposedHelpers.getStaticObjectField(
                XposedHelpers.findClass("androidx.compose.ui.Modifier", cl), "Companion");
        Object modifier = XposedHelpers.callStaticMethod(
                XposedHelpers.findClass("androidx.compose.foundation.layout.SizeKt", cl),
                "fillMaxWidth$default", companion, 0f, 1, null);
        XposedHelpers.callStaticMethod(
                XposedHelpers.findClass("androidx.compose.ui.viewinterop.AndroidView_androidKt", cl),
                "AndroidView", factory, modifier, update, composer, 0, 0);
    }

    private static View mediaView(Context context) {
        Object tile = cardTile;
        if (tile == null) throw new IllegalStateException("no media output tile");
        Object adapter = XposedHelpers.callMethod(tile, "getDetailAdapter");
        View list = MainHook.boundHeight(
                (View) XposedHelpers.callMethod(adapter, "createDetailView", context, null, null));
        if (!MainHook.cfg.listOnly) return list;   // the panel's full card brings its own player
        try {
            float density = context.getResources().getDisplayMetrics().density;
            LinearLayout column = new LinearLayout(context);
            column.setOrientation(LinearLayout.VERTICAL);
            // The view reaches the card's outer edge at the sides and the top: step the player in by the
            // card's 1 dp outline on all three, taking the top step off its height so its bottom stays.
            int outline = Math.round(CARD_OUTLINE_DP * density);
            LinearLayout.LayoutParams player = new LinearLayout.LayoutParams(
                    -1, Math.round((PlayerHeader.HEIGHT_DP + BLEED_DP) * density) - outline);
            player.leftMargin = player.rightMargin = player.topMargin = outline;
            column.addView(new PlayerHeader(context), player);
            column.addView(list, new LinearLayout.LayoutParams(-1, list.getLayoutParams().height));
            return column;
        } catch (Throwable t) {
            XposedBridge.log(TAG + "player header failed, list only: " + t);
            return list;
        }
    }

    private static Object objectMethod(Object proxy, Method m, Object[] args) {
        switch (m.getName()) {
            case "hashCode":
                return System.identityHashCode(proxy);
            case "equals":
                return proxy == args[0];
            default:
                return "proxy";
        }
    }
}
