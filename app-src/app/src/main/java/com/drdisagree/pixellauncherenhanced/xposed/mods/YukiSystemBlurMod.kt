package com.drdisagree.pixellauncherenhanced.xposed.mods

import android.app.Activity
import android.content.Context
import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.RectF
import android.graphics.drawable.Drawable
import android.view.View
import android.view.ViewGroup
import androidx.core.graphics.ColorUtils
import com.drdisagree.pixellauncherenhanced.data.common.Constants.APP_DRAWER_BACKGROUND_OPACITY
import com.drdisagree.pixellauncherenhanced.data.common.Constants.RECENTS_BACKGROUND_OPACITY
import com.drdisagree.pixellauncherenhanced.data.glass.GlassStyle
import com.drdisagree.pixellauncherenhanced.xposed.core.LoadedPackage
import com.drdisagree.pixellauncherenhanced.xposed.core.ModPack
import com.drdisagree.pixellauncherenhanced.xposed.hook.findClass
import com.drdisagree.pixellauncherenhanced.xposed.hook.hookMethod
import com.drdisagree.pixellauncherenhanced.xposed.mods.toolkit.BlurPanel
import com.drdisagree.pixellauncherenhanced.xposed.mods.toolkit.BlurPanelDrawable
import com.drdisagree.pixellauncherenhanced.xposed.mods.toolkit.WallpaperGlass
import com.drdisagree.pixellauncherenhanced.xposed.prefs.XPrefs.Xprefs
import com.drdisagree.pixellauncherenhanced.xposed.reflection.callMethodSilently
import com.drdisagree.pixellauncherenhanced.xposed.reflection.getAnyFieldSilently
import com.drdisagree.pixellauncherenhanced.xposed.reflection.getExtraFieldSilently
import com.drdisagree.pixellauncherenhanced.xposed.reflection.getFieldSilently
import com.drdisagree.pixellauncherenhanced.xposed.reflection.setExtraField
import com.drdisagree.pixellauncherenhanced.xposed.reflection.setFieldSilently
import java.lang.ref.WeakReference
import java.util.Collections
import java.util.WeakHashMap
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Yuki's Addons live Pixel Launcher integration for Recents & App Drawer Blur / Frosted / Liquid
 * Glass. Reads persist.sys.yuki.glass.* lock-free via SystemProperties so tuning in PLEnhanced
 * takes effect instantaneously with no launcher restart required.
 */
class YukiSystemBlurMod(context: Context) : ModPack(context) {

    private var manualDrawerOpacity = -1
    private var manualRecentsOpacity = -1
    private var activeStateKind = STATE_NORMAL
    private var launcherActivityRef: WeakReference<Activity>? = null
    private val styledActionButtons: MutableSet<View> = Collections.newSetFromMap(WeakHashMap())
    private val pillRect = RectF()
    private val spGetInt by lazy {
        runCatching {
            Class.forName("android.os.SystemProperties")
                .getMethod("getInt", String::class.java, Int::class.javaPrimitiveType)
        }.getOrNull()
    }

    override fun updatePrefs(vararg key: String) {
        Xprefs.apply {
            manualDrawerOpacity = getSliderInt(APP_DRAWER_BACKGROUND_OPACITY, -1)
            manualRecentsOpacity = getSliderInt(RECENTS_BACKGROUND_OPACITY, -1)
        }
    }

    private fun sysInt(prop: String, def: Int): Int {
        return runCatching { (spGetInt?.invoke(null, prop, def) as? Int) ?: def }.getOrDefault(def)
    }

    private fun isEnabled(): Boolean = sysInt(PROP_ENABLED, 1) != 0

    private fun globalStyle(): Int = if (isEnabled()) sysInt(PROP_STYLE, MODE_LIQUID).coerceIn(0, 3) else MODE_OFF

    private fun resolveMode(overrideProp: String): Int {
        if (!isEnabled()) return MODE_OFF
        val ov = sysInt(overrideProp, -1)
        return if (ov in MODE_OFF..MODE_LIQUID) ov else globalStyle()
    }

    private fun intensityScale(): Float = sysInt(PROP_INTENSITY, 100).coerceIn(0, 200) / 100f

    private fun recentsMode(): Int = resolveMode(PROP_RECENTS_MODE)
    private fun drawerMode(): Int = resolveMode(PROP_DRAWER_MODE)

    private fun recentsRadiusPx(ctx: Context): Int {
        if (recentsMode() == MODE_OFF) return 0
        val dp = sysInt(PROP_RECENTS_RADIUS, 34).coerceIn(0, 120)
        return (dp * ctx.resources.displayMetrics.density * intensityScale()).roundToInt()
    }

