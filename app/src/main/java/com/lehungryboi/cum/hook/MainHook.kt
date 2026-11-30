package com.lehungryboi.cum.hook

import de.robv.android.xposed.IXposedHookLoadPackage
import de.robv.android.xposed.callbacks.XC_LoadPackage

/**
 * LSPosed/Xposed entry point. Only system_server (package "android") is hooked.
 */
class MainHook : IXposedHookLoadPackage {
    override fun handleLoadPackage(lpparam: XC_LoadPackage.LoadPackageParam) {
        if (lpparam.packageName != "android") return
        InputFilterInstaller.install(lpparam.classLoader)
    }
}
