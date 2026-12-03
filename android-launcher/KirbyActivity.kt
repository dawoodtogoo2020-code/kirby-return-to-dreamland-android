// SPDX-License-Identifier: GPL-2.0-or-later
package org.dolphinemu.dolphinemu.activities

import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.text.TextUtils
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.dolphinemu.dolphinemu.R
import org.dolphinemu.dolphinemu.features.input.model.ControllerInterface
import org.dolphinemu.dolphinemu.features.input.model.MappingCommon
import org.dolphinemu.dolphinemu.features.input.model.controlleremu.EmulatedController
import org.dolphinemu.dolphinemu.features.settings.model.BooleanSetting
import org.dolphinemu.dolphinemu.features.settings.model.IntSetting
import org.dolphinemu.dolphinemu.features.settings.model.NativeConfig
import org.dolphinemu.dolphinemu.features.settings.model.StringSetting
import org.dolphinemu.dolphinemu.features.settings.ui.MenuTag
import org.dolphinemu.dolphinemu.features.settings.ui.SettingsActivity
import org.dolphinemu.dolphinemu.model.GameFile
import org.dolphinemu.dolphinemu.utils.AfterDirectoryInitializationRunner
import org.dolphinemu.dolphinemu.utils.DirectoryInitialization
import java.io.File

class KirbyActivity : AppCompatActivity() {

    private enum class Screen(val title: String) {
        HOME("★ Play"),
        DISPLAY("Display"),
        GRAPHICS("Graphics"),
        CONTROLS("Controls")
    }

    private val prefs by lazy { getSharedPreferences("kirby-disc", MODE_PRIVATE) }
    private val customRatios = listOf(31 to 27, 21 to 9, 32 to 9)
    private val aspectLabels = listOf(
        "Original",
        "16:9",
        "4:3",
        "Stretch",
        "Native panel",
        "Ultrawide 21:9",
        "Super Wide 32:9"
    )
    private val scaleLabels = listOf("Auto", "1× Wii", "2× Wii", "3× Wii", "4× Wii")
    private val shaderModes = listOf(
        3 to "Async Skip (Fastest)",
        2 to "Hybrid Ubershaders",
        1 to "Exclusive Ubershaders",
        0 to "Synchronous"
    )
    private val engineLabels = listOf(
        "Native Kirby Engine",
        "Full Native (All)",
        "Dolphin JIT"
    )
    private val audioBufferValues = listOf(100 to "100 ms", 140 to "140 ms (Smooth)", 180 to "180 ms")
    private val msaaValues = listOf(1 to "Off", 2 to "2× MSAA", 4 to "4× MSAA")
    private val anisoValues = listOf(-1 to "Auto", 0 to "1×", 1 to "2×", 2 to "4×", 3 to "8×", 4 to "16×")
    private val builtInShaders = listOf(
        "" to "Off (Clean)",
        "CRT_Trinitron" to "CRT Trinitron",
        "CRT_Scanlines_Flat" to "CRT Flat Scanlines",
        "CRT_Consumer_Curved" to "CRT Curved TV",
        "Star_Glow" to "Star Glow",
        "DreamLand_Vivid" to "Dream Land Vivid",
        "LCD_Handheld" to "Handheld LCD",
        "FXAA" to "FXAA Smooth",
        "auto_toon" to "Toon Outline"
    )

    private var ready = false
    private var busy = false
    private var currentScreen = Screen.HOME

    private lateinit var backdrop: DreamLandBackdropView
    private lateinit var contentHost: FrameLayout
    private lateinit var statusToastBar: TextView
    private val tabButtons = mutableMapOf<Screen, TextView>()
    private var playHeroButton: View? = null

