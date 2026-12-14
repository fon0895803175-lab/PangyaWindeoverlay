package com.pangya.windoverlay

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.IBinder
import android.provider.Settings
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin

class OverlayService : Service() {

    private var windowManager: WindowManager? = null
    private var rootLayout: LinearLayout? = null
    private var bodyLayout: LinearLayout? = null
    private var compassView: CompassView? = null
    private var angleText: TextView? = null
    private var layoutParams: WindowManager.LayoutParams? = null

    private var currentAngle: Double = 0.0
    private var isCollapsed = false

    override fun onBind(intent: Intent?): IBinder? = null

    @SuppressLint("ClickableViewAccessibility")
    override fun onCreate() {
        super.onCreate()
        try {
            startForegroundSafe()

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && !Settings.canDrawOverlays(this)) {
                stopSelf()
                return
            }

            val wm = getSystemService(WINDOW_SERVICE) as WindowManager
            windowManager = wm

            val container = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                background = GradientDrawable().apply {
                    setColor(Color.argb(225, 15, 23, 42))
                    cornerRadius = dp(12).toFloat()
                    setStroke(dp(1), Color.argb(140, 56, 189, 248))
                }
                setPadding(dp(8), dp(6), dp(8), dp(8))
            }
            rootLayout = container

            // แถบด้านบน: ลากย้าย / ย่อ / ปิด
            val topBar = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(2), dp(2), dp(2), dp(6))
            }

            val dragHandle = TextView(this).apply {
                text = "⠿ ลาก"
                setTextColor(Color.WHITE)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
                setPadding(dp(4), dp(2), dp(6), dp(2))
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            }

            val btnCollapse = createMiniButton("ย่อ", Color.rgb(37, 99, 235))
            val btnClose = createMiniButton("✕", Color.rgb(220, 38, 38))

            topBar.addView(dragHandle)
            topBar.addView(btnCollapse)
            topBar.addView(btnClose)

            // เนื้อหาโหมดหน้าต่างลอย: เข็มทิศ 360° + องศา 0.00° + ปุ่มปรับองศา
            val body = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
            }
            bodyLayout = body

            val compassSize = dp(132)
            val compass = CompassView(this).apply {
                layoutParams = LinearLayout.LayoutParams(compassSize, compassSize).apply {
                    topMargin = dp(2)
                    bottomMargin = dp(4)
                }
                onAngleChanged = { deg ->
                    setAngle(deg)
                }
            }
            compassView = compass

            val tvAngle = TextView(this).apply {
                text = "0.00°"
                setTextColor(Color.rgb(56, 189, 248))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
                setPadding(0, dp(2), 0, dp(4))
            }
            angleText = tvAngle

            val btnFlip180 = createStepButton("⇄ กลับ 180°", Color.rgb(30, 41, 59)).apply {
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    dp(30)
                ).apply {
                    bottomMargin = dp(4)
                }
                setOnClickListener { setAngle(currentAngle + 180.0) }
            }

            val row1 = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER
            }
            listOf(-1.0, -0.5, -0.1, 0.1).forEach { step ->
                val label = if (step > 0) "+$step°" else "$step°"
                row1.addView(createStepButton(label, Color.rgb(30, 41, 59)).apply {
                    setOnClickListener { setAngle(currentAngle + step) }
                })
            }

            val row2 = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER
                setPadding(0, dp(4), 0, 0)
            }
            listOf(0.5, 1.0).forEach { step ->
                row2.addView(createStepButton("+$step°", Color.rgb(30, 41, 59)).apply {
                    setOnClickListener { setAngle(currentAngle + step) }
                })
            }

            body.addView(compass)
            body.addView(tvAngle)
            body.addView(btnFlip180)
            body.addView(row1)
            body.addView(row2)

            container.addView(topBar)
            container.addView(body)

            val layoutFlag = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
            } else {
                @Suppress("DEPRECATION")
                WindowManager.LayoutParams.TYPE_PHONE
            }

            val params = WindowManager.LayoutParams(
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.WRAP_CONTENT,
                layoutFlag,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                        WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                        WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT
            ).apply {
                gravity = Gravity.TOP or Gravity.END
                x = dp(12)
                y = dp(44)
            }
            layoutParams = params

            // ลากย้ายหน้าต่าง
            var initialX = 0
            var initialY = 0
            var initialTouchX = 0f
            var initialTouchY = 0f

            dragHandle.setOnTouchListener { _, event ->
                val lp = layoutParams ?: return@setOnTouchListener false
                when (event.action) {
                    MotionEvent.ACTION_DOWN -> {
                        initialX = lp.x
                        initialY = lp.y
                        initialTouchX = event.rawX
                        initialTouchY = event.rawY
                        true
                    }
                    MotionEvent.ACTION_MOVE -> {
                        val dx = (initialTouchX - event.rawX).toInt()
                        val dy = (event.rawY - initialTouchY).toInt()
                        lp.x = (initialX + dx).coerceAtLeast(0)
                        lp.y = (initialY + dy).coerceAtLeast(0)
                        try {
                            windowManager?.updateViewLayout(container, lp)
                        } catch (_: Throwable) {
                        }
                        true
                    }
                    else -> false
                }
            }

            // ย่อ / ขยายหน้าต่าง
            btnCollapse.setOnClickListener {
                val lp = layoutParams ?: return@setOnClickListener
                isCollapsed = !isCollapsed
                body.visibility = if (isCollapsed) View.GONE else View.VISIBLE
                btnCollapse.text = if (isCollapsed) "ขยาย" else "ย่อ"
                try {
                    windowManager?.updateViewLayout(container, lp)
                } catch (_: Throwable) {
                }
            }

            // ปิดหน้าต่างลอย
            btnClose.setOnClickListener {
                stopSelf()
            }

            wm.addView(container, params)
        } catch (_: Throwable) {
            stopSelf()
        }
    }

    private fun setAngle(rawAngle: Double) {
        val normalized = ((rawAngle % 360.0) + 360.0) % 360.0
        currentAngle = normalized
        angleText?.text = String.format("%.2f°", currentAngle)
        compassView?.angleDeg = currentAngle
        compassView?.invalidate()
    }

    private fun createMiniButton(label: String, bgColor: Int): Button {
        return Button(this).apply {
            text = label
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 10f)
            background = GradientDrawable().apply {
                setColor(bgColor)
                cornerRadius = dp(6).toFloat()
            }
            setPadding(dp(7), dp(2), dp(7), dp(2))
            minimumWidth = 0
            minWidth = 0
            minimumHeight = dp(24)
            minHeight = dp(24)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                marginStart = dp(4)
            }
        }
    }

    private fun createStepButton(label: String, bgColor: Int): Button {
        return Button(this).apply {
            text = label
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 10f)
            background = GradientDrawable().apply {
                setColor(bgColor)
                cornerRadius = dp(6).toFloat()
                setStroke(dp(1), Color.argb(90, 148, 163, 184))
            }
            setPadding(dp(5), dp(2), dp(5), dp(2))
            minimumWidth = 0
            minWidth = 0
            minimumHeight = dp(26)
            minHeight = dp(26)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                dp(26)
            ).apply {
                marginEnd = dp(3)
            }
        }
    }

    private fun dp(value: Int): Int {
        return TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP,
            value.toFloat(),
            resources.displayMetrics
        ).toInt()
    }

    private fun startForegroundSafe() {
        val channelId = "pangya_overlay_channel"
        val nm = getSystemService(NOTIFICATION_SERVICE) as NotificationManager

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                channelId,
                "PangYa Wind Overlay",
                NotificationManager.IMPORTANCE_LOW
            )
            nm.createNotificationChannel(channel)
        }

        val notification: Notification = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Notification.Builder(this, channelId)
                .setContentTitle("PangYa Wind Overlay")
                .setContentText("โหมดหน้าต่างลอยกำลังทำงาน")
                .setSmallIcon(android.R.drawable.ic_menu_compass)
                .build()
        } else {
            @Suppress("DEPRECATION")
            Notification.Builder(this)
                .setContentTitle("PangYa Wind Overlay")
                .setContentText("โหมดหน้าต่างลอยกำลังทำงาน")
                .setSmallIcon(android.R.drawable.ic_menu_compass)
                .build()
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(
                101,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
            )
        } else {
            startForeground(101, notification)
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        try {
            val container = rootLayout
            if (container != null) {
                windowManager?.removeView(container)
            }
        } catch (_: Throwable) {
        }
        rootLayout = null
        bodyLayout = null
        compassView = null
        angleText = null
        layoutParams = null
    }

    private inner class CompassView(context: android.content.Context) : View(context) {
        var angleDeg: Double = 0.0
        var onAngleChanged: ((Double) -> Unit)? = null

        private val circlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(190, 56, 189, 248)
            style = Paint.Style.STROKE
            strokeWidth = 3f
        }

        private val crossPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(80, 148, 163, 184)
            style = Paint.Style.STROKE
            strokeWidth = 1.5f
        }

        private val pointerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(250, 204, 21)
            style = Paint.Style.STROKE
            strokeWidth = 4f
            strokeCap = Paint.Cap.ROUND
        }

        private val tipPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(248, 113, 113)
            style = Paint.Style.FILL
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val cx = width / 2f
            val cy = height / 2f
            val r = (minOf(width, height) / 2f) - 8f

            canvas.drawCircle(cx, cy, r, circlePaint)
            canvas.drawLine(cx - r, cy, cx + r, cy, crossPaint)
            canvas.drawLine(cx, cy - r, cx, cy + r, crossPaint)

            // 0° ชี้ขึ้นด้านบน (ตามเข็มนาฬิกา)
            val rad = Math.toRadians(angleDeg - 90.0)
            val endX = cx + (cos(rad) * r).toFloat()
            val endY = cy + (sin(rad) * r).toFloat()

            canvas.drawLine(cx, cy, endX, endY, pointerPaint)
            canvas.drawCircle(endX, endY, 7f, tipPaint)
        }

        @SuppressLint("ClickableViewAccessibility")
        override fun onTouchEvent(event: MotionEvent): Boolean {
            when (event.action) {
                MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE -> {
                    val cx = width / 2f
                    val cy = height / 2f
                    val dx = (event.x - cx).toDouble()
                    val dy = (event.y - cy).toDouble()
                    var deg = Math.toDegrees(atan2(dy, dx)) + 90.0
                    deg = ((deg % 360.0) + 360.0) % 360.0
                    onAngleChanged?.invoke(deg)
                    return true
                }
            }
            return super.onTouchEvent(event)
        }
    }
}
