package com.example.engine

import android.os.Build

/**
 * Runtime hardware probe snapshot for Bigme / E-Ink devices.
 * Populated strictly from real runtime reflection checks (never assumed).
 */
data class BigmeProbeReport(
    val deviceLabel: String = "${Build.MANUFACTURER} / ${Build.BRAND} / ${Build.MODEL} (API ${Build.VERSION.SDK_INT})",
    val isBigmeHardware: Boolean = false,
    val handwrittenClientFound: Boolean = false,
    val handwrittenKeyMethods: String = "Ninguno",
    val handwrittenStatus: String = "No probado",
    val daemonInputEventsCount: Int = 0,
    val xrzEinkManagerFound: Boolean = false,
    val xrzGlobalRefreshAvailable: Boolean = false,
    val activeBackendName: String = "N/A"
) {
    fun toCopyableText(): String = buildString {
        appendLine("=== Diagnóstico Inkopad E-Ink / Bigme ===")
        appendLine("Dispositivo: $deviceLabel")
        appendLine("Detectado Bigme: $isBigmeHardware")
        appendLine("Motor activo: $activeBackendName")
        appendLine("com.xrz.HandwrittenClient: ${if (handwrittenClientFound) "PRESENTE" else "NO ENCONTRADO"}")
        appendLine("Métodos clave: $handwrittenKeyMethods")
        appendLine("Estado conexión daemon: $handwrittenStatus")
        appendLine("Eventos binder InputListener: $daemonInputEventsCount")
        appendLine("xrz.framework.manager.XrzEinkManager: ${if (xrzEinkManagerFound) "PRESENTE" else "NO ENCONTRADO"} (globalRefresh=$xrzGlobalRefreshAvailable)")
    }
}

/**
 * Passive, zero-root capability probe and hardware EPD refresh bridge for Bigme firmware.
 * All reflection calls are strictly guarded with runCatching so non-Bigme devices (e.g., Samsung A54)
 * and firmware updates never crash.
 */
object BigmeEpdBridge {

    const val HANDWRITTEN_CLIENT_CLASS = "com.xrz.HandwrittenClient"
    const val INPUT_LISTENER_CLASS = "com.xrz.HandwrittenClient\$InputListener"
    const val XRZ_EINK_MANAGER_CLASS = "xrz.framework.manager.XrzEinkManager"

    fun probeStaticCapabilities(
        activeBackendName: String = "N/A",
        connectionStatus: String = "Pendiente",
        daemonEventsCount: Int = 0
    ): BigmeProbeReport {
        val caps = DeviceCapabilities.detect()
        val hwClass = runCatching { Class.forName(HANDWRITTEN_CLIENT_CLASS) }.getOrNull()
        val keyMethods = if (hwClass != null) {
            val wanted = listOf("bindView", "connect", "registerInputListener", "getCanvas", "inValidate", "setInputEnabled", "setOverlayEnabled")
            val present = wanted.filter { name -> hwClass.methods.any { it.name == name } }
            if (present.isEmpty()) "Sin métodos esperados" else present.joinToString(", ")
        } else {
            "Ninguno"
        }

        val xrzClass = runCatching { Class.forName(XRZ_EINK_MANAGER_CLASS) }.getOrNull()
        val hasGlobalRefresh = xrzClass?.declaredMethods?.any {
            it.name.contains("GlobalRefresh", ignoreCase = true) ||
                it.name.contains("ForceGlobalRefresh", ignoreCase = true)
        } == true

        return BigmeProbeReport(
            deviceLabel = "${caps.manufacturer} / ${caps.brand} / ${caps.model} (API ${caps.apiLevel})",
            isBigmeHardware = caps.isBigmeDevice,
            handwrittenClientFound = hwClass != null,
            handwrittenKeyMethods = keyMethods,
            handwrittenStatus = connectionStatus,
            daemonInputEventsCount = daemonEventsCount,
            xrzEinkManagerFound = xrzClass != null,
            xrzGlobalRefreshAvailable = hasGlobalRefresh,
            activeBackendName = activeBackendName
        )
    }

    /**
     * Attempts a genuine hardware EPD GC16 full-screen refresh to remove ghosting on Bigme devices.
     * Returns true iff a hardware refresh command was dispatched; false instructs caller to use software fallback.
     */
    fun triggerHardwareFullRefresh(activeBackend: InkRenderBackend?): Boolean {
        if (activeBackend is BigmeNativeSurfaceBackend && activeBackend.triggerHardwareGc16Refresh()) {
            return true
        }
        // Secondary passive path: check static/default XrzEinkManager global refresh if exposed without root
        return runCatching {
            val cls = Class.forName(XRZ_EINK_MANAGER_CLASS)
            val method = cls.declaredMethods.firstOrNull {
                it.name == "nativeForceGlobalRefresh" && it.parameterCount == 0
            } ?: return@runCatching false
            method.isAccessible = true
            if (java.lang.reflect.Modifier.isStatic(method.modifiers)) {
                method.invoke(null)
                true
            } else {
                val ctor = cls.declaredConstructors.firstOrNull { it.parameterCount == 0 } ?: return@runCatching false
                ctor.isAccessible = true
                val instance = ctor.newInstance()
                method.invoke(instance)
                true
            }
        }.getOrDefault(false)
    }
}