    private fun drawerRadiusPx(ctx: Context): Int {
        if (drawerMode() == MODE_OFF) return 0
        val dp = sysInt(PROP_DRAWER_RADIUS, 34).coerceIn(0, 120)
        return (dp * ctx.resources.displayMetrics.density * intensityScale()).roundToInt()
    }

    private fun drawerOpacityAlpha(): Int {
        val pct = sysInt(PROP_DRAWER_OPACITY, 45).coerceIn(0, 100)
        return pct * 255 / 100
    }

    private fun recentsActionsGlass(): Boolean =
        isEnabled() && sysInt(PROP_RECENTS_ACTIONS, 1) != 0 &&
            (recentsMode() == MODE_FROSTED || recentsMode() == MODE_LIQUID)

    private fun isDarkTheme(ctx: Context): Boolean =
        (ctx.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
            Configuration.UI_MODE_NIGHT_YES

    private fun currentGlassStyle(): GlassStyle {
        val refr = sysInt(PROP_REFRACTION, 60).coerceIn(0, 100) / 100f
        val disp = sysInt(PROP_DISPERSION, 60).coerceIn(0, 100) / 100f
        val dep = sysInt(PROP_DEPTH, 100).coerceIn(20, 150) / 100f
        val vib = sysInt(PROP_VIBRANCY, 15).coerceIn(-50, 100) / 100f
        val rim = sysInt(PROP_RIM, 80).coerceIn(0, 100) / 100f
        return GlassStyle(
            refraction = refr,
            depth = dep,
            dispersion = disp,
            vibrancy = vib,
            rim = rim,
            shadow = 0.7f,
            outlineWidth = 1f,
            outlineOpacity = rim * 0.25f,
            outlineColor = Color.WHITE
        )
    }

    private fun slabMaterial(mode: Int, dark: Boolean): Int = when (mode) {
        MODE_LIQUID -> if (dark) MATERIAL_LIQUID_SLAB_DARK else MATERIAL_LIQUID_SLAB_LIGHT
        MODE_FROSTED -> if (dark) MATERIAL_COS_DARK_INACTIVE else MATERIAL_COS_LIGHT_INACTIVE
        MODE_BLUR -> MATERIAL_PLAIN_BLUR
        else -> MATERIAL_PLAIN_OPTOUT
    }

    override fun handleLoadPackage(loadedPackage: LoadedPackage) {
        // Track active launcher activity
        findClass("com.android.launcher3.Launcher", suppressError = true)
            .hookMethod("onResume")
            .suppressError()
            .runAfter { param ->
                (param.thisObject as? Activity)?.let { launcherActivityRef = WeakReference(it) }
            }

        // Track active state transitions (Normal / AllApps / Overview) cleanly
        findClass("com.android.launcher3.statemanager.StateManager", suppressError = true)
            .hookMethod("onStateTransitionStart", "goToState")
            .suppressError()
            .runBefore { param ->
                val state = param.args.firstOrNull() ?: return@runBefore
                val name = state.javaClass.simpleName
                activeStateKind = when {
                    name.contains("AllApps", ignoreCase = true) -> STATE_ALL_APPS
                    name.contains("Overview", ignoreCase = true) ||
                        name.contains("QuickSwitch", ignoreCase = true) ||
                        name.contains("Recents", ignoreCase = true) -> STATE_OVERVIEW
                    else -> STATE_NORMAL
                }
            }

        // Drive tunable blur radius for Recents & App Drawer inside BaseDepthController
        listOf(
            "com.android.quickstep.util.BaseDepthControllerImpl",
            "com.android.quickstep.util.BaseDepthController",
            "com.android.launcher3.statehandlers.DepthController"
        ).forEach { clsName ->
            findClass(clsName, suppressError = true)
                .hookMethod("applyDepthAndBlur")
                .suppressError()
                .runBefore { param ->
                    if (!isEnabled()) return@runBefore
                    val ctx = launcherActivityRef?.get() ?: mContext
                    val targetRadius = when (activeStateKind) {
                        STATE_ALL_APPS -> drawerRadiusPx(ctx)
                        STATE_OVERVIEW -> recentsRadiusPx(ctx)
                        else -> max(recentsRadiusPx(ctx), drawerRadiusPx(ctx))
                    }
                    // Save stock mMaxBlurRadius once so toggling back to default works cleanly
                    val origMax = param.thisObject.getExtraFieldSilently(KEY_ORIG_MAX_BLUR) as? Int
                        ?: (param.thisObject.getFieldSilently("mMaxBlurRadius") as? Int)?.also {
                            param.thisObject.setExtraField(KEY_ORIG_MAX_BLUR, it)
                        }
                    if (origMax != null) {
                        val effective = when (activeStateKind) {
                            STATE_ALL_APPS -> if (drawerMode() == MODE_OFF) 0 else targetRadius
                            STATE_OVERVIEW -> if (recentsMode() == MODE_OFF) 0 else targetRadius
                            else -> if (globalStyle() == MODE_OFF) 0 else targetRadius.coerceAtLeast(1)
                        }
                        param.thisObject.setFieldSilently("mMaxBlurRadius", effective)
                    }
                }
        }

        // Apply App Drawer glass veil opacity automatically when Yuki's Addons Drawer Glass is ON
        // (yields cleanly if the user explicitly tuned App Drawer Background Opacity in PLEnhanced).
        val allAppsStateClass = findClass("com.android.launcher3.uioverrides.states.AllAppsState", suppressError = true)
        val scrimColorsClass = findClass("com.android.launcher3.views.ScrimColors", suppressError = true)
        val allAppsContainerClass = findClass("com.android.launcher3.allapps.ActivityAllAppsContainerView", suppressError = true)

        allAppsStateClass
            .hookMethod("getWorkspaceScrimColor")
            .suppressError()
            .runAfter { param ->
                if (manualDrawerOpacity >= 0) return@runAfter
                val mode = drawerMode()
                if (mode == MODE_OFF) return@runAfter
                val alpha = drawerOpacityAlpha()
                if (param.result is Int) {
                    param.result = ColorUtils.setAlphaComponent(param.result as Int, alpha)
                } else if (scrimColorsClass != null && param.result != null) {
                    val bg = param.result.getFieldSilently("backgroundColor") as? Int ?: return@runAfter
                    val fg = param.result.getFieldSilently("foregroundColor") as? Int ?: Color.TRANSPARENT
                    runCatching {
                        val ctor = scrimColorsClass.getDeclaredConstructor(Int::class.javaPrimitiveType, Int::class.javaPrimitiveType)
                        ctor.isAccessible = true
                        param.result = ctor.newInstance(ColorUtils.setAlphaComponent(bg, alpha), fg)
                    }
                }
            }

        allAppsContainerClass
            .hookMethod("getScrimColor", "getBackgroundColor", "getBottomSheetBackgroundColor")
            .suppressError()
            .runAfter { param ->
                if (manualDrawerOpacity >= 0) return@runAfter
                if (drawerMode() == MODE_OFF) return@runAfter
                val color = param.result as? Int ?: return@runAfter
                param.result = ColorUtils.setAlphaComponent(color, drawerOpacityAlpha())
            }

        // Recents scrim opacity when Liquid/Frosted glass is active (if user didn't set manual opacity)
        listOf(
            "com.android.launcher3.uioverrides.states.OverviewState",
            "com.android.quickstep.fallback.RecentsState"
        ).forEach { clsName ->
            findClass(clsName, suppressError = true)
                .hookMethod("getWorkspaceScrimColor", "getScrimColor")
                .suppressError()
                .runAfter { param ->
                    if (manualRecentsOpacity >= 0) return@runAfter
                    val mode = recentsMode()
                    if (mode != MODE_LIQUID && mode != MODE_FROSTED) return@runAfter
                    val frostPct = sysInt(PROP_FROST, 50).coerceIn(0, 100) / 100f
                    val alpha = if (mode == MODE_LIQUID) {
                        ((0.16f + 0.24f * frostPct) * 255f).roundToInt().coerceIn(28, 128)
                    } else {
                        ((0.20f + 0.28f * frostPct) * 255f).roundToInt().coerceIn(36, 148)
                    }
                    if (param.result is Int) {
                        param.result = ColorUtils.setAlphaComponent(param.result as Int, alpha)
                    } else if (scrimColorsClass != null && param.result != null) {
                        val bg = param.result.getFieldSilently("backgroundColor") as? Int ?: return@runAfter
                        val fg = param.result.getFieldSilently("foregroundColor") as? Int ?: Color.TRANSPARENT
                        runCatching {
                            val ctor = scrimColorsClass.getDeclaredConstructor(Int::class.javaPrimitiveType, Int::class.javaPrimitiveType)
                            ctor.isAccessible = true
                            param.result = ctor.newInstance(ColorUtils.setAlphaComponent(bg, alpha), fg)
                        }
                    }
                }
        }

        // Apply PLEnhanced Liquid Glass / Frosted pills on Recents action bar buttons
        findClass("com.android.quickstep.views.OverviewActionsView", suppressError = true)
            .hookMethod("onFinishInflate", "updateDisabledFlags", "updateHiddenFlags")
            .suppressError()
            .runAfter { param ->
                val actionsView = param.thisObject as? ViewGroup ?: return@runAfter
                applyRecentsActionPillsGlass(actionsView)
            }
    }

    private fun applyRecentsActionPillsGlass(root: ViewGroup) {
        for (i in 0 until root.childCount) {
            val child = root.getChildAt(i)
            if (child is ViewGroup) {
                applyRecentsActionPillsGlass(child)
            } else if (child.isClickable && child.background != null) {
                installActionPillGlass(child)
            }
        }
    }

    private fun installActionPillGlass(button: View) {
        if (button in styledActionButtons) return
        val original = button.background ?: return
        if (original is BlurPanelDrawable) return
        styledActionButtons.add(button)

        val panel = BlurPanel(button)
        val glassDrawable = BlurPanelDrawable(original, onShown = { panel.refreshSoon() }) { canvas: Canvas ->
            if (!recentsActionsGlass() || button.width <= 0 || button.height <= 0) {
                original.alpha = 255
                return@BlurPanelDrawable
            }
            val mode = recentsMode()
            val liquid = mode == MODE_LIQUID
            val dark = isDarkTheme(button.context)
            val style = currentGlassStyle()
            val frostPct = sysInt(PROP_FROST, 50).coerceIn(0, 100) / 100f
            val tintBase = if (dark) 0xFF141820.toInt() else 0xFFF4F7FC.toInt()
            val tintAlpha = ((if (liquid) 0.16f else 0.24f) + 0.16f * frostPct)
                .coerceIn(0.08f, 0.55f)
            val tintColor = ColorUtils.setAlphaComponent(tintBase, (tintAlpha * 255).roundToInt())
            val radius = (18f * button.resources.displayMetrics.density * intensityScale()).coerceAtLeast(4f)

            original.alpha = 0
            pillRect.set(0f, 0f, button.width.toFloat(), button.height.toFloat())
            val corner = pillRect.height() / 2f

            if (WallpaperGlass.draw(
                    host = button,
                    canvas = canvas,
                    rect = pillRect,
                    corner = corner,
                    bottomCorner = corner,
                    blurRadius = radius,
                    tintColor = tintColor,
                    liquid = liquid,
                    style = style
                )
            ) return@BlurPanelDrawable

            panel.draw(
                canvas = canvas,
                rect = pillRect,
                cornerRadius = corner,
                blurRadius = radius,
                tintColor = tintColor,
                outline = style.takeUnless { liquid },
                material = slabMaterial(mode, dark)
            )
        }
        button.background = glassDrawable
    }

    companion object {
        private const val STATE_NORMAL = 0
        private const val STATE_ALL_APPS = 1
        private const val STATE_OVERVIEW = 2

        private const val MODE_OFF = 0
        private const val MODE_BLUR = 1
        private const val MODE_FROSTED = 2
        private const val MODE_LIQUID = 3

        private const val MATERIAL_PLAIN_OPTOUT = -1
        private const val MATERIAL_COS_DARK_INACTIVE = 1
        private const val MATERIAL_COS_LIGHT_INACTIVE = 3
        private const val MATERIAL_LIQUID_SLAB_DARK = 13
        private const val MATERIAL_LIQUID_SLAB_LIGHT = 14
        private const val MATERIAL_PLAIN_BLUR = 15

        private const val KEY_ORIG_MAX_BLUR = "yuki_orig_max_blur"

        private const val PROP_ENABLED = "persist.sys.yuki.glass.enabled"
        private const val PROP_STYLE = "persist.sys.yuki.glass.style"
        private const val PROP_INTENSITY = "persist.sys.yuki.glass.intensity"
        private const val PROP_REFRACTION = "persist.sys.yuki.glass.refraction"
        private const val PROP_DISPERSION = "persist.sys.yuki.glass.dispersion"
        private const val PROP_DEPTH = "persist.sys.yuki.glass.depth"
        private const val PROP_VIBRANCY = "persist.sys.yuki.glass.vibrancy"
        private const val PROP_RIM = "persist.sys.yuki.glass.rim"
        private const val PROP_FROST = "persist.sys.yuki.glass.frost"
        private const val PROP_RECENTS_MODE = "persist.sys.yuki.glass.recents_mode"
        private const val PROP_RECENTS_RADIUS = "persist.sys.yuki.glass.recents_radius"
        private const val PROP_RECENTS_ACTIONS = "persist.sys.yuki.glass.recents_actions"
        private const val PROP_DRAWER_MODE = "persist.sys.yuki.glass.drawer_mode"
        private const val PROP_DRAWER_RADIUS = "persist.sys.yuki.glass.drawer_radius"
        private const val PROP_DRAWER_OPACITY = "persist.sys.yuki.glass.drawer_opacity"
    }
}
