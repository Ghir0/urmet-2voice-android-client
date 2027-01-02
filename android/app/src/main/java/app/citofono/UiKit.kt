package app.citofono

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView

object Palette {
    const val BG = 0xFF0A0E14.toInt()
    const val SURFACE = 0xFF141A24.toInt()
    const val SURFACE_ALT = 0xFF1A2230.toInt()
    const val BORDER = 0xFF253042.toInt()
    const val BLUE = 0xFF0B57D0.toInt()
    const val GREEN = 0xFF2E7D32.toInt()
    const val GREEN_TINT = 0xFF0E2920.toInt()
    const val GREEN_BORDER = 0xFF1D4D3D.toInt()
    const val RED = 0xFFC62828.toInt()
    const val AMBER = 0xFFFFCA28.toInt()
    const val MUTED = 0xFF90A4AE.toInt()
    const val SOFT = 0xFFB0BEC5.toInt()
}

fun normalizeMac(raw: String): String {
    val hex = raw.replace(Regex("[^0-9A-Fa-f]"), "").uppercase()
    if (hex.length != 12) return ""
    return hex.chunked(2).joinToString(":")
}

fun macToSipUser(mac: String): String = normalizeMac(mac).replace(":", "_")

private val STATION_MAC_OUIS = listOf("00:1E:E0:", "28:B7:7C:")

fun isKnownStationMac(mac: String): Boolean {
    val norm = normalizeMac(mac)
    return norm.isNotEmpty() && STATION_MAC_OUIS.any { norm.startsWith(it) }
}

fun isLocallyAdministeredMac(mac: String): Boolean {
    val norm = normalizeMac(mac)
    if (norm.isEmpty()) return false
    val firstByte = norm.substring(0, 2).toInt(16)
    return (firstByte and 0x02) != 0
}

fun Context.dp(v: Float): Int = (v * resources.displayMetrics.density).toInt()

fun roundBox(fill: Int, radiusPx: Float, stroke: Int = 0, strokePx: Int = 0) = GradientDrawable().apply {
    setColor(fill)
    cornerRadius = radiusPx
    if (stroke != 0 && strokePx > 0) setStroke(strokePx, stroke)
}

enum class IconKind {
    GEAR, EXPAND, RATIO_FIT, RATIO_FILL, GATE, KEY, PHONE, HANGUP,
    MIC, MIC_OFF, SPEAKER, SPEAKER_OFF, CAMERA, EVENT_RING, BACK
}

