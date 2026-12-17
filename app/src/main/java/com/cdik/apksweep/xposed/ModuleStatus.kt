package com.cdik.apksweep.xposed

object ModuleStatus {
    /**
     * Replaced by Xposed when the module is active in our own app.
     */
    @JvmStatic
    fun isModuleActive(): Boolean = false
}
