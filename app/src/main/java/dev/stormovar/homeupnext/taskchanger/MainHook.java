package dev.stormovar.homeupnext.taskchanger;

import android.view.View;

import de.robv.android.xposed.IXposedHookLoadPackage;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;
import de.robv.android.xposed.callbacks.XC_LoadPackage;

/**
 * Task changer styles. Runs inside One UI Home. One framework method is hooked,
 * WindowManagerGlobal.addView (plus TaskSceneView.setTiltRadian for the 3D cube), to see every window One UI Home opens (the task changer may live in
 * the home activity's window or in a window of its own). Everything else happens in a pre-draw
 * listener on those windows; see {@link RecentsFx}.
 */
public class MainHook implements IXposedHookLoadPackage {

    static final String LAUNCHER_PKG = "com.sec.android.app.launcher";
    static final String SCENE_CLASS = "com.honeyspace.common.taskscene.TaskSceneView";

    @Override
    public void handleLoadPackage(XC_LoadPackage.LoadPackageParam lpparam) {
        if (!LAUNCHER_PKG.equals(lpparam.packageName)) return;
        if (lpparam.processName != null && lpparam.processName.contains(":")) return;

        RecentsFx.sceneClass = XposedHelpers.findClassIfExists(SCENE_CLASS, lpparam.classLoader);
        XposedBridge.log(RecentsFx.TAG + "loaded into " + lpparam.processName + ", TaskSceneView "
                + (RecentsFx.sceneClass != null ? "found" : "missing, matching cards by name"));

        // One UI's Tilt stack leans each thumbnail itself; the 3D cube holds that lean at 0.
        if (RecentsFx.sceneClass != null) {
            try {
                XposedBridge.hookAllMethods(RecentsFx.sceneClass, "setTiltRadian", new XC_MethodHook() {
                    @Override
                    protected void beforeHookedMethod(MethodHookParam param) {
                        if (param.args.length == 1 && param.args[0] instanceof Double
                                && CardEngine.holdTilt((View) param.thisObject, (Double) param.args[0])) {
                            param.args[0] = 0d;
                        }
                    }
                });
            } catch (Throwable t) {
                XposedBridge.log(RecentsFx.TAG + "tilt hook failed: " + t);
            }
        }

        Class<?> wmg = XposedHelpers.findClass("android.view.WindowManagerGlobal", null);
        XposedBridge.hookAllMethods(wmg, "addView", new XC_MethodHook() {
            @Override
            protected void afterHookedMethod(MethodHookParam param) {
                if (param.getThrowable() != null) return;
                Object v = param.args.length > 0 ? param.args[0] : null;
                if (v instanceof View) {
                    try {
                        RecentsFx.attach((View) v);
                    } catch (Throwable t) {
                        XposedBridge.log(RecentsFx.TAG + "attach failed: " + t);
                    }
                }
            }
        });
    }
}