class VectorIconDrawable(
    private val kind: IconKind,
    private val tint: Int = Color.WHITE,
) : Drawable() {
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = tint
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = tint
        style = Paint.Style.FILL
    }

    override fun draw(canvas: Canvas) {
        val b = bounds
        val w = b.width().toFloat().coerceAtLeast(1f)
        val h = b.height().toFloat().coerceAtLeast(1f)
        val s = minOf(w, h)
        stroke.strokeWidth = (s * 0.085f).coerceAtLeast(2f)
        stroke.color = tint
        fill.color = tint

        canvas.save()
        canvas.translate(b.left + (w - s) / 2f, b.top + (h - s) / 2f)

        when (kind) {
            IconKind.GEAR -> {
                val cx = s * 0.5f
                val cy = s * 0.5f
                canvas.drawCircle(cx, cy, s * 0.16f, stroke)
                canvas.drawCircle(cx, cy, s * 0.30f, stroke)
                for (i in 0 until 8) {
                    val ang = Math.toRadians(i * 45.0)
                    canvas.drawLine(
                        (cx + Math.cos(ang) * s * 0.30f).toFloat(),
                        (cy + Math.sin(ang) * s * 0.30f).toFloat(),
                        (cx + Math.cos(ang) * s * 0.41f).toFloat(),
                        (cy + Math.sin(ang) * s * 0.41f).toFloat(),
                        stroke
                    )
                }
            }
            IconKind.EXPAND -> {
                val m = s * 0.20f
                val d = s * 0.22f
                // Top-left & bottom-right corners
                canvas.drawPath(Path().apply {
                    moveTo(m, m + d); lineTo(m, m); lineTo(m + d, m)
                    moveTo(s - m - d, m); lineTo(s - m, m); lineTo(s - m, m + d)
                    moveTo(m, s - m - d); lineTo(m, s - m); lineTo(m + d, s - m)
                    moveTo(s - m - d, s - m); lineTo(s - m, s - m); lineTo(s - m, s - m - d)
                }, stroke)
            }
            IconKind.RATIO_FIT -> {
                canvas.drawRoundRect(RectF(s * 0.14f, s * 0.26f, s * 0.86f, s * 0.74f), s * 0.08f, s * 0.08f, stroke)
            }
            IconKind.RATIO_FILL -> {
                canvas.drawRoundRect(RectF(s * 0.18f, s * 0.18f, s * 0.82f, s * 0.82f), s * 0.08f, s * 0.08f, stroke)
                canvas.drawLine(s * 0.30f, s * 0.50f, s * 0.70f, s * 0.50f, stroke)
            }
            IconKind.GATE -> {
                // Due pilastri e sbarre cancello
                canvas.drawRect(RectF(s * 0.16f, s * 0.24f, s * 0.28f, s * 0.80f), fill)
                canvas.drawRect(RectF(s * 0.72f, s * 0.24f, s * 0.84f, s * 0.80f), fill)
                canvas.drawLine(s * 0.28f, s * 0.38f, s * 0.72f, s * 0.38f, stroke)
                canvas.drawLine(s * 0.28f, s * 0.70f, s * 0.72f, s * 0.70f, stroke)
                for (x in listOf(0.40f, 0.50f, 0.60f)) {
                    canvas.drawLine(s * x, s * 0.32f, s * x, s * 0.74f, stroke)
                }
            }
            IconKind.KEY -> {
                canvas.drawCircle(s * 0.34f, s * 0.50f, s * 0.17f, stroke)
                canvas.drawLine(s * 0.51f, s * 0.50f, s * 0.86f, s * 0.50f, stroke)
                canvas.drawLine(s * 0.72f, s * 0.50f, s * 0.72f, s * 0.66f, stroke)
                canvas.drawLine(s * 0.84f, s * 0.50f, s * 0.84f, s * 0.63f, stroke)
            }
            IconKind.PHONE -> {
                val p = Path().apply {
                    moveTo(s * 0.25f, s * 0.26f)
                    quadTo(s * 0.22f, s * 0.66f, s * 0.74f, s * 0.75f)
                    lineTo(s * 0.80f, s * 0.62f)
                    lineTo(s * 0.64f, s * 0.54f)
                    lineTo(s * 0.56f, s * 0.60f)
                    quadTo(s * 0.44f, s * 0.53f, s * 0.40f, s * 0.44f)
                    lineTo(s * 0.46f, s * 0.36f)
                    lineTo(s * 0.38f, s * 0.20f)
                    close()
                }
                canvas.drawPath(p, fill)
            }
            IconKind.HANGUP -> {
                val p = Path().apply {
                    moveTo(s * 0.16f, s * 0.54f)
                    quadTo(s * 0.50f, s * 0.30f, s * 0.84f, s * 0.54f)
                    lineTo(s * 0.80f, s * 0.68f)
                    lineTo(s * 0.64f, s * 0.64f)
                    lineTo(s * 0.62f, s * 0.53f)
                    quadTo(s * 0.50f, s * 0.47f, s * 0.38f, s * 0.53f)
                    lineTo(s * 0.36f, s * 0.64f)
                    lineTo(s * 0.20f, s * 0.68f)
                    close()
                }
                canvas.drawPath(p, fill)
            }
            IconKind.MIC, IconKind.MIC_OFF -> {
                canvas.drawRoundRect(RectF(s * 0.38f, s * 0.16f, s * 0.62f, s * 0.54f), s * 0.12f, s * 0.12f, stroke)
                canvas.drawArc(RectF(s * 0.28f, s * 0.32f, s * 0.72f, s * 0.66f), 0f, 180f, false, stroke)
                canvas.drawLine(s * 0.50f, s * 0.66f, s * 0.50f, s * 0.82f, stroke)
                canvas.drawLine(s * 0.38f, s * 0.82f, s * 0.62f, s * 0.82f, stroke)
                if (kind == IconKind.MIC_OFF) canvas.drawLine(s * 0.20f, s * 0.80f, s * 0.80f, s * 0.20f, stroke)
            }
            IconKind.SPEAKER, IconKind.SPEAKER_OFF -> {
                val p = Path().apply {
                    moveTo(s * 0.20f, s * 0.40f); lineTo(s * 0.36f, s * 0.40f)
                    lineTo(s * 0.56f, s * 0.22f); lineTo(s * 0.56f, s * 0.78f)
                    lineTo(s * 0.36f, s * 0.60f); lineTo(s * 0.20f, s * 0.60f); close()
                }
                canvas.drawPath(p, fill)
                if (kind == IconKind.SPEAKER) {
                    canvas.drawArc(RectF(s * 0.52f, s * 0.34f, s * 0.74f, s * 0.66f), -50f, 100f, false, stroke)
                    canvas.drawArc(RectF(s * 0.56f, s * 0.24f, s * 0.86f, s * 0.76f), -50f, 100f, false, stroke)
                } else {
                    canvas.drawLine(s * 0.64f, s * 0.36f, s * 0.84f, s * 0.64f, stroke)
                    canvas.drawLine(s * 0.84f, s * 0.36f, s * 0.64f, s * 0.64f, stroke)
                }
            }
            IconKind.CAMERA -> {
                canvas.drawRoundRect(RectF(s * 0.14f, s * 0.28f, s * 0.64f, s * 0.72f), s * 0.10f, s * 0.10f, fill)
                val p = Path().apply {
                    moveTo(s * 0.66f, s * 0.42f); lineTo(s * 0.86f, s * 0.30f)
                    lineTo(s * 0.86f, s * 0.70f); lineTo(s * 0.66f, s * 0.58f); close()
                }
                canvas.drawPath(p, fill)
            }
            IconKind.EVENT_RING -> {
                val p = Path().apply {
                    moveTo(s * 0.50f, s * 0.20f)
                    quadTo(s * 0.72f, s * 0.22f, s * 0.72f, s * 0.56f)
                    lineTo(s * 0.80f, s * 0.68f); lineTo(s * 0.20f, s * 0.68f); lineTo(s * 0.28f, s * 0.56f)
                    quadTo(s * 0.28f, s * 0.22f, s * 0.50f, s * 0.20f); close()
                }
                canvas.drawPath(p, fill)
                canvas.drawCircle(s * 0.50f, s * 0.76f, s * 0.08f, fill)
            }
            IconKind.BACK -> {
                canvas.drawLine(s * 0.72f, s * 0.50f, s * 0.26f, s * 0.50f, stroke)
                canvas.drawLine(s * 0.46f, s * 0.28f, s * 0.24f, s * 0.50f, stroke)
                canvas.drawLine(s * 0.46f, s * 0.72f, s * 0.24f, s * 0.50f, stroke)
            }
        }
        canvas.restore()
    }

    override fun setAlpha(alpha: Int) { stroke.alpha = alpha; fill.alpha = alpha }
    override fun setColorFilter(cf: android.graphics.ColorFilter?) { stroke.colorFilter = cf; fill.colorFilter = cf }
    @Deprecated("Deprecated in Java")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
}

