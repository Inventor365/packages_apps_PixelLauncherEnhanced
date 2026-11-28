package com.drdisagree.pixellauncherenhanced.ui.preferences

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.Build
import android.provider.Settings
import android.util.AttributeSet
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.core.graphics.ColorUtils
import androidx.preference.Preference
import androidx.preference.PreferenceViewHolder
import com.drdisagree.pixellauncherenhanced.R
import com.drdisagree.pixellauncherenhanced.data.glass.GlassShader
import com.drdisagree.pixellauncherenhanced.data.glass.GlassStyle
import com.drdisagree.pixellauncherenhanced.utils.MiscUtils.dpToPx
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Live interactive preview card inside Yuki's Addons rendering mini QS tiles and a notification
 * card with PLEnhanced's actual Liquid Glass / Frosted Blur / Standard Blur shaders.
 */
class YukiGlassPreviewPreference(context: Context, attrs: AttributeSet?) : Preference(context, attrs) {

    private var previewView: PreviewCanvasView? = null

    init {
        layoutResource = R.layout.preference_page_header
        isSelectable = false
    }

    override fun onBindViewHolder(holder: PreferenceViewHolder) {
        super.onBindViewHolder(holder)
        holder.isDividerAllowedAbove = false
        holder.isDividerAllowedBelow = false
        val container = holder.itemView as? FrameLayout ?: return
        val existing = container.getChildAt(0) as? PreviewCanvasView
        if (existing != null) {
            previewView = existing
            existing.refreshFromSettings()
            return
        }
        container.removeAllViews()
        val view = PreviewCanvasView(context).also { previewView = it }
        container.addView(
            view,
            FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dpToPx(176))
        )
    }

    fun refresh() {
        previewView?.refreshFromSettings()
    }

    private class PreviewCanvasView(context: Context) : View(context) {
        private var mode = 3
        private var intensity = 100
        private var refraction = 60
        private var dispersion = 60
        private var depth = 100
        private var vibrancy = 15
        private var rim = 80
        private var frost = 50

        private var backdropBitmap: Bitmap? = null
        private var blurredBitmap: Bitmap? = null
        private var lastBlurKey = -1

        private val clipPath = Path()
        private val cardRect = RectF()
        private val tile1Rect = RectF()
        private val tile2Rect = RectF()
        private val notifRect = RectF()
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = dpToPx(12).toFloat()
            isFakeBoldText = true
        }
        private val subTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = ColorUtils.setAlphaComponent(Color.WHITE, 200)
            textSize = dpToPx(10).toFloat()
        }
        private val badgePaint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val liquidShader: RuntimeShader? =
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                runCatching { RuntimeShader(GlassShader.LIQUID) }.getOrNull()
            } else null
        private val emptyMask by lazy {
            BitmapShader(
                Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888),
                Shader.TileMode.CLAMP,
                Shader.TileMode.CLAMP
            )
        }

        fun refreshFromSettings() {
            val cr = context.contentResolver
            val enabled = Settings.Secure.getInt(cr, "yuki_glass_enabled", 0) != 0
            mode = if (enabled) Settings.Secure.getInt(cr, "yuki_glass_style", 3).coerceIn(0, 3) else 0
            intensity = Settings.Secure.getInt(cr, "yuki_glass_intensity", 100).coerceIn(0, 200)
            refraction = Settings.Secure.getInt(cr, "yuki_glass_refraction", 60).coerceIn(0, 100)
            dispersion = Settings.Secure.getInt(cr, "yuki_glass_dispersion", 60).coerceIn(0, 100)
            depth = Settings.Secure.getInt(cr, "yuki_glass_depth", 100).coerceIn(20, 150)
            vibrancy = Settings.Secure.getInt(cr, "yuki_glass_vibrancy", 15).coerceIn(-50, 100)
            rim = Settings.Secure.getInt(cr, "yuki_glass_rim", 80).coerceIn(0, 100)
            frost = Settings.Secure.getInt(cr, "yuki_glass_frost", 50).coerceIn(0, 100)
            invalidate()
        }

        private fun ensureBackdrop(w: Int, h: Int) {
            if (w <= 0 || h <= 0) return
            if (backdropBitmap == null || backdropBitmap!!.width != w || backdropBitmap!!.height != h) {
                val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                val c = Canvas(bmp)
                val bg = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    shader = LinearGradient(
                        0f, 0f, w.toFloat(), h.toFloat(),
                        intArrayOf(0xFF1A237E.toInt(), 0xFF7B1FA2.toInt(), 0xFFFF6F00.toInt(), 0xFF00BFA5.toInt()),
                        floatArrayOf(0f, 0.35f, 0.72f, 1f),
                        Shader.TileMode.CLAMP
                    )
                }
                c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), bg)
                val orb = Paint(Paint.ANTI_ALIAS_FLAG)
                orb.shader = RadialGradient(w * 0.22f, h * 0.25f, w * 0.35f, 0xCCFFEB3B.toInt(), 0x00FFEB3B, Shader.TileMode.CLAMP)
                c.drawCircle(w * 0.22f, h * 0.25f, w * 0.35f, orb)
                orb.shader = RadialGradient(w * 0.78f, h * 0.75f, w * 0.4f, 0xCC00E5FF.toInt(), 0x0000E5FF, Shader.TileMode.CLAMP)
                c.drawCircle(w * 0.78f, h * 0.75f, w * 0.4f, orb)
                backdropBitmap = bmp
                lastBlurKey = -1
            }

            val blurRadius = if (mode == 0) 0 else max(1, (14 * intensity / 100f).roundToInt()).coerceAtMost(24)
            if (lastBlurKey != blurRadius || blurredBitmap == null) {
                lastBlurKey = blurRadius
                blurredBitmap = if (blurRadius <= 0) {
                    backdropBitmap
                } else {
                    val sampleW = max(32, w / 4)
                    val sampleR = max(1, (blurRadius / 3f).roundToInt())
                    GlassShader.sampleBlur(backdropBitmap!!, sampleW, sampleR)
                }
            }
        }

        override fun onDraw(canvas: Canvas) {
            val pad = dpToPx(12).toFloat()
            cardRect.set(pad, dpToPx(6).toFloat(), width - pad, height - dpToPx(6).toFloat())
            val w = cardRect.width().roundToInt()
            val h = cardRect.height().roundToInt()
            if (w <= 0 || h <= 0) return

            ensureBackdrop(w, h)
            val sharp = backdropBitmap ?: return
            val blurred = blurredBitmap ?: sharp

            val outerCorner = dpToPx(24).toFloat()
            clipPath.reset()
            clipPath.addRoundRect(cardRect, outerCorner, outerCorner, Path.Direction.CW)
            val save = canvas.save()
            canvas.clipPath(clipPath)
            canvas.translate(cardRect.left, cardRect.top)
            canvas.drawBitmap(sharp, 0f, 0f, null)

            val innerPad = dpToPx(14).toFloat()
            val gap = dpToPx(10).toFloat()
            val tileW = (w - innerPad * 2 - gap) / 2f
            val tileH = dpToPx(54).toFloat()
            tile1Rect.set(innerPad, innerPad, innerPad + tileW, innerPad + tileH)
            tile2Rect.set(innerPad + tileW + gap, innerPad, w - innerPad, innerPad + tileH)
            notifRect.set(innerPad, tile1Rect.bottom + gap, w - innerPad, h - innerPad)

            val pillCorner = dpToPx(24).toFloat()
            val cardCorner = dpToPx(20).toFloat()

            drawPreviewSlab(canvas, blurred, w, h, tile1Rect, pillCorner, active = true)
            drawPreviewSlab(canvas, blurred, w, h, tile2Rect, pillCorner, active = false)
            drawPreviewSlab(canvas, blurred, w, h, notifRect, cardCorner, active = false)

            // Crisp sample labels
            val modeLabel = when (mode) {
                0 -> "Blur Off"
                1 -> "Standard Blur"
                2 -> "Frosted Blur (COS)"
                else -> "Liquid Glass (PLE)"
            }
            canvas.drawText("Wi-Fi", tile1Rect.left + dpToPx(16), tile1Rect.centerY() + dpToPx(4), textPaint)
            canvas.drawText("Bluetooth", tile2Rect.left + dpToPx(16), tile2Rect.centerY() + dpToPx(4), textPaint)
            canvas.drawText(modeLabel, notifRect.left + dpToPx(16), notifRect.top + dpToPx(26), textPaint)
            canvas.drawText(
                "Intensity ${intensity}% · Refraction ${refraction}% · Dispersion ${dispersion}%",
                notifRect.left + dpToPx(16),
                notifRect.top + dpToPx(44),
                subTextPaint
            )
            canvas.restoreToCount(save)
        }

        private fun drawPreviewSlab(
            canvas: Canvas,
            blurred: Bitmap,
            backdropW: Int,
            backdropH: Int,
            rect: RectF,
            corner: Float,
            active: Boolean
        ) {
            if (mode == 0) {
                badgePaint.color = if (active) 0xFF3F51B5.toInt() else 0xEE1F232A.toInt()
                canvas.drawRoundRect(rect, corner, corner, badgePaint)
                return
            }

            val style = GlassStyle(
                refraction = refraction / 100f,
                depth = depth / 100f,
                dispersion = dispersion / 100f,
                vibrancy = vibrancy / 100f,
                rim = rim / 100f,
                shadow = 0.8f,
                outlineWidth = if (mode == 2) 1.2f else 0.8f,
                outlineOpacity = (rim / 100f) * (if (mode == 2) 0.45f else 0.25f),
                outlineColor = Color.WHITE
            )

            val matrix = Matrix().apply {
                setScale(backdropW.toFloat() / blurred.width, backdropH.toFloat() / blurred.height)
            }
            val bitmapShader = BitmapShader(blurred, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply {
                setLocalMatrix(matrix)
            }

            if (mode == 3 && liquidShader != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                liquidShader.setInputShader("image", bitmapShader)
                liquidShader.setFloatUniform("origin", rect.left, rect.top)
                liquidShader.setFloatUniform("size", rect.width(), rect.height())
                GlassShader.setRadii(liquidShader, corner)
                GlassShader.applyStyle(liquidShader, rect.width(), rect.height(), style)
                val dimAlpha = ((if (active) 0.35f else 0.14f) + 0.18f * (frost / 100f))
                    .coerceIn(0f, 0.75f)
                val dimBase = if (active) 0xFF42A5F5.toInt() else 0xFF10141C.toInt()
                GlassShader.setDim(liquidShader, ColorUtils.setAlphaComponent(dimBase, (dimAlpha * 255).roundToInt()))
                liquidShader.setInputShader("mask", emptyMask)
                liquidShader.setFloatUniform("useMask", 0f)
                liquidShader.setFloatUniform("maskOrigin", 0f, 0f)
                liquidShader.setFloatUniform("maskScale", 1f)
                liquidShader.setFloatUniform("maskRange", 1f)
                paint.shader = liquidShader
                paint.colorFilter = null
                canvas.drawRoundRect(rect, corner, corner, paint)
            } else {
                paint.shader = bitmapShader
                val frostAlpha = if (mode == 2) (0.28f + 0.30f * (frost / 100f)) else 0.22f
                val overlay = ColorUtils.setAlphaComponent(
                    if (active) 0xFF42A5F5.toInt() else 0xFF181C24.toInt(),
                    (frostAlpha.coerceIn(0f, 0.85f) * 255).roundToInt()
                )
                paint.colorFilter = GlassShader.backdropFilter(overlay, style.saturation)
                canvas.drawRoundRect(rect, corner, corner, paint)
                if (mode == 2) {
                    GlassShader.drawOutline(canvas, rect, corner, corner, style, 1f, resources.displayMetrics.density)
                }
            }
        }
    }
}
