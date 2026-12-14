package com.pangya.windoverlay

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.widget.Button
import android.widget.LinearLayout
import android.widget.Toast

class MainActivity : Activity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        try {
            val layout = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(48, 80, 48, 48)
            }

            val btnStart = Button(this).apply {
                text = "เปิดวงกลมวัดองศาลอยทับหน้าจอ (Start Overlay)"
                setOnClickListener { handleStartOverlay() }
            }

            val btnStop = Button(this).apply {
                text = "ปิดหน้าต่างลอย (Stop Overlay)"
                setOnClickListener { handleStopOverlay() }
            }

            layout.addView(btnStart)
            layout.addView(btnStop)
            setContentView(layout)
        } catch (e: Exception) {
            Toast.makeText(this, "เกิดข้อผิดพลาด: ${e.message}", Toast.LENGTH_LONG).show()
        }
    }

    private fun handleStartOverlay() {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && !Settings.canDrawOverlays(this)) {
                Toast.makeText(
                    this,
                    "กรุณาเปิดสิทธิ์ 'ปรากฏด้านบน' (Display over other apps)",
                    Toast.LENGTH_LONG
                ).show()
                startActivity(
                    Intent(
                        Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                        Uri.parse("package:$packageName")
                    )
                )
                return
            }

            val serviceIntent = Intent(this, OverlayService::class.java)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                startForegroundService(serviceIntent)
            } else {
                startService(serviceIntent)
            }
            moveTaskToBack(true)
        } catch (e: Exception) {
            Toast.makeText(this, "เปิด Overlay ไม่สำเร็จ: ${e.message}", Toast.LENGTH_LONG).show()
        }
    }

    private fun handleStopOverlay() {
        try {
            stopService(Intent(this, OverlayService::class.java))
        } catch (e: Exception) {
            Toast.makeText(this, "ปิด Overlay ไม่สำเร็จ: ${e.message}", Toast.LENGTH_SHORT).show()
        }
    }
}