    private val picker = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) openGame(uri, true)
    }

    private val shaderPicker = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) importCustomShader(uri)
    }

    private fun dp(v: Float): Int = (v * resources.displayMetrics.density).toInt()
    private fun dp(v: Int): Int = dp(v.toFloat())

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        @Suppress("DEPRECATION")
        window.statusBarColor = Color.TRANSPARENT
        @Suppress("DEPRECATION")
        window.navigationBarColor = Color.TRANSPARENT

        val root = FrameLayout(this)
        backdrop = DreamLandBackdropView(this)
        root.addView(backdrop, FrameLayout.LayoutParams(-1, -1))

        val shell = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(14), dp(18), dp(14))
        }
        ViewCompat.setOnApplyWindowInsetsListener(shell) { view, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            view.setPadding(
                dp(18) + bars.left,
                dp(12) + bars.top,
                dp(18) + bars.right,
                dp(12) + bars.bottom
            )
            insets
        }
        root.addView(shell, FrameLayout.LayoutParams(-1, -1))

        // Top navigation bar with L1/R1 hints
        shell.addView(buildTopNavBar(), LinearLayout.LayoutParams(-1, -2).apply {
            bottomMargin = dp(10)
        })

        // Status / feedback bar (hidden unless showing message)
        statusToastBar = TextView(this).apply {
            visibility = View.GONE
            setTextColor(KirbyColors.GOLD_SOFT)
            textSize = 13f
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            background = KirbyDrawables.roundedCard(this@KirbyActivity, KirbyColors.SURFACE_DEEP, KirbyColors.GOLD, 12f, 1.2f)
            setPadding(dp(14), dp(8), dp(14), dp(8))
        }
        shell.addView(statusToastBar, LinearLayout.LayoutParams(-1, -2).apply {
            bottomMargin = dp(8)
        })

        // Scrollable screen container
        contentHost = FrameLayout(this)
        shell.addView(contentHost, LinearLayout.LayoutParams(-1, 0, 1f))

        // Footer hint bar
        shell.addView(buildFooterHints(), LinearLayout.LayoutParams(-1, -2).apply {
            topMargin = dp(8)
        })

        setContentView(root)
        renderCurrentScreen(focusDefault = false)

        DirectoryInitialization.start(applicationContext)
        AfterDirectoryInitializationRunner().runWithLifecycle(this) {
            ready = true
            syncBundledShaders()
            // Upgrade only the former 31:27 preset; preserve every other aspect selection.
            if (IntSetting.GFX_ASPECT_RATIO.int == 5 && selectedAspect() == 4) {
                applyAspect(4)
                NativeConfig.save(NativeConfig.LAYER_BASE)
            }
            if (Build.MODEL.equals("Retroid Pocket Classic", ignoreCase = true) &&
                !prefs.getBoolean("retroid-v6-defaults-configured", false)
            ) {
                if (prefs.all.isEmpty()) {
                    applyOptimalRetroidPreset(showNotice = false)
                } else {
                    // Upgrade existing Retroid installs: Cubeb AAudio + 140 ms cushion +
                    // click-free underrun hysteresis, Native Kirby Engine, Wii 16:9, no bench log.
                    BooleanSetting.SYSCONF_WIDESCREEN.setBoolean(NativeConfig.LAYER_BASE, true)
                    NativeConfig.setBoolean(NativeConfig.LAYER_BASE, "Dolphin", "Core", "KirbyHudAspectFix", true)
                    NativeConfig.setBoolean(NativeConfig.LAYER_BASE, "GFX", "Settings", "LogRenderTimeToFile", false)
                    NativeConfig.setString(NativeConfig.LAYER_BASE, "Dolphin", "DSP", "Backend", "Cubeb")
                    NativeConfig.setBoolean(NativeConfig.LAYER_BASE, "Dolphin", "DSP", "DSPThread", true)
                    NativeConfig.setInt(NativeConfig.LAYER_BASE, "Dolphin", "Core", "AudioBufferSize", 140)
                    NativeConfig.setInt(NativeConfig.LAYER_BASE, "Dolphin", "Core", "AudioLatency", 20)
                    NativeConfig.setBoolean(NativeConfig.LAYER_BASE, "Dolphin", "Core", "AudioPreservePitch", true)
                    NativeConfig.setBoolean(NativeConfig.LAYER_BASE, "Dolphin", "Core", "AudioFillGaps", true)
                    NativeConfig.save(NativeConfig.LAYER_BASE)
                }
                prefs.edit().putBoolean("retroid-v6-defaults-configured", true).apply()
            }
            renderCurrentScreen(focusDefault = true)
        }
    }

    override fun onResume() {
        super.onResume()
        backdrop.setAnimating(true)
        if (ready && !busy) {
            renderCurrentScreen(focusDefault = currentScreen == Screen.HOME)
        }
    }

    override fun onPause() {
        backdrop.setAnimating(false)
        super.onPause()
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        if (busy) return true
        when (keyCode) {
            KeyEvent.KEYCODE_BUTTON_L1 -> {
                val screens = Screen.values()
                switchScreen(screens[(currentScreen.ordinal + screens.size - 1) % screens.size])
                return true
            }
            KeyEvent.KEYCODE_BUTTON_R1 -> {
                val screens = Screen.values()
                switchScreen(screens[(currentScreen.ordinal + 1) % screens.size])
                return true
            }
            KeyEvent.KEYCODE_BUTTON_B, KeyEvent.KEYCODE_BACK -> {
                if (currentScreen != Screen.HOME) {
                    switchScreen(Screen.HOME)
                    return true
                }
            }
            KeyEvent.KEYCODE_BUTTON_START -> {
                if (currentScreen == Screen.HOME && ready) {
                    launchOrPickDisc()
                    return true
                }
            }
        }
        return super.onKeyDown(keyCode, event)
    }

    private fun switchScreen(target: Screen) {
        if (currentScreen == target) return
        currentScreen = target
        showStatusMessage(null)
        renderCurrentScreen(focusDefault = true)
    }

    private fun buildTopNavBar(): View {
        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = KirbyDrawables.roundedCard(this@KirbyActivity, KirbyColors.SURFACE_DEEP, KirbyColors.STROKE_SUBTLE, 20f, 1.1f)
            setPadding(dp(10), dp(7), dp(10), dp(7))
        }

        val l1Badge = TextView(this).apply {
            text = "L1"
            textSize = 11f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(KirbyColors.GOLD)
            background = KirbyDrawables.badge(this@KirbyActivity, 0x33FFD43B, 0x66FFD43B)
            setPadding(dp(8), dp(4), dp(8), dp(4))
        }
        bar.addView(l1Badge, LinearLayout.LayoutParams(-2, -2).apply { marginEnd = dp(8) })

        for (screen in Screen.values()) {
            val tab = TextView(this).apply {
                text = screen.title
                textSize = 14f
                typeface = Typeface.DEFAULT_BOLD
                gravity = Gravity.CENTER
                isFocusable = true
                isClickable = true
                setPadding(dp(14), dp(8), dp(14), dp(8))
                setOnClickListener { switchScreen(screen) }
                attachFocusScale(this)
            }
            tabButtons[screen] = tab
            bar.addView(tab, LinearLayout.LayoutParams(0, -2, 1f).apply {
                marginStart = dp(4)
                marginEnd = dp(4)
            })
        }

        val r1Badge = TextView(this).apply {
            text = "R1"
            textSize = 11f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(KirbyColors.GOLD)
            background = KirbyDrawables.badge(this@KirbyActivity, 0x33FFD43B, 0x66FFD43B)
            setPadding(dp(8), dp(4), dp(8), dp(4))
        }
        bar.addView(r1Badge, LinearLayout.LayoutParams(-2, -2).apply { marginStart = dp(8) })
        return bar
    }

    private fun updateTabBarStyles() {
        for ((screen, view) in tabButtons) {
            val active = screen == currentScreen
            view.background = KirbyDrawables.pillChip(this, active)
            view.setTextColor(if (active) Color.WHITE else KirbyColors.TEXT_SUB)
        }
    }

    private fun buildFooterHints(): View {
        return TextView(this).apply {
            text = "D-Pad / Touch Navigate   ·   A Select   ·   B Home   ·   L1 / R1 Switch Tabs   ·   Start Play"
            textSize = 11.5f
            setTextColor(KirbyColors.TEXT_MUTED)
            gravity = Gravity.CENTER
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
    }

    private fun renderCurrentScreen(focusDefault: Boolean) {
        updateTabBarStyles()
        val focusedTag = currentFocus?.tag
        contentHost.removeAllViews()
        val scroll = ScrollView(this).apply {
            isFillViewport = true
            isVerticalScrollBarEnabled = false
        }
        val body = when (currentScreen) {
            Screen.HOME -> buildHomeScreen()
            Screen.DISPLAY -> buildDisplayScreen()
            Screen.GRAPHICS -> buildGraphicsScreen()
            Screen.CONTROLS -> buildControlsScreen()
        }
        scroll.addView(body, ViewGroup.LayoutParams(-1, -2))
        contentHost.addView(scroll, FrameLayout.LayoutParams(-1, -1))

        if (focusedTag != null && !focusDefault) {
            body.findViewWithTag<View>(focusedTag)?.requestFocus()
        } else if (focusDefault) {
            when (currentScreen) {
                Screen.HOME -> playHeroButton?.requestFocus()
                else -> tabButtons[currentScreen]?.requestFocus()
            }
        }
    }

    // -------------------------------------------------------------------------
    // SCREEN 1: HOME
    // -------------------------------------------------------------------------
    private fun buildHomeScreen(): View {
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val hasGame = prefs.contains("uri")

        // Hero Card: Cover Art + Title + Live Status Pills + PLAY Button
        val hero = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = KirbyDrawables.roundedCard(this@KirbyActivity, KirbyColors.SURFACE, KirbyColors.STROKE_PINK, 20f, 1.5f)
            setPadding(dp(14), dp(11), dp(14), dp(11))
        }

        val coverFrame = FrameLayout(this).apply {
            background = KirbyDrawables.roundedCard(this@KirbyActivity, KirbyColors.SURFACE_DEEP, KirbyColors.GOLD, 14f, 2f)
            setPadding(dp(3), dp(3), dp(3), dp(3))
            clipToOutline = true
            outlineProvider = ViewOutlineProvider.BACKGROUND
        }
        coverFrame.addView(ImageView(this).apply {
            setImageResource(R.drawable.kirby_cover)
            scaleType = ImageView.ScaleType.CENTER_CROP
            contentDescription = "Kirby's Return to Dream Land Cover Art"
        }, FrameLayout.LayoutParams(dp(106), dp(148)))
        hero.addView(coverFrame, LinearLayout.LayoutParams(-2, -2).apply { marginEnd = dp(16) })

        val rightCol = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        rightCol.addView(TextView(this).apply {
            text = "★  ANDROID NATIVE PORT · SUKE01"
            textSize = 11f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(KirbyColors.GOLD)
            letterSpacing = 0.08f
        })
        rightCol.addView(TextView(this).apply {
            text = "Kirby's Return to Dream Land"
            textSize = 22f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(KirbyColors.TEXT_MAIN)
            setPadding(0, dp(2), 0, dp(4))
        })
        rightCol.addView(TextView(this).apply {
            text = if (hasGame) "Ready to play · Retroid controls & save synced"
                   else "Select your US Wii disc image (RVZ, ISO or WBFS) to start"
            textSize = 12.5f
            setTextColor(KirbyColors.TEXT_SUB)
            setPadding(0, 0, 0, dp(9))
        })

        // Status pills row
        val pills = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        if (ready) {
            pills.addView(statusPill(aspectLabels.getOrNull(selectedAspect()) ?: "Custom", 0x33FF5E9C))
            pills.addView(statusPill("${currentBackendLabel()} · ${currentScaleShort()}", 0x334FB8FF))
            pills.addView(statusPill(currentEngineShort(), 0x3334D399))
        } else {
            pills.addView(statusPill("Initializing…", 0x33FFFFFF))
        }
        rightCol.addView(pills, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(12) })

        // Primary PLAY CTA Button
        val playBtn = TextView(this).apply {
            tag = "home_play"
            text = if (hasGame) "▶   PLAY KIRBY" else "★   CHOOSE DISC IMAGE"
            textSize = 17f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            isFocusable = true
            isClickable = true
            isEnabled = ready && !busy
            background = KirbyDrawables.heroButton(this@KirbyActivity, 16f)
            setPadding(dp(20), dp(12), dp(20), dp(12))
            setOnClickListener { launchOrPickDisc() }
            attachFocusScale(this, 1.03f)
        }
        playHeroButton = playBtn
        rightCol.addView(playBtn, LinearLayout.LayoutParams(-1, -2))

        hero.addView(rightCol, LinearLayout.LayoutParams(0, -2, 1f))
        col.addView(hero, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(10) })

        // 2x2 Quick Navigation Grid
        val row1 = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        row1.addView(
            menuCard(
                tagId = "card_display",
                badge = "SCREEN",
                badgeColor = 0x334FB8FF,
                title = "Display, Aspect & CRT",
                subtitle = if (ready) "${aspectLabels.getOrNull(selectedAspect()) ?: "Custom"} · ${currentScaleShort()} · ${currentPostShaderLabel()}" else "Framing, resolution & CRT shaders"
            ) { switchScreen(Screen.DISPLAY) },
            LinearLayout.LayoutParams(0, -1, 1f).apply { marginEnd = dp(7) }
        )
        row1.addView(
            menuCard(
                tagId = "card_graphics",
                badge = "PERF",
                badgeColor = 0x3334D399,
                title = "Graphics & Performance",
                subtitle = if (ready) "${currentBackendLabel()} · ${currentShaderShort()} · ${currentEngineShort()}" else "Shaders & smoothness"
            ) { switchScreen(Screen.GRAPHICS) },
            LinearLayout.LayoutParams(0, -1, 1f).apply { marginStart = dp(7) }
        )
        col.addView(row1, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(8) })

        val row2 = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        row2.addView(
            menuCard(
                tagId = "card_controls",
                badge = "INPUT",
                badgeColor = 0x33FF5E9C,
                title = "Controls & Disc Image",
                subtitle = if (hasGame) "Sideways D-Pad fixed · ${currentDiscFileName()}" else "Configure Retroid controls & Wii disc"
            ) { switchScreen(Screen.CONTROLS) },
            LinearLayout.LayoutParams(0, -1, 1f).apply { marginEnd = dp(7) }
        )
        row2.addView(
            menuCard(
                tagId = "card_advanced",
                badge = "CORE",
                badgeColor = 0x33FFD43B,
                title = "Advanced Settings",
                subtitle = "Open full Dolphin graphics, audio & controller menus"
            ) { SettingsActivity.launch(this, MenuTag.SETTINGS) },
            LinearLayout.LayoutParams(0, -1, 1f).apply { marginStart = dp(7) }
        )
        col.addView(row2, LinearLayout.LayoutParams(-1, -2))

        return col
    }

    // -------------------------------------------------------------------------
    // SCREEN 2: DISPLAY & ASPECT RATIO
    // -------------------------------------------------------------------------
    private fun buildDisplayScreen(): View {
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }

        // Live visual preview widget
        val activeShader = if (ready) currentPostShaderId() else ""
        val preview = AspectPreviewView(this).apply {
            aspectIndex = if (ready) selectedAspect() else 4
            hudFixEnabled = if (ready) isHudFixEnabled() else true
            resolutionLabel = if (ready) currentScaleShort() else "1× Wii"
            rateLabel = if (ready) currentRateShort() else "60 FPS"
            shaderLabel = if (ready) currentPostShaderLabel() else "No Shader"
            isCrtShader = activeShader.startsWith("CRT", ignoreCase = true) || activeShader.contains("scanline", ignoreCase = true)
        }
        col.addView(preview, LinearLayout.LayoutParams(-1, dp(156)).apply { bottomMargin = dp(12) })

        // Aspect Ratio selector card
        val arCard = sectionCard("Aspect Ratio & Framing")
        arCard.addView(chipGrid("aspect", aspectLabels, if (ready) selectedAspect() else 4, columns = 4) { idx ->
            if (!ready) return@chipGrid
            applyAspect(idx)
            NativeConfig.save(NativeConfig.LAYER_BASE)
            renderCurrentScreen(focusDefault = false)
        })
        col.addView(arCard, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(12) })

        // Shaders & CRT Filters card
        val shaderList = availablePostShaders()
        val selectedShaderIdx = shaderList.indexOfFirst { it.first == activeShader }.coerceAtLeast(0)
        val postCard = sectionCard("Post-Processing & CRT Shaders")
        postCard.addView(chipGrid("post_shader", shaderList.map { it.second }, selectedShaderIdx, columns = 4) { idx ->
            if (!ready) return@chipGrid
            StringSetting.GFX_ENHANCE_POST_SHADER.setString(NativeConfig.LAYER_BASE, shaderList[idx].first)
            NativeConfig.save(NativeConfig.LAYER_BASE)
            showStatusMessage(
                if (shaderList[idx].first.isEmpty()) "★ Post-processing shader turned off"
                else "★ Active shader: ${shaderList[idx].second}"
            )
            renderCurrentScreen(focusDefault = false)
        })
        postCard.addView(hintText("Star Glow adds a soft halo around highlights. Select Off for the original colors."))
        postCard.addView(actionRow("act_import_shader", "Import Custom Shader (.glsl)", "Copy any Dolphin-compatible .glsl shader file into Shaders/ and activate it") {
            shaderPicker.launch(arrayOf("*/*"))
        })
        col.addView(postCard, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(12) })

        // Resolution & Frame Rate row
        val resCard = sectionCard("Internal Render Resolution")
        resCard.addView(chipGrid("scale", scaleLabels, if (ready) IntSetting.GFX_EFB_SCALE.int.coerceIn(0, scaleLabels.lastIndex) else 1, columns = 4) { idx ->
            if (!ready) return@chipGrid
            IntSetting.GFX_EFB_SCALE.setInt(NativeConfig.LAYER_BASE, idx)
            NativeConfig.save(NativeConfig.LAYER_BASE)
            renderCurrentScreen(focusDefault = false)
        })
        resCard.addView(hintText("Higher scales render sharper geometry and increase GPU load. The Retroid preset uses 1×."))
        col.addView(resCard, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(12) })

        // Frame Rate / High-Refresh Motion Interpolation
        val hzCard = sectionCard("Frame Rate & High-Refresh Displays")
        val targetHz = KirbyDisplay.targetHz(this)
        val rateOptions = listOf(
            "Original 60 FPS (Locked Physics)",
            if (targetHz == null) "Motion Interpolation (90–120 Hz External)" else "Motion Interpolation · Up to $targetHz FPS"
        )
        hzCard.addView(chipGrid("fps", rateOptions, if (KirbyDisplay.enabled(this)) 1 else 0, columns = 2) { idx ->
            prefs.edit().putBoolean("motion-interpolation", idx == 1).apply()
            renderCurrentScreen(focusDefault = false)
        })
        hzCard.addView(hintText("Active display: ${KirbyDisplay.actualHz(this)} Hz. Motion interpolation unlocks 90–120 FPS output without speeding up Kirby's 60 Hz physics."))
        col.addView(hzCard, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(12) })

        // Display toggles
        val toggles = sectionCard("Display Enhancements")
        toggles.addView(toggleRow(
            tagId = "tog_hudfix",
            title = "Ultrawide UI Aspect Correction",
            subtitle = "Keeps HUD, dialogue boxes & menus unstretched in a 16:9 safe zone on 21:9 / 32:9",
            checked = ready && isHudFixEnabled()
        ) { value ->
            NativeConfig.setBoolean(NativeConfig.LAYER_BASE, "Dolphin", "Core", "KirbyHudAspectFix", value)
            NativeConfig.save(NativeConfig.LAYER_BASE)
            renderCurrentScreen(focusDefault = false)
        })
        toggles.addView(toggleRow(
            tagId = "tog_fps",
            title = "Show FPS Counter",
            subtitle = "Display live frame rate in the corner during gameplay",
            checked = ready && BooleanSetting.GFX_SHOW_FPS.boolean
        ) { value ->
            BooleanSetting.GFX_SHOW_FPS.setBoolean(NativeConfig.LAYER_BASE, value)
            NativeConfig.save(NativeConfig.LAYER_BASE)
            renderCurrentScreen(focusDefault = false)
        })
        toggles.addView(toggleRow(
            tagId = "tog_vsync",
            title = "V-Sync",
            subtitle = "Synchronize swapchain presentation with display refresh (adds slight latency)",
            checked = ready && BooleanSetting.GFX_VSYNC.boolean
        ) { value ->
            BooleanSetting.GFX_VSYNC.setBoolean(NativeConfig.LAYER_BASE, value)
            NativeConfig.save(NativeConfig.LAYER_BASE)
            renderCurrentScreen(focusDefault = false)
        })
        toggles.addView(toggleRow(
            tagId = "tog_crop",
            title = "Crop Overscan",
            subtitle = "Trim Wii edge overscan pixels",
            checked = ready && BooleanSetting.GFX_CROP_TO_ASPECT_RATIO.boolean
        ) { value ->
            BooleanSetting.GFX_CROP_TO_ASPECT_RATIO.setBoolean(NativeConfig.LAYER_BASE, value)
            NativeConfig.save(NativeConfig.LAYER_BASE)
            renderCurrentScreen(focusDefault = false)
        })
        col.addView(toggles, LinearLayout.LayoutParams(-1, -2))

        return col
    }

    // -------------------------------------------------------------------------
    // SCREEN 3: GRAPHICS & PERFORMANCE
    // -------------------------------------------------------------------------
    private fun buildGraphicsScreen(): View {
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }

        // One-tap Optimal Smoothness Preset Banner
        val presetBtn = LinearLayout(this).apply {
            tag = "btn_optimal_preset"
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            isFocusable = true
            isClickable = true
            background = KirbyDrawables.heroButton(this@KirbyActivity, 18f)
            setPadding(dp(18), dp(14), dp(18), dp(14))
            setOnClickListener {
                if (!ready) return@setOnClickListener
                applyOptimalRetroidPreset(showNotice = true)
                renderCurrentScreen(focusDefault = false)
            }
            attachFocusScale(this, 1.02f)
        }
        val presetText = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        presetText.addView(TextView(this).apply {
            text = "★  Apply Optimal Smoothness Preset (Retroid Pocket Classic)"
            textSize = 15f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.WHITE)
        })
        presetText.addView(TextView(this).apply {
            text = "Vulkan · 1× Wii · Async Shaders + Precompile · Hybrid Native+JIT · Zero-stutter EFB"
            textSize = 12f
            setTextColor(0xEEFFF5FA.toInt())
        })
        presetBtn.addView(presetText, LinearLayout.LayoutParams(0, -2, 1f))
        col.addView(presetBtn, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(12) })

        // Video Backend + Execution Engine
        val coreCard = sectionCard("Renderer & Execution Engine")
        val isVulkan = !ready || StringSetting.MAIN_GFX_BACKEND.string.equals("Vulkan", ignoreCase = true)
        coreCard.addView(subLabel("Video Backend"))
        coreCard.addView(chipGrid("backend", listOf("Vulkan (Recommended)", "OpenGL"), if (isVulkan) 0 else 1, columns = 2) { idx ->
            if (!ready) return@chipGrid
            StringSetting.MAIN_GFX_BACKEND.setString(NativeConfig.LAYER_BASE, if (idx == 0) "Vulkan" else "OGL")
            NativeConfig.save(NativeConfig.LAYER_BASE)
            renderCurrentScreen(focusDefault = false)
        })
        coreCard.addView(subLabel("Execution Engine"))
        coreCard.addView(chipGrid("engine", engineLabels, if (ready) selectedEngineUiIndex() else 0, columns = 3) { idx ->
            if (!ready) return@chipGrid
            when (idx) {
                0 -> { // Native Kirby Engine (~3.3 MB HAL game code native ARM64 + fast SDK JIT — 60 FPS)
                    NativeConfig.setBoolean(NativeConfig.LAYER_BASE, "Dolphin", "Core", "StaticRecompModule", true)
                    NativeConfig.setBoolean(NativeConfig.LAYER_BASE, "Dolphin", "Core", "KirbyHybrid", true)
                }
                1 -> { // Full Native ARM64 (Game + Wii SDK/NW4R)
                    NativeConfig.setBoolean(NativeConfig.LAYER_BASE, "Dolphin", "Core", "StaticRecompModule", true)
                    NativeConfig.setBoolean(NativeConfig.LAYER_BASE, "Dolphin", "Core", "KirbyHybrid", false)
                }
                2 -> { // Pure Dolphin JIT
                    NativeConfig.setBoolean(NativeConfig.LAYER_BASE, "Dolphin", "Core", "StaticRecompModule", false)
                    NativeConfig.setBoolean(NativeConfig.LAYER_BASE, "Dolphin", "Core", "KirbyHybrid", false)
                }
            }
            NativeConfig.save(NativeConfig.LAYER_BASE)
            renderCurrentScreen(focusDefault = false)
        })
        col.addView(coreCard, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(12) })

        // Audio Smoothness (Anti-Glitch on Slowdown)
        val audioCard = sectionCard("Audio Smoothness & Anti-Glitch")
        val isCubeb = !ready || NativeConfig.getString(NativeConfig.LAYER_BASE, "Dolphin", "DSP", "Backend", "Cubeb").equals("Cubeb", ignoreCase = true)
        audioCard.addView(subLabel("Audio Backend"))
        audioCard.addView(chipGrid("audio_backend", listOf("Cubeb · AAudio (Recommended)", "OpenSLES (Legacy)"), if (isCubeb) 0 else 1, columns = 2) { idx ->
            if (!ready) return@chipGrid
            NativeConfig.setString(NativeConfig.LAYER_BASE, "Dolphin", "DSP", "Backend", if (idx == 0) "Cubeb" else "OpenSLES")
            NativeConfig.save(NativeConfig.LAYER_BASE)
            renderCurrentScreen(focusDefault = false)
        })
        val curAudioBuf = if (ready) NativeConfig.getInt(NativeConfig.LAYER_BASE, "Dolphin", "Core", "AudioBufferSize", 140) else 140
        val curAudioBufIdx = audioBufferValues.indexOfFirst { it.first == curAudioBuf }.let { if (it < 0) 1 else it }
        audioCard.addView(subLabel("Audio Cushion Buffer"))
        audioCard.addView(chipGrid("audio_buf", audioBufferValues.map { it.second }, curAudioBufIdx, columns = 3) { idx ->
            if (!ready) return@chipGrid
            NativeConfig.setInt(NativeConfig.LAYER_BASE, "Dolphin", "Core", "AudioBufferSize", audioBufferValues[idx].first)
            NativeConfig.save(NativeConfig.LAYER_BASE)
            renderCurrentScreen(focusDefault = false)
        })
        audioCard.addView(toggleRow(
            tagId = "tog_audio_pitch",
            title = "Pitch-Preserving Audio Stretch",
            subtitle = "Prevents pitch warble and audio glitches during brief frame drops",
            checked = !ready || NativeConfig.getBoolean(NativeConfig.LAYER_BASE, "Dolphin", "Core", "AudioPreservePitch", true)
        ) { value ->
            NativeConfig.setBoolean(NativeConfig.LAYER_BASE, "Dolphin", "Core", "AudioPreservePitch", value)
            NativeConfig.save(NativeConfig.LAYER_BASE)
            renderCurrentScreen(focusDefault = false)
        })
        audioCard.addView(toggleRow(
            tagId = "tog_audio_gaps",
            title = "Smooth Underrun Crossfade",
            subtitle = "Gently fades audio gaps instead of hard clicks or repeating buzz",
            checked = !ready || NativeConfig.getBoolean(NativeConfig.LAYER_BASE, "Dolphin", "Core", "AudioFillGaps", true)
        ) { value ->
            NativeConfig.setBoolean(NativeConfig.LAYER_BASE, "Dolphin", "Core", "AudioFillGaps", value)
            NativeConfig.save(NativeConfig.LAYER_BASE)
            renderCurrentScreen(focusDefault = false)
        })
        col.addView(audioCard, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(12) })

        // Shader Compilation & Anti-Stutter
        val shaderCard = sectionCard("Shader Compilation & Stutter Prevention")
        val curShaderVal = if (ready) IntSetting.GFX_SHADER_COMPILATION_MODE.int else 3
        val curShaderIdx = shaderModes.indexOfFirst { it.first == curShaderVal }.coerceAtLeast(0)
        shaderCard.addView(chipGrid("shader_mode", shaderModes.map { it.second }, curShaderIdx, columns = 2) { idx ->
            if (!ready) return@chipGrid
            IntSetting.GFX_SHADER_COMPILATION_MODE.setInt(NativeConfig.LAYER_BASE, shaderModes[idx].first)
            NativeConfig.save(NativeConfig.LAYER_BASE)
            renderCurrentScreen(focusDefault = false)
        })
        shaderCard.addView(hintText("Async Skip boots in ~4s with zero shader stutter. Exclusive Ubershaders are too heavy for Snapdragon G1 Gen 2."))
        shaderCard.addView(toggleRow(
            tagId = "tog_precompile",
            title = "Pre-compile Shaders Before Starting",
            subtitle = "Compiles cached shaders on launch so gameplay stays stutter-free",
            checked = ready && BooleanSetting.GFX_WAIT_FOR_SHADERS_BEFORE_STARTING.boolean
        ) { value ->
            BooleanSetting.GFX_WAIT_FOR_SHADERS_BEFORE_STARTING.setBoolean(NativeConfig.LAYER_BASE, value)
            NativeConfig.save(NativeConfig.LAYER_BASE)
            renderCurrentScreen(focusDefault = false)
        })
        shaderCard.addView(toggleRow(
            tagId = "tog_mt",
            title = "Backend Multithreading",
            subtitle = "Run Vulkan command submission on a dedicated thread",
            checked = ready && BooleanSetting.GFX_BACKEND_MULTITHREADING.boolean
        ) { value ->
            BooleanSetting.GFX_BACKEND_MULTITHREADING.setBoolean(NativeConfig.LAYER_BASE, value)
            NativeConfig.save(NativeConfig.LAYER_BASE)
            renderCurrentScreen(focusDefault = false)
        })
        shaderCard.addView(toggleRow(
            tagId = "tog_skip_efb",
            title = "Skip EFB Access from CPU",
            subtitle = "Prevents synchronous GPU-to-CPU pipeline flushes during gameplay",
            checked = ready && !BooleanSetting.GFX_HACK_EFB_ACCESS_ENABLE.boolean
        ) { value ->
            BooleanSetting.GFX_HACK_EFB_ACCESS_ENABLE.setBoolean(NativeConfig.LAYER_BASE, !value)
            NativeConfig.save(NativeConfig.LAYER_BASE)
            renderCurrentScreen(focusDefault = false)
        })
        shaderCard.addView(toggleRow(
            tagId = "tog_skip_fmt",
            title = "Ignore Format Changes",
            subtitle = "Avoids redundant EFB texture recreations across areas",
            checked = ready && !BooleanSetting.GFX_HACK_EFB_EMULATE_FORMAT_CHANGES.boolean
        ) { value ->
            BooleanSetting.GFX_HACK_EFB_EMULATE_FORMAT_CHANGES.setBoolean(NativeConfig.LAYER_BASE, !value)
            NativeConfig.save(NativeConfig.LAYER_BASE)
            renderCurrentScreen(focusDefault = false)
        })
        shaderCard.addView(toggleRow(
            tagId = "tog_defer_efb",
            title = "Defer EFB Copies to RAM",
            subtitle = "Defers EFB copy flushes until actually read by the Wii CPU",
            checked = ready && BooleanSetting.GFX_HACK_DEFER_EFB_COPIES.boolean
        ) { value ->
            BooleanSetting.GFX_HACK_DEFER_EFB_COPIES.setBoolean(NativeConfig.LAYER_BASE, value)
            NativeConfig.save(NativeConfig.LAYER_BASE)
            renderCurrentScreen(focusDefault = false)
        })
        col.addView(shaderCard, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(12) })

        // Visual Quality (MSAA / Aniso / Scaled EFB)
        val qualCard = sectionCard("Image Quality")
        val curMsaa = if (ready) IntSetting.GFX_MSAA.int else 1
        val curMsaaIdx = msaaValues.indexOfFirst { it.first == curMsaa }.coerceAtLeast(0)
        qualCard.addView(subLabel("Anti-Aliasing"))
        qualCard.addView(chipGrid("msaa", msaaValues.map { it.second }, curMsaaIdx, columns = 3) { idx ->
            if (!ready) return@chipGrid
            IntSetting.GFX_MSAA.setInt(NativeConfig.LAYER_BASE, msaaValues[idx].first)
            NativeConfig.save(NativeConfig.LAYER_BASE)
            renderCurrentScreen(focusDefault = false)
        })
        val curAniso = if (ready) IntSetting.GFX_ENHANCE_MAX_ANISOTROPY.int else -1
        val curAnisoIdx = anisoValues.indexOfFirst { it.first == curAniso }.coerceAtLeast(0)
        qualCard.addView(subLabel("Anisotropic Filtering"))
        qualCard.addView(chipGrid("aniso", anisoValues.map { it.second }, curAnisoIdx, columns = 6) { idx ->
            if (!ready) return@chipGrid
            IntSetting.GFX_ENHANCE_MAX_ANISOTROPY.setInt(NativeConfig.LAYER_BASE, anisoValues[idx].first)
            NativeConfig.save(NativeConfig.LAYER_BASE)
            renderCurrentScreen(focusDefault = false)
        })
        qualCard.addView(toggleRow(
            tagId = "tog_scaled_efb",
            title = "Scaled EFB Copy",
            subtitle = "Render post-effects at internal resolution for sharper visuals",
            checked = ready && BooleanSetting.GFX_HACK_COPY_EFB_SCALED.boolean
        ) { value ->
            BooleanSetting.GFX_HACK_COPY_EFB_SCALED.setBoolean(NativeConfig.LAYER_BASE, value)
            NativeConfig.save(NativeConfig.LAYER_BASE)
            renderCurrentScreen(focusDefault = false)
        })
        col.addView(qualCard, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(12) })

        // Deep-links into Dolphin core screens
        val deepCard = sectionCard("More Graphics & Audio Menus")
        deepCard.addView(actionRow("link_gfx", "Full Graphics Settings", "Open all Dolphin enhancements, hacks & post-processing") {
            SettingsActivity.launch(this, MenuTag.GRAPHICS)
        })
        deepCard.addView(actionRow("link_drivers", "Custom GPU Drivers", "Install or switch Turnip / Adreno Vulkan drivers") {
            SettingsActivity.launch(this, MenuTag.GPU_DRIVERS)
        })
        deepCard.addView(actionRow("link_audio", "Audio Settings", "Configure audio backend, latency & volume") {
            SettingsActivity.launch(this, MenuTag.CONFIG_AUDIO)
        })
        col.addView(deepCard, LinearLayout.LayoutParams(-1, -2))

        return col
    }

    // -------------------------------------------------------------------------
    // SCREEN 4: CONTROLS & DISC
    // -------------------------------------------------------------------------
    private fun buildControlsScreen(): View {
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }

        // Retroid Sideways-Corrected Control Guide
        val mapCard = sectionCard("Retroid Pocket Classic Controls (Upright Sideways Wii)")
        val bindings = listOf(
            "D-Pad" to "Move Kirby (Corrected)",
            "A" to "Jump / Float (Wii 2)",
            "B" to "Inhale / Copy Ability (Wii 1)",
            "X" to "Guard (Wii B)",
            "R2" to "Shake · Hold B + R2 = Super Inhale",
            "Start" to "Pause (+)",
            "Select" to "Drop Copy Ability (-)",
            "Back" to "In-Game Menu & Save States"
        )
        for (i in bindings.indices step 2) {
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            row.addView(bindingPill(bindings[i].first, bindings[i].second), LinearLayout.LayoutParams(0, -2, 1f).apply {
                marginEnd = dp(6)
                bottomMargin = dp(8)
            })
            if (i + 1 < bindings.size) {
                row.addView(bindingPill(bindings[i + 1].first, bindings[i + 1].second), LinearLayout.LayoutParams(0, -2, 1f).apply {
                    marginStart = dp(6)
                    bottomMargin = dp(8)
                })
            }
            mapCard.addView(row)
        }
        col.addView(mapCard, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(12) })

        // Controller options
        val ctrlCard = sectionCard("Controller Options")
        ctrlCard.addView(toggleRow(
            tagId = "tog_overlay",
            title = "On-Screen Touch Overlay",
            subtitle = "Show virtual Wii buttons on screen (recommended OFF on Retroid)",
            checked = ready && BooleanSetting.MAIN_SHOW_INPUT_OVERLAY.boolean
        ) { value ->
            BooleanSetting.MAIN_SHOW_INPUT_OVERLAY.setBoolean(NativeConfig.LAYER_BASE, value)
            NativeConfig.save(NativeConfig.LAYER_BASE)
            renderCurrentScreen(focusDefault = false)
        })
        ctrlCard.addView(actionRow("act_remap", "Remap Wii Remote 1", "Customize button bindings, motion & shake mapping") {
            SettingsActivity.launch(this, MenuTag.WIIMOTE_1)
        })
        ctrlCard.addView(actionRow("act_reset_ctrl", "Re-apply Retroid Sideways Profile", "Restore verified upright D-Pad & R2 Shake bindings") {
            if (!ready) return@actionRow
            prefs.edit().putBoolean("sideways-controller-configured", false).apply()
            installControllerDefaults()
            showStatusMessage("★ Restored Retroid Pocket Classic sideways controller profile")
        })
        col.addView(ctrlCard, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(12) })

        // Disc Image Management
        val discCard = sectionCard("Wii Disc Image")
        discCard.addView(TextView(this).apply {
            text = if (prefs.contains("uri")) "Active disc: ${currentDiscFileName()}  (SUKE01 · Rev 0 ✓)"
                   else "No disc selected yet. Choose your US Kirby's Return to Dream Land RVZ/ISO/WBFS."
            textSize = 13f
            setTextColor(KirbyColors.TEXT_SUB)
            setPadding(0, 0, 0, dp(10))
        })
        discCard.addView(actionRow("act_disc", "Choose Another Disc Image", "Pick a different RVZ, ISO, or WBFS copy of SUKE01") {
            chooseDisc()
        })
        col.addView(discCard, LinearLayout.LayoutParams(-1, -2))

        return col
    }

    // -------------------------------------------------------------------------
    // UI COMPONENT BUILDERS
    // -------------------------------------------------------------------------
    private fun sectionCard(title: String): LinearLayout {
        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = KirbyDrawables.roundedCard(this@KirbyActivity, KirbyColors.SURFACE, KirbyColors.STROKE_SUBTLE, 18f, 1.2f)
            setPadding(dp(16), dp(14), dp(16), dp(14))
            addView(TextView(this@KirbyActivity).apply {
                text = title
                textSize = 15.5f
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(KirbyColors.GOLD)
                setPadding(0, 0, 0, dp(10))
            })
        }
    }

    private fun subLabel(text: String): View = TextView(this).apply {
        this.text = text
        textSize = 12.5f
        typeface = Typeface.DEFAULT_BOLD
        setTextColor(KirbyColors.TEXT_SUB)
        setPadding(0, dp(4), 0, dp(6))
    }

    private fun hintText(text: String): View = TextView(this).apply {
        this.text = text
        textSize = 12f
        setTextColor(KirbyColors.TEXT_MUTED)
        setPadding(dp(2), dp(8), dp(2), dp(2))
    }

    private fun statusPill(label: String, bgColor: Int): View = TextView(this).apply {
        text = label
        textSize = 11.5f
        typeface = Typeface.DEFAULT_BOLD
        setTextColor(Color.WHITE)
        background = KirbyDrawables.badge(this@KirbyActivity, bgColor)
        setPadding(dp(10), dp(5), dp(10), dp(5))
        layoutParams = LinearLayout.LayoutParams(-2, -2).apply { marginEnd = dp(6) }
    }

    private fun menuCard(
        tagId: String,
        badge: String,
        badgeColor: Int,
        title: String,
        subtitle: String,
        onClick: () -> Unit
    ): View {
        val card = LinearLayout(this).apply {
            tag = tagId
            orientation = LinearLayout.VERTICAL
            isFocusable = true
            isClickable = true
            background = KirbyDrawables.focusableCard(this@KirbyActivity)
            setPadding(dp(14), dp(8), dp(14), dp(8))
            setOnClickListener { onClick() }
            attachFocusScale(this, 1.02f)
        }
        val topRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        topRow.addView(TextView(this).apply {
            text = badge
            textSize = 10f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.WHITE)
            background = KirbyDrawables.badge(this@KirbyActivity, badgeColor)
            setPadding(dp(8), dp(2), dp(8), dp(2))
        })
        topRow.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f))
        topRow.addView(TextView(this).apply {
            text = "›"
            textSize = 18f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(KirbyColors.GOLD)
        })
        card.addView(topRow, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(4) })
        card.addView(TextView(this).apply {
            text = title
            textSize = 15f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(KirbyColors.TEXT_MAIN)
        })
        card.addView(TextView(this).apply {
            text = subtitle
            textSize = 11.5f
            setTextColor(KirbyColors.TEXT_SUB)
            setPadding(0, dp(2), 0, 0)
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
        })
        return card
    }

    private fun chipGrid(
        prefix: String,
        labels: List<String>,
        selectedIndex: Int,
        columns: Int,
        onSelect: (Int) -> Unit
    ): View {
        val container = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        var i = 0
        while (i < labels.size) {
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            for (c in 0 until columns) {
                val idx = i + c
                if (idx < labels.size) {
                    val isSelected = idx == selectedIndex
                    val chip = TextView(this).apply {
                        tag = "${prefix}_$idx"
                        text = if (isSelected) "★ ${labels[idx]}" else labels[idx]
                        textSize = 13f
                        typeface = if (isSelected) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
                        setTextColor(if (isSelected) Color.WHITE else KirbyColors.TEXT_SUB)
                        gravity = Gravity.CENTER
                        isFocusable = true
                        isClickable = true
                        maxLines = 1
                        ellipsize = TextUtils.TruncateAt.END
                        background = KirbyDrawables.pillChip(this@KirbyActivity, isSelected)
                        setPadding(dp(10), dp(10), dp(10), dp(10))
                        setOnClickListener { onSelect(idx) }
                        attachFocusScale(this, 1.025f)
                    }
                    row.addView(chip, LinearLayout.LayoutParams(0, -2, 1f).apply {
                        if (c > 0) marginStart = dp(6)
                    })
                } else {
                    row.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f).apply {
                        if (c > 0) marginStart = dp(6)
                    })
                }
            }
            container.addView(row, LinearLayout.LayoutParams(-1, -2).apply {
                if (i + columns < labels.size) bottomMargin = dp(8)
            })
            i += columns
        }
        return container
    }

    private fun toggleRow(
        tagId: String,
        title: String,
        subtitle: String,
        checked: Boolean,
        onToggle: (Boolean) -> Unit
    ): View {
        val row = LinearLayout(this).apply {
            tag = tagId
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            isFocusable = true
            isClickable = true
            background = KirbyDrawables.focusableCard(this@KirbyActivity, 0x6610162B, KirbyColors.SURFACE_LIGHT, 0x26FFFFFF, KirbyColors.GOLD, 14f)
            setPadding(dp(14), dp(11), dp(14), dp(11))
            setOnClickListener {
                if (!ready) return@setOnClickListener
                onToggle(!checked)
            }
            attachFocusScale(this, 1.015f)
        }
        val textCol = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        textCol.addView(TextView(this).apply {
            text = title
            textSize = 14.5f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(KirbyColors.TEXT_MAIN)
        })
        textCol.addView(TextView(this).apply {
            text = subtitle
            textSize = 12f
            setTextColor(KirbyColors.TEXT_MUTED)
            setPadding(0, dp(2), 0, 0)
        })
        row.addView(textCol, LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = dp(12) })

        val pill = TextView(this).apply {
            text = if (checked) "ON" else "OFF"
            textSize = 12f
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
            background = GradientDrawable().apply {
                cornerRadius = dp(99).toFloat()
                setColor(if (checked) KirbyColors.PINK else 0xFF333D5E.toInt())
                setStroke(dp(1.2f), if (checked) KirbyColors.GOLD else 0x44FFFFFF)
            }
            setPadding(dp(14), dp(6), dp(14), dp(6))
        }
        row.addView(pill, LinearLayout.LayoutParams(dp(64), -2))

        val wrapper = FrameLayout(this)
        wrapper.addView(row, FrameLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) })
        return wrapper
    }

    private fun actionRow(tagId: String, title: String, subtitle: String, onClick: () -> Unit): View {
        val row = LinearLayout(this).apply {
            tag = tagId
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            isFocusable = true
            isClickable = true
            background = KirbyDrawables.focusableCard(this@KirbyActivity, 0x6610162B, KirbyColors.SURFACE_LIGHT, 0x26FFFFFF, KirbyColors.GOLD, 14f)
            setPadding(dp(14), dp(11), dp(14), dp(11))
            setOnClickListener { onClick() }
            attachFocusScale(this, 1.015f)
        }
        val textCol = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        textCol.addView(TextView(this).apply {
            text = title
            textSize = 14.5f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(KirbyColors.TEXT_MAIN)
        })
        textCol.addView(TextView(this).apply {
            text = subtitle
            textSize = 12f
            setTextColor(KirbyColors.TEXT_MUTED)
            setPadding(0, dp(2), 0, 0)
        })
        row.addView(textCol, LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = dp(10) })
        row.addView(TextView(this).apply {
            text = "›"
            textSize = 20f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(KirbyColors.GOLD)
        })
        val wrapper = FrameLayout(this)
        wrapper.addView(row, FrameLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) })
        return wrapper
    }

    private fun bindingPill(button: String, action: String): View {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = KirbyDrawables.roundedCard(this@KirbyActivity, 0x7710162B, 0x33FFFFFF, 12f, 1f)
            setPadding(dp(10), dp(8), dp(10), dp(8))
        }
        box.addView(TextView(this).apply {
            text = button
            textSize = 12f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            background = KirbyDrawables.badge(this@KirbyActivity, KirbyColors.PINK)
            setPadding(dp(10), dp(4), dp(10), dp(4))
        }, LinearLayout.LayoutParams(-2, -2).apply { marginEnd = dp(10) })
        box.addView(TextView(this).apply {
            text = action
            textSize = 12.5f
            setTextColor(KirbyColors.TEXT_SUB)
        }, LinearLayout.LayoutParams(0, -2, 1f))
        return box
    }

    private fun attachFocusScale(view: View, scale: Float = 1.02f) {
        view.setOnFocusChangeListener { v, hasFocus ->
            v.animate().scaleX(if (hasFocus) scale else 1f).scaleY(if (hasFocus) scale else 1f)
                .setDuration(110L).start()
        }
    }

    private fun showStatusMessage(msg: String?) {
        if (msg.isNullOrBlank()) {
            statusToastBar.visibility = View.GONE
        } else {
            statusToastBar.text = msg
            statusToastBar.visibility = View.VISIBLE
        }
    }

    // -------------------------------------------------------------------------
    // CONFIG & ENGINE HELPERS
    // -------------------------------------------------------------------------
    private fun isHudFixEnabled(): Boolean =
        NativeConfig.getBoolean(NativeConfig.LAYER_BASE, "Dolphin", "Core", "KirbyHudAspectFix", true)

    private fun selectedAspect(): Int {
        val mode = IntSetting.GFX_ASPECT_RATIO.int
        if (mode == 7) return 4
        if (mode in 0..3) return mode
        if (mode != 5 || !BooleanSetting.GFX_WIDESCREEN_HACK.boolean) return -1
        val base = NativeConfig.LAYER_BASE
        val width = NativeConfig.getInt(base, "GFX", "Settings", "CustomAspectRatioWidth", 1)
        val height = NativeConfig.getInt(base, "GFX", "Settings", "CustomAspectRatioHeight", 1)
        val index = customRatios.indexOfFirst { (w, h) -> width.toLong() * h == height.toLong() * w }
        return if (index < 0) -1 else 4 + index
    }

    private fun applyAspect(index: Int) {
        val base = NativeConfig.LAYER_BASE
        val ratio = customRatios.getOrNull(index - 4)
        if (ratio != null) {
            NativeConfig.setInt(base, "GFX", "Settings", "CustomAspectRatioWidth", ratio.first)
            NativeConfig.setInt(base, "GFX", "Settings", "CustomAspectRatioHeight", ratio.second)
        }
        // Kirby hard-letterboxes Wii 4:3 output, so keep Wii in 16:9 to avoid black bars
        // while Perspective zoom (framing.patch) and uniform ultrawide UI handle all ratios cleanly.
        BooleanSetting.SYSCONF_WIDESCREEN.setBoolean(base, true)
        BooleanSetting.GFX_WIDESCREEN_HACK.setBoolean(base, ratio != null && index != 4)
        IntSetting.GFX_ASPECT_RATIO.setInt(base, when {
            index == 4 -> 7 // Native panel camera with proportional Wii UI
            ratio != null -> 5
            else -> index
        })
    }

    private fun currentPostShaderId(): String = StringSetting.GFX_ENHANCE_POST_SHADER.string.trim()

    private fun currentPostShaderLabel(): String {
        val id = currentPostShaderId()
        if (id.isEmpty()) return "No Shader"
        return builtInShaders.firstOrNull { it.first == id }?.second ?: id.replace('_', ' ')
    }

    private fun availablePostShaders(): List<Pair<String, String>> {
        val list = builtInShaders.toMutableList()
        val known = builtInShaders.map { it.first }.toHashSet()
        val root = DirectoryInitialization.getUserDirectoryPath(this)
        if (root != null) {
            val dir = File(root, "Shaders")
            dir.listFiles()?.filter { it.isFile && it.name.endsWith(".glsl", ignoreCase = true) }
                ?.sortedBy { it.name.lowercase() }
                ?.forEach { file ->
                    val id = file.name.removeSuffix(".glsl")
                    if (known.add(id)) {
                        list.add(id to id.replace('_', ' '))
                    }
                }
        }
        val active = currentPostShaderId()
        if (active.isNotEmpty() && known.add(active)) {
            list.add(active to active.replace('_', ' '))
        }
        return list
    }

    private fun syncBundledShaders() {
        val root = DirectoryInitialization.getUserDirectoryPath(this) ?: return
        val dir = File(root, "Shaders")
        dir.mkdirs()
        runCatching {
            val bundled = assets.list("kirby_shaders") ?: return
            for (name in bundled) {
                if (!name.endsWith(".glsl")) continue
                val target = File(dir, name)
                val bytes = assets.open("kirby_shaders/$name").use { it.readBytes() }
                if (!target.exists() || target.length() != bytes.size.toLong()) {
                    target.writeBytes(bytes)
                }
            }
        }
    }

    private fun importCustomShader(uri: Uri) {
        if (!ready) return
        val root = DirectoryInitialization.getUserDirectoryPath(this) ?: return
        runCatching {
            val rawName = Uri.decode(uri.toString()).substringAfterLast('/').substringAfterLast(':')
            val baseName = rawName.removeSuffix(".glsl").replace(Regex("[^A-Za-z0-9._-]"), "_")
                .ifBlank { "Custom_Shader" }
            val dir = File(root, "Shaders").apply { mkdirs() }
            val target = File(dir, "$baseName.glsl")
            val bytes = contentResolver.openInputStream(uri)?.use { it.readBytes() }
                ?: error("Could not read shader file")
            require(bytes.isNotEmpty() && bytes.size < 512 * 1024) { "Invalid shader file size" }
            target.writeBytes(bytes)
            StringSetting.GFX_ENHANCE_POST_SHADER.setString(NativeConfig.LAYER_BASE, baseName)
            NativeConfig.save(NativeConfig.LAYER_BASE)
            showStatusMessage("★ Imported & activated custom shader: $baseName")
            renderCurrentScreen(focusDefault = false)
        }.onFailure { err ->
            showStatusMessage("Could not import shader: ${err.message}")
        }
    }

    private fun selectedEngineUiIndex(): Int {
        val base = NativeConfig.LAYER_BASE
        if (!NativeConfig.getBoolean(base, "Dolphin", "Core", "StaticRecompModule", true)) return 2
        return if (NativeConfig.getBoolean(base, "Dolphin", "Core", "KirbyHybrid", true)) 0 else 1
    }

    private fun currentBackendLabel(): String =
        if (StringSetting.MAIN_GFX_BACKEND.string.equals("OGL", ignoreCase = true)) "OpenGL" else "Vulkan"

    private fun currentScaleShort(): String {
        val s = IntSetting.GFX_EFB_SCALE.int
        return if (s == 0) "Auto" else "${s}× Wii"
    }

    private fun currentRateShort(): String {
        if (!KirbyDisplay.enabled(this)) return "60 FPS"
        val target = KirbyDisplay.targetHz(this)
        return if (target == null) "60 Hz Panel" else "${target} Hz Interp"
    }

    private fun currentShaderShort(): String = when (IntSetting.GFX_SHADER_COMPILATION_MODE.int) {
        3 -> "Async Shaders"
        2 -> "Hybrid Uber"
        1 -> "Excl Uber"
        else -> "Sync Shaders"
    }

    private fun currentEngineShort(): String = when (selectedEngineUiIndex()) {
        0 -> "Native Kirby Engine"
        1 -> "Full Native (All)"
        else -> "Dolphin JIT"
    }

    private fun currentDiscFileName(): String {
        val raw = prefs.getString("uri", null) ?: return "Not selected"
        val decoded = Uri.decode(raw)
        return decoded.substringAfterLast('/').substringAfterLast(':')
    }

    private fun applyOptimalRetroidPreset(showNotice: Boolean) {
        val base = NativeConfig.LAYER_BASE
        // Execution & core timing
        NativeConfig.setBoolean(base, "Dolphin", "Core", "StaticRecompModule", true)
        NativeConfig.setBoolean(base, "Dolphin", "Core", "KirbyHybrid", true)
        NativeConfig.setBoolean(base, "Dolphin", "Core", "KirbyHudAspectFix", true)
        NativeConfig.setBoolean(base, "Dolphin", "Core", "CPUThread", true)
        NativeConfig.setBoolean(base, "Dolphin", "Core", "SyncOnSkipIdle", true)
        // Smaller JIT blocks reduce first-use compilation during Super Abilities.
        NativeConfig.setBoolean(base, "Dolphin", "Core", "JITFollowBranch", false)
        NativeConfig.setBoolean(base, "Dolphin", "Core", "OverclockEnable", true)
        NativeConfig.setFloat(base, "Dolphin", "Core", "Overclock", 1.5f)
        // Audio smoothness (Cubeb AAudio + 140ms cushion + pitch-preserving stretch)
        NativeConfig.setString(base, "Dolphin", "DSP", "Backend", "Cubeb")
        NativeConfig.setBoolean(base, "Dolphin", "DSP", "DSPThread", true)
        NativeConfig.setInt(base, "Dolphin", "Core", "AudioBufferSize", 140)
        NativeConfig.setInt(base, "Dolphin", "Core", "AudioLatency", 20)
        NativeConfig.setBoolean(base, "Dolphin", "Core", "AudioPreservePitch", true)
        NativeConfig.setBoolean(base, "Dolphin", "Core", "AudioFillGaps", true)
        StringSetting.MAIN_GFX_BACKEND.setString(base, "Vulkan")
        // Display framing & resolution
        IntSetting.GFX_EFB_SCALE.setInt(base, 1)
        IntSetting.GFX_MSAA.setInt(base, 1)
        applyAspect(4) // Retroid Classic 1240x1080
        // Anti-stutter shader & EFB/XFB settings
        IntSetting.GFX_SHADER_COMPILATION_MODE.setInt(base, 3) // Async Skip Drawing
        BooleanSetting.GFX_WAIT_FOR_SHADERS_BEFORE_STARTING.setBoolean(base, true)
        NativeConfig.setBoolean(base, "GFX", "Settings", "ShaderCache", true)
        BooleanSetting.GFX_BACKEND_MULTITHREADING.setBoolean(base, true)
        BooleanSetting.GFX_FAST_DEPTH_CALC.setBoolean(base, true)
        BooleanSetting.GFX_ENABLE_GPU_TEXTURE_DECODING.setBoolean(base, false)
        NativeConfig.setBoolean(base, "GFX", "Settings", "LogRenderTimeToFile", false)
        BooleanSetting.GFX_HACK_DEFER_EFB_COPIES.setBoolean(base, true)
        BooleanSetting.GFX_HACK_SKIP_DUPLICATE_XFBS.setBoolean(base, true)
        BooleanSetting.GFX_HACK_EFB_ACCESS_ENABLE.setBoolean(base, false)
        BooleanSetting.GFX_HACK_EFB_EMULATE_FORMAT_CHANGES.setBoolean(base, false)
        BooleanSetting.GFX_HACK_IMMEDIATE_XFB.setBoolean(base, false)
        BooleanSetting.GFX_HACK_COPY_EFB_SCALED.setBoolean(base, true)
        BooleanSetting.GFX_VSYNC.setBoolean(base, false)
        NativeConfig.save(base)
        if (showNotice) {
            showStatusMessage("★ Applied Retroid Optimal Smoothness Preset (Vulkan · Async Shaders · Hybrid Native+JIT)")
            Toast.makeText(this, "Optimal Retroid preset applied", Toast.LENGTH_SHORT).show()
        }
    }

    private fun launchOrPickDisc() {
        val saved = prefs.getString("uri", null)
        if (saved == null) chooseDisc() else openGame(Uri.parse(saved), false)
    }

    private fun chooseDisc() = picker.launch(arrayOf("*/*"))

    private fun openGame(uri: Uri, remember: Boolean) {
        if (!ready || busy) return
        busy = true
        showStatusMessage("★ Opening Kirby's Return to Dream Land…")
        lifecycleScope.launch {
            val result = runCatching {
                withContext(Dispatchers.IO) {
                    val game = GameFile.parse(uri.toString())
                    require(game?.getGameId() == "SUKE01" && game.getRevision() == 0) {
                        "Choose the US Wii release, revision 0 (SUKE01)."
                    }
                    installControllerDefaults()
                    if (remember) {
                        contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
                        val old = prefs.getString("uri", null)
                        prefs.edit().putString("uri", uri.toString()).apply()
                        if (old != null && old != uri.toString()) {
                            runCatching {
                                contentResolver.releasePersistableUriPermission(
                                    Uri.parse(old),
                                    Intent.FLAG_GRANT_READ_URI_PERMISSION
                                )
                            }
                        }
                    }
                }
            }
            busy = false
            if (result.isSuccess) {
                showStatusMessage(null)
                KirbyDisplay.setRate(0)
                EmulationActivity.launch(this@KirbyActivity, uri.toString(), false)
            } else {
                showStatusMessage(result.exceptionOrNull()?.message ?: "Could not open this disc.")
                renderCurrentScreen(focusDefault = false)
            }
        }
    }

    private fun installControllerDefaults() {
        if (prefs.getBoolean("sideways-controller-configured", false)) return
        val retroid = Build.MODEL.equals("Retroid Pocket Classic", ignoreCase = true)
        val root = checkNotNull(DirectoryInitialization.getUserDirectoryPath(this))
        val controller = EmulatedController.getWiimote(0)
        val file = File(root, "Config/Profiles/Wiimote/Kirby-Sideways.ini")
        file.parentFile?.mkdirs()
        val mappings = assets.open("RPClassic-Sideways.ini").bufferedReader().use { it.readText() }
        val device = if (retroid) {
            ControllerInterface.getAllDeviceStrings().firstOrNull { it.endsWith("/Retroid Pocket Controller") }
                ?: "Android/1/Retroid Pocket Controller"
        } else {
            controller.getDefaultDevice()
        }
        file.writeText(mappings.lineSequence().joinToString("\n") { line ->
            if (line.startsWith("Device = ")) "Device = $device" else line
        })
        controller.loadProfile(file.absolutePath)
        MappingCommon.save()
        if (retroid) BooleanSetting.MAIN_SHOW_INPUT_OVERLAY.setBoolean(NativeConfig.LAYER_BASE, false)
        NativeConfig.save(NativeConfig.LAYER_BASE)
        prefs.edit().putBoolean("sideways-controller-configured", true).apply()
    }
}
