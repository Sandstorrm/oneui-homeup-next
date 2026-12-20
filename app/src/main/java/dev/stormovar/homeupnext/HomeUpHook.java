package dev.stormovar.homeupnext;

import de.robv.android.xposed.IXposedHookLoadPackage;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.callbacks.XC_LoadPackage;

/**
 * The single Xposed entry point. Hands every loaded package to each feature's own hook, exactly as
 * the standalone modules did. Each feature checks the package itself (One UI Home, or the System
 * Framework for the unlock animation) and reads its own on/off switch at run time, so a feature
 * that is switched off in the app does nothing. One feature failing never stops the others.
 */
public class HomeUpHook implements IXposedHookLoadPackage {

    private final IXposedHookLoadPackage[] features = {
            new dev.stormovar.homeupnext.unlock.MainHook(),
            new dev.stormovar.homeupnext.appopen.MainHook(),
            new dev.stormovar.homeupnext.cylinder.MainHook(),
            new dev.stormovar.homeupnext.gravitation.MainHook(),
            new dev.stormovar.homeupnext.taskchanger.MainHook(),
            new dev.stormovar.homeupnext.mediaoutput.MainHook(),
    };

    @Override
    public void handleLoadPackage(XC_LoadPackage.LoadPackageParam lpparam) {
        for (IXposedHookLoadPackage f : features) {
            try {
                f.handleLoadPackage(lpparam);
            } catch (Throwable t) {
                XposedBridge.log("HomeUpNext: " + f.getClass().getName() + " failed in "
                        + lpparam.packageName + ": " + t);
            }
        }
    }
}
