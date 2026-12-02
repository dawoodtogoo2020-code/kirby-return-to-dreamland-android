// SPDX-License-Identifier: GPL-2.0-or-later
package org.dolphinemu.dolphinemu.activities

import android.app.Activity
import android.content.Context
import android.hardware.display.DisplayManager
import android.os.Handler
import android.os.Looper
import android.view.Display
import org.dolphinemu.dolphinemu.features.settings.model.NativeConfig
import org.dolphinemu.dolphinemu.utils.DirectoryInitialization
import kotlin.math.roundToInt

/** Negotiates high refresh only for the emulation window and its current display. */
class KirbyDisplay(private val activity: Activity) : DisplayManager.DisplayListener {
    private val manager = activity.getSystemService(Context.DISPLAY_SERVICE) as DisplayManager

    fun start() {
        manager.registerDisplayListener(this, Handler(Looper.getMainLooper()))
        update()
    }

    fun stop() = manager.unregisterDisplayListener(this)

    override fun onDisplayAdded(displayId: Int) {}
    override fun onDisplayRemoved(displayId: Int) {}
    override fun onDisplayChanged(displayId: Int) {
        if (displayId == screen(activity).displayId) update()
    }

    fun update() {
        if (!DirectoryInitialization.areDolphinDirectoriesReady()) return
        val display = screen(activity)
        val chosen = if (enabled(activity)) highMode(display) else null
        val attrs = activity.window.attributes
        if (attrs.preferredDisplayModeId != (chosen?.modeId ?: 0)) {
            attrs.preferredDisplayModeId = chosen?.modeId ?: 0
            activity.window.attributes = attrs
        }
        // Respect battery saver and OS refresh-rate overrides.
        val effectiveHz = if (chosen != null && display.refreshRate >= 89f)
            minOf(120, display.refreshRate.roundToInt()) else 0
        setRate(effectiveHz)
    }

    companion object {
        @Suppress("DEPRECATION") private fun screen(activity: Activity): Display =
            activity.windowManager.defaultDisplay

        private fun highMode(display: Display): Display.Mode? {
            val current = display.mode
            val modes = display.supportedModes.filter {
                it.physicalWidth == current.physicalWidth && it.physicalHeight == current.physicalHeight &&
                    it.refreshRate >= 89f
            }
            return modes.filter { it.refreshRate <= 120.5f }.maxByOrNull { it.refreshRate }
                ?: modes.minByOrNull { it.refreshRate }
        }

        fun targetHz(activity: Activity) = highMode(screen(activity))?.refreshRate?.roundToInt()?.coerceAtMost(120)
        fun actualHz(activity: Activity) = screen(activity).refreshRate.roundToInt()
        fun enabled(activity: Activity) = activity.getSharedPreferences("kirby-disc", Context.MODE_PRIVATE)
            .getBoolean("motion-interpolation", false)

        fun setRate(hz: Int) {
            val base = NativeConfig.LAYER_BASE
            if (NativeConfig.getInt(base, "Dolphin", "Core", "KirbyDisplayHz", 0) != hz)
                NativeConfig.setInt(base, "Dolphin", "Core", "KirbyDisplayHz", hz)
        }
    }
}
