package app.youralarm

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import android.graphics.SweepGradient
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

class ColorWheelView @JvmOverloads constructor(
    context: Context, attrs: AttributeSet? = null, defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    private var huePaint: Paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private var saturationPaint: Paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private var pointerPaint: Paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private var pointerShadowPaint: Paint = Paint(Paint.ANTI_ALIAS_FLAG)

    private var radius: Float = 0f
    private var centerX: Float = 0f
    private var centerY: Float = 0f

    private var hsv = floatArrayOf(0f, 0f, 1f)
    var onColorChanged: ((Int) -> Unit)? = null

    init {
        pointerPaint.style = Paint.Style.STROKE
        pointerPaint.strokeWidth = 4f
        pointerPaint.color = Color.WHITE

        pointerShadowPaint.style = Paint.Style.STROKE
        pointerShadowPaint.strokeWidth = 6f
        pointerShadowPaint.color = Color.BLACK
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        centerX = w / 2f
        centerY = h / 2f
        radius = min(centerX, centerY) - 10f

        val hueShader = SweepGradient(
            centerX, centerY,
            intArrayOf(
                Color.RED,
                Color.MAGENTA,
                Color.BLUE,
                Color.CYAN,
                Color.GREEN,
                Color.YELLOW,
                Color.RED
            ),
            null
        )
        huePaint.shader = hueShader

        val saturationShader = RadialGradient(
            centerX, centerY, radius,
            Color.WHITE, Color.TRANSPARENT, Shader.TileMode.CLAMP
        )
        saturationPaint.shader = saturationShader
    }

    override fun onDraw(canvas: Canvas) {
        canvas.drawCircle(centerX, centerY, radius, huePaint)
        canvas.drawCircle(centerX, centerY, radius, saturationPaint)

        // Draw pointer
        val angle = Math.toRadians(hsv[0].toDouble())
        val r = hsv[1] * radius
        val px = centerX + r * cos(angle).toFloat()
        val py = centerY - r * sin(angle).toFloat()

        canvas.drawCircle(px, py, 12f, pointerShadowPaint)
        canvas.drawCircle(px, py, 10f, pointerPaint)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.action) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE -> {
                updateColor(event.x, event.y)
                return true
            }
            MotionEvent.ACTION_UP -> {
                performClick()
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    override fun performClick(): Boolean {
        super.performClick()
        return true
    }

    private fun updateColor(x: Float, y: Float) {
        val dx = x - centerX
        val dy = y - centerY
        val d = sqrt(dx * dx + dy * dy)

        hsv[1] = (min(d, radius) / radius)
        hsv[0] = ((Math.toDegrees(atan2(-dy, dx).toDouble()) + 360) % 360).toFloat()
        hsv[2] = 1.0f // Ensure full brightness as requested

        invalidate()
        onColorChanged?.invoke(Color.HSVToColor(hsv))
    }

    fun setColor(color: Int) {
        Color.colorToHSV(color, hsv)
        hsv[2] = 1.0f // Ensure full brightness
        invalidate()
    }
}
