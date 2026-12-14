package com.pangya.windoverlay

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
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
import android.widget.GridLayout
import android.widget.LinearLayout
import android.widget.TextView
import java.util.Locale
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin

class OverlayService : Service() {

    private var windowManager: WindowManager? = null
    private var rootLayout: LinearLayout? = null
    private var bodyLayout: LinearLayout? = null
    private var numpadLayout: LinearLayout? = null
    private var compassView: CompassView? = null
    private var angleText: TextView? = null
    private var numpadDisplay: TextView? = null
    private var layoutParams: WindowManager.LayoutParams? = null

    private var currentAngle: Double = 0.0
    private var isCollapsed = false
    private var isNumpadOpen = false
    private var numpadBuffer = ""

    private val sizeModes = listOf("S", "M", "L", "วงลม")
    private var sizeIndex = 0
    private var customCompassDp = 104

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
                setBackgroundColor(Color.TRANSPARENT)
                setPadding(dp(4), dp(2), dp(4), dp(4))
            }
            rootLayout = container

            // แถบด้านบน: ลาก / - / + / ไซซ์ / ย่อ / ปิด
            val topBar = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(2), dp(2), dp(2), dp(3))
            }

            val dragHandle = TextView(this).apply {
                text = "⠿ ลาก"
                setTextColor(Color.WHITE)
                setShadowLayer(4f, 0f, 0f, Color.BLACK)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 10f)
                setPadding(dp(2), dp(2), dp(3), dp(2))
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            }

            val btnShrink = createMiniButton("-", Color.argb(200, 51, 65, 85))
            val btnGrow = createMiniButton("+", Color.argb(200, 51, 65, 85))
            val btnSize = createMiniButton("ไซซ์: S", Color.argb(200, 14, 116, 144))
            val btnCollapse = createMiniButton("ย่อ", Color.argb(200, 37, 99, 235))
            val btnClose = createMiniButton("✕", Color.argb(200, 220, 38, 38))

            topBar.addView(dragHandle)
            topBar.addView(btnShrink)
            topBar.addView(btnGrow)
            topBar.addView(btnSize)
            topBar.addView(btnCollapse)
            topBar.addView(btnClose)

            // เนื้อหาหลัก
            val body = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
                setBackgroundColor(Color.TRANSPARENT)
            }
            bodyLayout = body

            val compass = CompassView(this).apply {
                setBackgroundColor(Color.TRANSPARENT)
                onAngleChanged = { deg ->
                    setAngle(deg)
                }
            }
            compassView = compass

            // ตัวเลของศา (สีขาวล้วน กดเพื่อเปิดแป้นพิมพ์ตัวเลขแก้ไขเองได้)
            val tvAngle = TextView(this).apply {
                text = "0.00° ✎"
                setTextColor(Color.WHITE)
                setShadowLayer(5f, 0f, 0f, Color.BLACK)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
                background = GradientDrawable().apply {
                    setColor(Color.argb(140, 15, 23, 42))
                    cornerRadius = dp(6).toFloat()
                    setStroke(dp(1), Color.argb(160, 255, 255, 255))
                }
                setPadding(dp(8), dp(2), dp(8), dp(2))
                setOnClickListener {
                    toggleNumpad()
                }
            }
            angleText = tvAngle

            // แผงแป้นพิมพ์ตัวเลขในตัว (Numpad) สำหรับพิมพ์ตัวเลของศาเอง
            val numpad = buildNumpadView()
            numpadLayout = numpad

            val btnFlip180 = createStepButton("⇄ 180°", Color.argb(190, 30, 41, 59)).apply {
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    dp(24)
                ).apply {
                    topMargin = dp(3)
                    bottomMargin = dp(3)
                }
                setOnClickListener { setAngle(currentAngle + 180.0) }
            }

            val row1 = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER
            }
            listOf(-1.0, -0.5, -0.1, 0.1).forEach { step ->
                val label = if (step > 0) "+$step°" else "$step°"
                row1.addView(createStepButton(label, Color.argb(190, 30, 41, 59)).apply {
                    setOnClickListener { setAngle(currentAngle + step) }
                })
            }

            val row2 = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER
                setPadding(0, dp(3), 0, 0)
            }
            listOf(0.5, 1.0).forEach { step ->
                row2.addView(createStepButton("+$step°", Color.argb(190, 30, 41, 59)).apply {
                    setOnClickListener { setAngle(currentAngle + step) }
                })
            }

            body.addView(compass)
            body.addView(tvAngle)
            body.addView(numpad)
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
                x = dp(10)
                y = dp(40)
            }
            layoutParams = params

            applySizeMode(sizeIndex, updatePositionForWindCircle = false)
            btnSize.text = "ไซซ์: ${sizeModes[sizeIndex]}"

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

            btnShrink.setOnClickListener {
                customCompassDp = (customCompassDp - 8).coerceIn(64, 240)
                applyCustomCompassDp(customCompassDp)
                btnSize.text = "ไซซ์: ${customCompassDp}dp"
                refreshWindowLayout()
            }

            btnGrow.setOnClickListener {
                customCompassDp = (customCompassDp + 8).coerceIn(64, 240)
                applyCustomCompassDp(customCompassDp)
                btnSize.text = "ไซซ์: ${customCompassDp}dp"
                refreshWindowLayout()
            }

            btnSize.setOnClickListener {
                sizeIndex = (sizeIndex + 1) % sizeModes.size
                val modeName = sizeModes[sizeIndex]
                btnSize.text = "ไซซ์: $modeName"
                applySizeMode(sizeIndex, updatePositionForWindCircle = (modeName == "วงลม"))
                refreshWindowLayout()
            }

            btnCollapse.setOnClickListener {
                isCollapsed = !isCollapsed
                body.visibility = if (isCollapsed) View.GONE else View.VISIBLE
                btnCollapse.text = if (isCollapsed) "ขยาย" else "ย่อ"
                refreshWindowLayout()
            }

            btnClose.setOnClickListener {
                stopSelf()
            }

            wm.addView(container, params)
        } catch (_: Throwable) {
            stopSelf()
        }
    }

    private fun buildNumpadView(): LinearLayout {
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            visibility = View.GONE
            background = GradientDrawable().apply {
                setColor(Color.argb(230, 15, 23, 42))
                cornerRadius = dp(8).toFloat()
                setStroke(dp(1), Color.WHITE)
            }
            setPadding(dp(4), dp(4), dp(4), dp(4))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = dp(3)
            }
        }

        val display = TextView(this).apply {
            text = "0.00"
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            gravity = Gravity.END
            background = GradientDrawable().apply {
                setColor(Color.argb(200, 30, 41, 59))
                cornerRadius = dp(4).toFloat()
            }
            setPadding(dp(6), dp(2), dp(6), dp(2))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                bottomMargin = dp(3)
            }
        }
        numpadDisplay = display
        panel.addView(display)

        val grid = GridLayout(this).apply {
            columnCount = 3
            rowCount = 5
        }

        val keys = listOf(
            "7", "8", "9",
            "4", "5", "6",
            "1", "2", "3",
            ".", "0", "⌫",
            "ล้าง", "ยกเลิก", "ตกลง"
        )

        keys.forEach { key ->
            val bgColor = when (key) {
                "ตกลง" -> Color.rgb(22, 163, 74)
                "ยกเลิก" -> Color.rgb(185, 28, 28)
                "ล้าง", "⌫" -> Color.rgb(71, 85, 105)
                else -> Color.rgb(30, 41, 59)
            }
            val btn = Button(this).apply {
                text = key
                maxLines = 1
                setTextColor(Color.WHITE)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 9.5f)
                background = GradientDrawable().apply {
                    setColor(bgColor)
                    cornerRadius = dp(4).toFloat()
                }
                setPadding(dp(2), dp(1), dp(2), dp(1))
                minimumWidth = 0
                minWidth = 0
                minimumHeight = dp(24)
                minHeight = dp(24)
                layoutParams = GridLayout.LayoutParams().apply {
                    width = dp(36)
                    height = dp(24)
                    setMargins(dp(1), dp(1), dp(1), dp(1))
                }
                setOnClickListener {
                    handleNumpadKey(key)
                }
            }
            grid.addView(btn)
        }

        panel.addView(grid)
        return panel
    }

    private fun toggleNumpad() {
        isNumpadOpen = !isNumpadOpen
        if (isNumpadOpen) {
            numpadBuffer = String.format(Locale.US, "%.2f", currentAngle)
            numpadDisplay?.text = numpadBuffer
            numpadLayout?.visibility = View.VISIBLE
        } else {
            numpadLayout?.visibility = View.GONE
        }
        refreshWindowLayout()
    }

    private fun handleNumpadKey(key: String) {
        when (key) {
            "ยกเลิก" -> {
                isNumpadOpen = false
                numpadLayout?.visibility = View.GONE
                refreshWindowLayout()
            }
            "ตกลง" -> {
                val parsed = numpadBuffer.toDoubleOrNull()
                if (parsed != null) {
                    setAngle(parsed)
                }
                isNumpadOpen = false
                numpadLayout?.visibility = View.GONE
                refreshWindowLayout()
            }
            "ล้าง" -> {
                numpadBuffer = ""
                numpadDisplay?.text = "0"
            }
            "⌫" -> {
                if (numpadBuffer.isNotEmpty()) {
                    numpadBuffer = numpadBuffer.dropLast(1)
                }
                numpadDisplay?.text = if (numpadBuffer.isEmpty()) "0" else numpadBuffer
            }
            "." -> {
                if (!numpadBuffer.contains(".")) {
                    numpadBuffer = if (numpadBuffer.isEmpty()) "0." else "$numpadBuffer."
                    numpadDisplay?.text = numpadBuffer
                }
            }
            else -> {
                if (numpadBuffer == "0") {
                    numpadBuffer = key
                } else if (numpadBuffer.length < 7) {
                    numpadBuffer += key
                }
                numpadDisplay?.text = numpadBuffer
            }
        }
    }

    private fun refreshWindowLayout() {
        val container = rootLayout ?: return
        val lp = layoutParams ?: return
        try {
            windowManager?.updateViewLayout(container, lp)
        } catch (_: Throwable) {
        }
    }

    private fun applySizeMode(index: Int, updatePositionForWindCircle: Boolean) {
        val dm = resources.displayMetrics
        val shortSidePx = minOf(dm.widthPixels, dm.heightPixels)

        val targetDp = when (sizeModes[index]) {
            "S" -> 92
            "M" -> 124
            "L" -> 164
            "วงลม" -> {
                val pxFromScreen = (shortSidePx * 0.31f).toInt()
                (pxFromScreen / dm.density).toInt().coerceIn(84, 156)
            }
            else -> 104
        }

        customCompassDp = targetDp
        applyCustomCompassDp(customCompassDp)

        if (updatePositionForWindCircle) {
            layoutParams?.let { lp ->
                lp.gravity = Gravity.TOP or Gravity.END
                lp.x = dp(10)
                lp.y = (shortSidePx * 0.44f).toInt().coerceAtLeast(dp(56))
            }
        }
    }

    private fun applyCustomCompassDp(sizeDp: Int) {
        val compassPx = dp(sizeDp)
        compassView?.layoutParams = LinearLayout.LayoutParams(compassPx, compassPx).apply {
            topMargin = dp(1)
            bottomMargin = dp(2)
        }

        val textSp = when {
            sizeDp <= 88 -> 12.5f
            sizeDp <= 130 -> 14f
            else -> 16.5f
        }
        angleText?.setTextSize(TypedValue.COMPLEX_UNIT_SP, textSp)
        compassView?.requestLayout()
    }

    private fun setAngle(rawAngle: Double) {
        val normalized = ((rawAngle % 360.0) + 360.0) % 360.0
        currentAngle = normalized
        angleText?.text = String.format(Locale.US, "%.2f° ✎", currentAngle)
        compassView?.angleDeg = currentAngle
        compassView?.invalidate()
    }

    private fun createMiniButton(label: String, bgColor: Int): Button {
        return Button(this).apply {
            text = label
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 9.5f)
            background = GradientDrawable().apply {
                setColor(bgColor)
                cornerRadius = dp(5).toFloat()
            }
            setPadding(dp(5), dp(1), dp(5), dp(1))
            minimumWidth = 0
            minWidth = 0
            minimumHeight = dp(22)
            minHeight = dp(22)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                marginStart = dp(2)
            }
        }
    }

    private fun createStepButton(label: String, bgColor: Int): Button {
        return Button(this).apply {
            text = label
            maxLines = 1
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 9f)
            background = GradientDrawable().apply {
                setColor(bgColor)
                cornerRadius = dp(5).toFloat()
                setStroke(dp(1), Color.argb(150, 255, 255, 255))
            }
            setPadding(dp(3), dp(1), dp(3), dp(1))
            minimumWidth = 0
            minWidth = 0
            minimumHeight = dp(24)
            minHeight = dp(24)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                dp(24)
            ).apply {
                marginEnd = dp(2)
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
        numpadLayout = null
        compassView = null
        angleText = null
        numpadDisplay = null
        layoutParams = null
    }

    private inner class CompassView(context: Context) : View(context) {
        var angleDeg: Double = 0.0
        var onAngleChanged: ((Double) -> Unit)? = null

        private val circlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(56, 189, 248)
            style = Paint.Style.STROKE
            strokeWidth = 3.5f
            setShadowLayer(4f, 0f, 0f, Color.BLACK)
        }

        // ขยายเส้นกากบาทตรงกลางให้หนาและชัดขึ้นพร้อมเงาขอบดำ
        private val crossPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(230, 255, 255, 255)
            style = Paint.Style.STROKE
            strokeWidth = 3.2f
            setShadowLayer(4f, 0f, 0f, Color.BLACK)
        }

        // จุดศูนย์กลางระหว่างเส้นกากบาท
        private val centerDotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            style = Paint.Style.FILL
            setShadowLayer(4f, 0f, 0f, Color.BLACK)
        }

        private val pointerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(250, 204, 21)
            style = Paint.Style.STROKE
            strokeWidth = 3.5f
            strokeCap = Paint.Cap.ROUND
            setShadowLayer(4f, 0f, 0f, Color.BLACK)
        }

        private val tipPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(248, 113, 113)
            style = Paint.Style.FILL
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val cx = width / 2f
            val cy = height / 2f
            val r = (minOf(width, height) / 2f) - 7f

            canvas.drawCircle(cx, cy, r, circlePaint)
            canvas.drawLine(cx - r, cy, cx + r, cy, crossPaint)
            canvas.drawLine(cx, cy - r, cx, cy + r, crossPaint)
            canvas.drawCircle(cx, cy, 4.5f, centerDotPaint)

            val rad = Math.toRadians(angleDeg - 90.0)
            val endX = cx + (cos(rad) * r).toFloat()
            val endY = cy + (sin(rad) * r).toFloat()

            canvas.drawLine(cx, cy, endX, endY, pointerPaint)
            canvas.drawCircle(endX, endY, 6f, tipPaint)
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