/** Sfondo vettoriale stile SmartBell (cancello e vialetto notturno) per anteprima Home e simulazione. */
class EntranceBackdropView(context: Context, var showVisitor: Boolean = false) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val barPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFF0A0E14.toInt()
        strokeWidth = 6f
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0 || h <= 0) return

        // Cielo + prato
        paint.shader = LinearGradient(0f, 0f, 0f, h * 0.65f, 0xFF0E1728.toInt(), 0xFF15283B.toInt(), Shader.TileMode.CLAMP)
        canvas.drawRect(0f, 0f, w, h * 0.65f, paint)
        paint.shader = null

        paint.color = 0xFF13261F.toInt()
        canvas.drawRect(0f, h * 0.55f, w, h, paint)

        // Chiome alberi
        paint.color = 0xFF183329.toInt()
        canvas.drawCircle(w * 0.16f, h * 0.34f, w * 0.16f, paint)
        canvas.drawCircle(w * 0.84f, h * 0.32f, w * 0.18f, paint)

        // Vialetto in prospettiva
        paint.color = 0xFF282E3A.toInt()
        canvas.drawPath(Path().apply {
            moveTo(w * 0.42f, h * 0.56f); lineTo(w * 0.58f, h * 0.56f)
            lineTo(w * 0.78f, h); lineTo(w * 0.22f, h); close()
        }, paint)

        // Cancello e pilastri
        val gateL = w * 0.30f
        val gateR = w * 0.70f
        val gateT = h * 0.36f
        val gateB = h * 0.62f

        paint.color = 0xFF2E3746.toInt()
        canvas.drawRect(gateL - w * 0.08f, h * 0.28f, gateL, gateB, paint)
        canvas.drawRect(gateR, h * 0.28f, gateR + w * 0.08f, gateB, paint)

        // Luci calde sui pilastri
        for (lx in listOf(gateL - w * 0.04f, gateR + w * 0.04f)) {
            paint.shader = RadialGradient(lx, h * 0.34f, w * 0.12f, 0x66FFD54F, 0x00FFD54F, Shader.TileMode.CLAMP)
            canvas.drawCircle(lx, h * 0.34f, w * 0.12f, paint)
            paint.shader = null
            paint.color = 0xFFFFE082.toInt()
            canvas.drawCircle(lx, h * 0.34f, w * 0.014f, paint)
        }

        // Sbarre cancello
        barPaint.strokeWidth = (w * 0.008f).coerceAtLeast(3f)
        canvas.drawLine(gateL, gateT + 8f, gateR, gateT + 8f, barPaint)
        canvas.drawLine(gateL, gateB - 8f, gateR, gateB - 8f, barPaint)
        for (i in 1..7) {
            val x = gateL + (gateR - gateL) * (i / 8f)
            canvas.drawLine(x, gateT, x, gateB, barPaint)
        }

        if (showVisitor) {
            // Sagoma stilizzata citofonata simulata
            val cx = w * 0.50f
            paint.color = 0xFF1F2733.toInt()
            canvas.drawRoundRect(RectF(cx - w * 0.19f, h * 0.49f, cx + w * 0.19f, h * 0.90f), w * 0.12f, w * 0.12f, paint)
            paint.color = 0xFFD9AE7E.toInt()
            canvas.drawOval(RectF(cx - w * 0.095f, h * 0.30f, cx + w * 0.095f, h * 0.47f), paint)
            paint.color = 0xFF8D6E48.toInt()
            canvas.drawRoundRect(RectF(cx - w * 0.01f, h * 0.65f, cx + w * 0.13f, h * 0.77f), 14f, 14f, paint)
        }
    }
}

