package id.dstech.hintcatur

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast

class MainActivity : Activity() {

    private val reqCapture = 10

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= 33) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
        }

        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(48, 48, 48, 48)
        }
        layout.addView(TextView(this).apply {
            textSize = 16f
            text = """
                Hint Catur – alat latihan & analisis

                Cara pakai:
                1. Tekan "Mulai", izinkan tampil di atas aplikasi lain dan perekaman layar.
                2. Buka aplikasi catur (puzzle / lawan bot / analisis).
                3. Tombol "Area": seret jari dari sudut kiri-atas ke kanan-bawah papan.
                4. Saat posisi awal tampil, tekan "Kalibrasi" (sekali saja per tema papan).
                5. Atur "Putih/Hitam" sesuai sisi Anda di bawah layar.
                6. Tekan "Hint" saat giliran Anda.
            """.trimIndent()
        })
        layout.addView(Button(this).apply {
            text = "Mulai"
            setOnClickListener { start() }
        })
        layout.addView(Button(this).apply {
            text = "Berhenti"
            setOnClickListener { stopService(Intent(this@MainActivity, CaptureService::class.java)) }
        })
        setContentView(layout)
    }

    private fun start() {
        if (!Settings.canDrawOverlays(this)) {
            startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
            Toast.makeText(this, "Izinkan, lalu tekan Mulai lagi", Toast.LENGTH_LONG).show()
            return
        }
        val mpm = getSystemService(MediaProjectionManager::class.java)
        @Suppress("DEPRECATION")
        startActivityForResult(mpm.createScreenCaptureIntent(), reqCapture)
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == reqCapture && resultCode == RESULT_OK && data != null) {
            val i = Intent(this, CaptureService::class.java)
                .putExtra("code", resultCode)
                .putExtra("data", data)
            startForegroundService(i)
            moveTaskToBack(true)
        }
    }
}
