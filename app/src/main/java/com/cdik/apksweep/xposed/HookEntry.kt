package com.cdik.apksweep.xposed

import android.app.AndroidAppHelper
import android.content.Intent
import de.robv.android.xposed.IXposedHookLoadPackage
import de.robv.android.xposed.XC_MethodHook
import de.robv.android.xposed.XC_MethodReplacement
import de.robv.android.xposed.XposedBridge
import de.robv.android.xposed.XposedHelpers
import de.robv.android.xposed.callbacks.XC_LoadPackage

class HookEntry : IXposedHookLoadPackage {

    companion object {
        private const val TAG = "ApkSweep"
        private const val SELF_PKG = "com.cdik.apksweep"
        private const val ACTION_INSTALLED = "com.cdik.apksweep.ACTION_PACKAGE_INSTALLED"
        private const val EXTRA_PACKAGE = "package_name"

        /**
         * Replaced by Xposed when the module is active in our own app.
         */
        @JvmStatic
        fun isModuleActive(): Boolean = false
    }

    override fun handleLoadPackage(lpparam: XC_LoadPackage.LoadPackageParam) {
        if (lpparam.packageName == SELF_PKG) {
            XposedHelpers.findAndHookMethod(
                "com.cdik.apksweep.xposed.ModuleStatus",
                lpparam.classLoader,
                "isModuleActive",
                XC_MethodReplacement.returnConstant(true)
            )
            return
        }

        if (lpparam.packageName != "android") return

        // Android 13+ uses BroadcastHelper.sendPackageBroadcast; Android 10-12 uses PackageManagerService.sendPackageBroadcast
        val targetClass = XposedHelpers.findClassIfExists(
            "com.android.server.pm.BroadcastHelper",
            lpparam.classLoader
        ) ?: XposedHelpers.findClassIfExists(
            "com.android.server.pm.PackageManagerService",
            lpparam.classLoader
        )

        if (targetClass == null) {
            XposedBridge.log("$TAG: Could not find BroadcastHelper or PackageManagerService")
            return
        }

        XposedBridge.hookAllMethods(targetClass, "sendPackageBroadcast", object : XC_MethodHook() {
            override fun afterHookedMethod(param: MethodHookParam) {
                val action = param.args.getOrNull(0) as? String ?: return
                if (action != Intent.ACTION_PACKAGE_ADDED && action != Intent.ACTION_PACKAGE_REPLACED) {
                    return
                }
                val pkg = param.args.getOrNull(1) as? String ?: return
                if (pkg == SELF_PKG) return

                try {
                    val context = AndroidAppHelper.currentApplication() ?: return
                    val intent = Intent(ACTION_INSTALLED).apply {
                        setPackage(SELF_PKG)
                        putExtra(EXTRA_PACKAGE, pkg)
                        addFlags(Intent.FLAG_INCLUDE_STOPPED_PACKAGES)
                    }
                    context.sendBroadcast(intent)
                } catch (t: Throwable) {
                    XposedBridge.log("$TAG: Failed to notify $SELF_PKG for $pkg: ${t.message}")
                }
            }
        })
    }
}