class CircleActionButton(
    context: Context,
    iconKind: IconKind,
    circleColor: Int,
    labelText: String,
    circleDp: Float = 56f,
    private val iconTint: Int = Color.WHITE,
    onClick: () -> Unit,
) : LinearLayout(context) {
    private val circleFrame: FrameLayout
    private val iconView: ImageView
    val labelView: TextView

    init {
        orientation = VERTICAL
        gravity = Gravity.CENTER_HORIZONTAL
        val cPx = context.dp(circleDp)
        val iPx = context.dp(circleDp * 0.44f)

        circleFrame = FrameLayout(context).apply {
            background = roundBox(circleColor, cPx / 2f)
            setOnClickListener { onClick() }
        }
        iconView = ImageView(context).apply {
            setImageDrawable(VectorIconDrawable(iconKind, iconTint))
        }
        circleFrame.addView(iconView, FrameLayout.LayoutParams(iPx, iPx, Gravity.CENTER))
        addView(circleFrame, LayoutParams(cPx, cPx))

        labelView = TextView(context).apply {
            text = labelText
            setTextColor(Color.WHITE)
            textSize = 12f
            gravity = Gravity.CENTER
            setPadding(0, context.dp(7f), 0, 0)
            maxLines = 1
        }
        addView(labelView, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))
    }

    fun update(iconKind: IconKind, circleColor: Int, labelText: String, enabled: Boolean = true) {
        val cPx = context.dp(56f)
        circleFrame.background = roundBox(circleColor, cPx / 2f)
        circleFrame.isEnabled = enabled
        iconView.setImageDrawable(VectorIconDrawable(iconKind, iconTint))
        labelView.text = labelText
        alpha = if (enabled) 1f else 0.45f
    }
}
