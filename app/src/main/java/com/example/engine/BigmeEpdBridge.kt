package com.example.engine

import android.content.Context
import android.os.Build
import android.view.SurfaceView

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

    // Bigme xrz EPD waveform constants
    const val EINK_GC16_MODE = 4
    const val EINK_GU16_MODE = 132
    const val EINK_DEFAULT_MODE = 178
    const val EINK_HANDWRITE_MODE = 1029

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
     * Hints Bigme's `XrzEinkManager` to apply a specific EPD waveform mode (e.g. [EINK_HANDWRITE_MODE]
     * or [EINK_DEFAULT_MODE]) to [surfaceView]. Strict no-op on non-Bigme devices.
     */
    fun setSurfaceViewRefreshMode(surfaceView: SurfaceView, mode: Int): Boolean {
        if (!DeviceCapabilities.detect().isBigmeDevice) return false
        return runCatching {
            val cls = Class.forName(XRZ_EINK_MANAGER_CLASS)
            val ctor = cls.getConstructor(Context::class.java)
            val manager = ctor.newInstance(surfaceView.context)
            val method = cls.getMethod(
                "setRefreshModeForSurfaceView",
                SurfaceView::class.java,
                Int::class.javaPrimitiveType
            )
            method.invoke(manager, surfaceView, mode)
            true
        }.getOrDefault(false)
    }

    /**
     * Attempts a genuine hardware EPD GC16 full-screen refresh to remove ghosting on Bigme devices.
     * Returns true iff a hardware refresh command was dispatched; false instructs caller to use software fallback.
     */
    fun triggerHardwareFullRefresh(activeBackend: InkRenderBackend?): Boolean {
        if (activeBackend is BigmeNativeSurfaceBackend && activeBackend.triggerHardwareGc16Refresh()) {
            return true
        }
        // Secondary passive path: invoke XrzEinkManager.forceGlobalRefresh(EINK_GC16_MODE)
        // or nativeForceGlobalRefresh(EINK_GC16_MODE) when present in Bigme firmware.
        return runCatching {
            val cls = Class.forName(XRZ_EINK_MANAGER_CLASS)
            val intMethod = cls.declaredMethods.firstOrNull {
                (it.name == "forceGlobalRefresh" || it.name == "nativeForceGlobalRefresh") &&
                    it.parameterCount == 1 &&
                    it.parameterTypes[0] == Int::class.javaPrimitiveType
            }
            if (intMethod != null) {
                intMethod.isAccessible = true
                if (java.lang.reflect.Modifier.isStatic(intMethod.modifiers)) {
                    intMethod.invoke(null, EINK_GC16_MODE)
                    return@runCatching true
                }
            }
            val zeroArgMethod = cls.declaredMethods.firstOrNull {
                (it.name == "forceGlobalRefresh" || it.name == "nativeForceGlobalRefresh") &&
                    it.parameterCount == 0
            } ?: return@runCatching false
            zeroArgMethod.isAccessible = true
            if (java.lang.reflect.Modifier.isStatic(zeroArgMethod.modifiers)) {
                zeroArgMethod.invoke(null)
                true
            } else {
                val ctor = cls.declaredConstructors.firstOrNull { it.parameterCount == 0 } ?: return@runCatching false
                ctor.isAccessible = true
                val instance = ctor.newInstance()
                zeroArgMethod.invoke(instance)
                true
            }
        }.getOrDefault(false)
    }
}
