package com.pangya.windoverlay

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Color
import android.graphics.PixelFormat
import android.os.Build
import android.os.IBinder
import android.provider.Settings
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.webkit.WebChromeClient
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView

class OverlayService : Service() {

    private var windowManager: WindowManager? = null
    private var rootLayout: LinearLayout? = null
    private var webView: WebView? = null
    private var layoutParams: WindowManager.LayoutParams? = null

    private var isCollapsed = false
    private var isInputEnabled = false
    private var expandedWidth = 420
    private var expandedHeight = 520

    override fun onBind(intent: Intent?): IBinder? = null

    @SuppressLint("SetJavaScriptEnabled", "ClickableViewAccessibility")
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

            val dm = resources.displayMetrics
            val longSide = maxOf(dm.widthPixels, dm.heightPixels)
            val shortSide = minOf(dm.widthPixels, dm.heightPixels)

            expandedWidth = (longSide * 0.42f).toInt().coerceIn(dp(280), dp(460))
            expandedHeight = (shortSide * 0.82f).toInt().coerceIn(dp(260), dp(540))

            val container = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setBackgroundColor(Color.argb(235, 15, 23, 42))
            }
            rootLayout = container

            val topBar = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setBackgroundColor(Color.argb(250, 30, 41, 59))
                setPadding(dp(8), dp(4), dp(6), dp(4))
            }

            val dragHandle = TextView(this).apply {
                text = "⠿ ลากย้าย"
                setTextColor(Color.WHITE)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
                setPadding(dp(4), dp(4), dp(8), dp(4))
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            }

            val btnKeyboard = createMiniButton("พิมพ์: ปิด", Color.rgb(71, 85, 105))
            val btnCollapse = createMiniButton("ย่อ", Color.rgb(37, 99, 235))
            val btnClose = createMiniButton("✕", Color.rgb(220, 38, 38))

            topBar.addView(dragHandle)
            topBar.addView(btnKeyboard)
            topBar.addView(btnCollapse)
            topBar.addView(btnClose)

            val wv = WebView(this).apply {
                setBackgroundColor(Color.TRANSPARENT)
                setLayerType(View.LAYER_TYPE_HARDWARE, null)
                isFocusable = true
                isFocusableInTouchMode = true

                settings.javaScriptEnabled = true
                settings.domStorageEnabled = true
                settings.allowFileAccess = true
                settings.allowContentAccess = true
                settings.cacheMode = WebSettings.LOAD_DEFAULT
                settings.useWideViewPort = true
                settings.loadWithOverviewMode = true
                settings.textZoom = 85

                webChromeClient = WebChromeClient()
                webViewClient = object : WebViewClient() {
                    override fun onPageFinished(view: WebView?, url: String?) {
                        super.onPageFinished(view, url)
                        try {
                            view?.evaluateJavascript(
                                """
                                try {
                                    var els = document.querySelectorAll('button, [role="button"], a, div');
                                    for (var i = 0; i < els.length; i++) {
                                        var txt = (els[i].innerText || els[i].textContent || '').trim();
                                        if (txt.indexOf('โหมดหน้าต่างลอย') !== -1 || txt.indexOf('Overlay') !== -1) {
                                            els[i].style.pointerEvents = 'auto';
                                            els[i].style.touchAction = 'manipulation';
                                            els[i].addEventListener('touchend', function(ev) {
                                                try {
                                                    if (typeof toggleOverlayMode === 'function') {
                                                        toggleOverlayMode();
                                                    }
                                                } catch (e) {}
                                            }, { passive: true });
                                        }
                                    }
                                } catch (e) {}
                                """.trimIndent(),
                                null
                            )
                        } catch (_: Throwable) {
                        }
                    }
                }

                setOnTouchListener { v, event ->
                    if (event.action == MotionEvent.ACTION_DOWN) {
                        v.requestFocus()
                    }
                    false
                }

                loadUrl("file:///android_asset/pangya_wind_calculator.html")
            }
            webView = wv

            container.addView(
                topBar,
                LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                )
            )
            container.addView(
                wv,
                LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    0,
                    1f
                )
            )

            val layoutFlag = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
            } else {
                @Suppress("DEPRECATION")
                WindowManager.LayoutParams.TYPE_PHONE
            }

            val params = WindowManager.LayoutParams(
                expandedWidth,
                expandedHeight,
                layoutFlag,
                buildWindowFlags(allowKeyboard = false),
                PixelFormat.TRANSLUCENT
            ).apply {
                gravity = Gravity.TOP or Gravity.END
                x = dp(12)
                y = dp(48)
            }
            layoutParams = params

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

            btnKeyboard.setOnClickListener {
                val lp = layoutParams ?: return@setOnClickListener
                isInputEnabled = !isInputEnabled
                lp.flags = buildWindowFlags(allowKeyboard = isInputEnabled)
                btnKeyboard.text = if (isInputEnabled) "พิมพ์: เปิด" else "พิมพ์: ปิด"
                btnKeyboard.setBackgroundColor(
                    if (isInputEnabled) Color.rgb(22, 163, 74) else Color.rgb(71, 85, 105)
                )
                try {
                    windowManager?.updateViewLayout(container, lp)
                    if (isInputEnabled) {
                        wv.requestFocus()
                    }
                } catch (_: Throwable) {
                }
            }

            btnCollapse.setOnClickListener {
                val lp = layoutParams ?: return@setOnClickListener
                isCollapsed = !isCollapsed
                if (isCollapsed) {
                    wv.visibility = View.GONE
                    lp.width = WindowManager.LayoutParams.WRAP_CONTENT
                    lp.height = WindowManager.LayoutParams.WRAP_CONTENT
                    btnCollapse.text = "ขยาย"
                } else {
                    wv.visibility = View.VISIBLE
                    lp.width = expandedWidth
                    lp.height = expandedHeight
                    btnCollapse.text = "ย่อ"
                }
                try {
                    windowManager?.updateViewLayout(container, lp)
                } catch (_: Throwable) {
                }
            }

            btnClose.setOnClickListener {
                stopSelf()
            }

            wm.addView(container, params)
        } catch (_: Throwable) {
            stopSelf()
        }
    }

    private fun buildWindowFlags(allowKeyboard: Boolean): Int {
        var flags = WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
        if (!allowKeyboard) {
            flags = flags or WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
        }
        return flags
    }

    private fun createMiniButton(label: String, bgColor: Int): Button {
        return Button(this).apply {
            text = label
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
            setBackgroundColor(bgColor)
            setPadding(dp(8), dp(2), dp(8), dp(2))
            minimumWidth = 0
            minWidth = 0
            minimumHeight = dp(28)
            minHeight = dp(28)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                marginStart = dp(4)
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
                .setContentText("วงกลมวัดองศา PangYa กำลังทำงาน")
                .setSmallIcon(android.R.drawable.ic_menu_compass)
                .build()
        } else {
            @Suppress("DEPRECATION")
            Notification.Builder(this)
                .setContentTitle("PangYa Wind Overlay")
                .setContentText("วงกลมวัดองศา PangYa กำลังทำงาน")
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
            webView?.destroy()
        } catch (_: Throwable) {
        }
        rootLayout = null
        webView = null
        layoutParams = null
    }
}
