package id.dstech.hintcatur

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.graphics.Rect
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.Image
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.Looper
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import java.io.File
import java.util.concurrent.Executors

class CaptureService : Service() {

    private lateinit var wm: WindowManager
    private var projection: MediaProjection? = null
    private var display: VirtualDisplay? = null
    private var reader: ImageReader? = null
    private val ui = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor()
    private lateinit var imgThread: HandlerThread

    @Volatile private var latest: Image? = null
    private val imgLock = Any()

    private var engine: Engine? = null
    private lateinit var boardReader: BoardReader
    private var area: Rect? = null
    private var whiteBottom = true

    private lateinit var panel: LinearLayout
    private lateinit var info: TextView
    private var hintView: HintView? = null
    private var selectView: AreaSelectView? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (projection != null) return START_NOT_STICKY
        startForegroundNotif()

        val code = intent?.getIntExtra("code", 0) ?: 0
        @Suppress("DEPRECATION")
        val data: Intent = intent?.getParcelableExtra("data") ?: run { stopSelf(); return START_NOT_STICKY }
        wm = getSystemService(WindowManager::class.java)
        boardReader = BoardReader(File(filesDir, "templates.bin"))
        loadPrefs()

        projection = getSystemService(MediaProjectionManager::class.java).getMediaProjection(code, data)
        projection!!.registerCallback(object : MediaProjection.Callback() {
            override fun onStop() { stopSelf() }
        }, ui)
        setupCapture()
        showPanel()

        worker.execute {
            engine = runCatching { Engine(this) }.getOrElse { e -> say("Engine gagal: ${e.message}"); null }
        }
        return START_NOT_STICKY
    }

    private fun startForegroundNotif() {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel("hint", "Hint Catur", NotificationManager.IMPORTANCE_LOW))
        val n = Notification.Builder(this, "hint")
            .setContentTitle("Hint Catur aktif")
            .setContentText("Membaca papan saat Anda menekan Hint")
            .setSmallIcon(android.R.drawable.ic_menu_view)
            .build()
        startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)
    }

    @SuppressLint("WrongConstant")
    private fun setupCapture() {
        val b = wm.currentWindowMetrics.bounds
        val dpi = resources.displayMetrics.densityDpi
        imgThread = HandlerThread("img").also { it.start() }
        reader = ImageReader.newInstance(b.width(), b.height(), PixelFormat.RGBA_8888, 3)
        reader!!.setOnImageAvailableListener({ r ->
            val img = r.acquireLatestImage() ?: return@setOnImageAvailableListener
            synchronized(imgLock) { latest?.close(); latest = img }
        }, Handler(imgThread.looper))
        display = projection!!.createVirtualDisplay(
            "hint", b.width(), b.height(), dpi,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, reader!!.surface, null, null
        )
    }

    private fun grab(): Bitmap? = synchronized(imgLock) {
        val img = latest ?: return null
        val plane = img.planes[0]
        val pxStride = plane.pixelStride; val rowStride = plane.rowStride
        val w = img.width; val h = img.height
        // Salin baris per baris: buffer bisa lebih pendek dari rowStride*h (baris terakhir tanpa padding)
        val buf = plane.buffer
        val px = IntArray(w * h)
        for (y in 0 until h) {
            var off = y * rowStride
            for (x in 0 until w) {
                val r = buf.get(off).toInt() and 255
                val g = buf.get(off + 1).toInt() and 255
                val b = buf.get(off + 2).toInt() and 255
                px[y * w + x] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
                off += pxStride
            }
        }
        Bitmap.createBitmap(px, w, h, Bitmap.Config.ARGB_8888)
    }

    /** Pastikan area papan berada di dalam gambar layar. */
    private fun clampArea(a: Rect, bmp: Bitmap): Rect? {
        val l = a.left.coerceIn(0, bmp.width - 1)
        val t = a.top.coerceIn(0, bmp.height - 1)
        val side = minOf(a.width(), bmp.width - l, bmp.height - t)
        return if (side < 64) null else Rect(l, t, l + side, t + side)
    }

    /** Jalankan di thread kerja; error ditampilkan di panel, bukan membuat aplikasi berhenti. */
    private fun safe(block: () -> Unit) = worker.execute {
        try { block() } catch (e: Throwable) { say("Error: ${e.javaClass.simpleName}: ${e.message}") }
    }

    /** Sembunyikan overlay, tunggu frame baru, lalu ambil gambar layar. */
    private fun captureThen(block: (Bitmap) -> Unit) {
        panel.visibility = View.INVISIBLE
        hintView?.let { runCatching { wm.removeView(it) }; hintView = null }
        ui.postDelayed({
            val bmp = grab()
            panel.visibility = View.VISIBLE
            if (bmp == null) say("Belum ada gambar layar, coba lagi") else block(bmp)
        }, 350)
    }

    // ---------------- Panel kontrol mengambang ----------------

    @SuppressLint("ClickableViewAccessibility", "SetTextI18n")
    private fun showPanel() {
        panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(0xDD222222.toInt())
            setPadding(8, 8, 8, 8)
        }
        val handle = TextView(this).apply { text = "♞ geser"; setTextColor(-1); textSize = 14f; gravity = Gravity.CENTER }
        info = TextView(this).apply { setTextColor(0xFF69F0AE.toInt()); textSize = 13f; maxWidth = 380 }
        fun btn(t: String, f: (Button) -> Unit) = Button(this).apply {
            text = t; textSize = 12f; minHeight = 0; minimumHeight = 0; setOnClickListener { f(this) }
        }
        panel.addView(handle)
        panel.addView(btn("Hint") { hint() })
        panel.addView(btn("Kalibrasi") { calibrate() })
        panel.addView(btn(if (whiteBottom) "Saya: Putih" else "Saya: Hitam") { b ->
            whiteBottom = !whiteBottom; savePrefs()
            b.text = if (whiteBottom) "Saya: Putih" else "Saya: Hitam"
        })
        panel.addView(btn("Tutup") { stopSelf() })
        panel.addView(info)

        val lp = overlayParams(WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE).apply { gravity = Gravity.TOP or Gravity.START; x = 0; y = 200 }
        var dx = 0f; var dy = 0f
        handle.setOnTouchListener { _, e ->
            when (e.action) {
                MotionEvent.ACTION_DOWN -> { dx = lp.x - e.rawX; dy = lp.y - e.rawY }
                MotionEvent.ACTION_MOVE -> { lp.x = (e.rawX + dx).toInt(); lp.y = (e.rawY + dy).toInt(); wm.updateViewLayout(panel, lp) }
            }
            true
        }
        wm.addView(panel, lp)
        say(if (!boardReader.calibrated) "Buka posisi awal, tekan Kalibrasi" else "Siap")
    }

    private fun overlayParams(w: Int, h: Int, flags: Int) = WindowManager.LayoutParams(
        w, h, WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
        flags or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
        PixelFormat.TRANSLUCENT
    )

    private fun selectArea() {
        if (selectView != null) return
        val v = AreaSelectView(this) { r ->
            area = r; savePrefs()
            selectView?.let { wm.removeView(it) }; selectView = null
            say("Area disimpan. Sekarang Kalibrasi di posisi awal.")
        }
        selectView = v
        wm.addView(v, overlayParams(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT, 0)
            .apply { gravity = Gravity.TOP or Gravity.START })
    }

    /** Cari papan otomatis di screenshot. */
    private fun locate(bmp: Bitmap): Rect? {
        val found = BoardFinder.find(bmp) ?: return null
        area = found; savePrefs()
        return clampArea(found, bmp)
    }

    private fun calibrate() {
        say("Mencari papan…")
        captureThen { bmp ->
            safe {
                val ca = locate(bmp) ?: return@safe say("Papan catur tidak ditemukan di layar")
                boardReader.calibrate(bmp, ca, whiteBottom)
                say("Kalibrasi selesai ✓")
            }
        }
    }

    private fun hint() {
        if (!boardReader.calibrated) return say("Kalibrasi dulu di posisi awal")
        val eng = engine ?: return say("Engine belum siap")
        say("Menghitung…")
        captureThen { bmp ->
            safe {
                val ca = locate(bmp) ?: return@safe say("Papan catur tidak ditemukan di layar")
                val board = boardReader.read(bmp, ca, whiteBottom)
                val flat = board.joinToString("") { String(it) }
                if (flat.count { it == 'K' } != 1 || flat.count { it == 'k' } != 1) {
                    say("Papan tidak terbaca jelas. Coba Kalibrasi ulang."); return@safe
                }
                val fen = boardReader.toFen(board, whiteToMove = whiteBottom)
                val (mv, score) = runCatching { eng.best(fen) }.getOrElse { say("Engine error"); return@safe }
                if (mv == "(none)") { say("Tidak ada langkah (skak mat/remis)"); return@safe }
                ui.post { showHint(mv, score, ca) }
            }
        }
    }

    @SuppressLint("SetTextI18n")
    private fun showHint(mv: String, score: String, a: Rect) {
        // konversi kotak UCI (mis. e2) ke baris/kolom di layar
        fun sq(s: String): Pair<Int, Int> {
            val file = s[0] - 'a'; val rank = s[1] - '1'
            return if (whiteBottom) (7 - rank) to file else rank to (7 - file)
        }
        val v = HintView(this).apply { from = sq(mv.substring(0, 2)); to = sq(mv.substring(2, 4)) }
        val lp = overlayParams(a.width(), a.height(),
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE)
            .apply { gravity = Gravity.TOP or Gravity.START; x = a.left; y = a.top }
        hintView?.let { runCatching { wm.removeView(it) } }
        hintView = v
        wm.addView(v, lp)
        info.text = "Terbaik: $mv  ($score)"
        ui.postDelayed({ if (hintView === v) { runCatching { wm.removeView(v) }; hintView = null } }, 6000)
    }

    private fun say(msg: String) {
        ui.post {
            if (::info.isInitialized) info.text = msg else Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
        }
    }

    private fun loadPrefs() {
        val p = getSharedPreferences("hint", MODE_PRIVATE)
        whiteBottom = p.getBoolean("wb", true)
        if (p.contains("l")) area = Rect(p.getInt("l", 0), p.getInt("t", 0), p.getInt("r", 0), p.getInt("b", 0))
    }

    private fun savePrefs() {
        val e = getSharedPreferences("hint", MODE_PRIVATE).edit().putBoolean("wb", whiteBottom)
        area?.let { e.putInt("l", it.left).putInt("t", it.top).putInt("r", it.right).putInt("b", it.bottom) }
        e.apply()
    }

    override fun onDestroy() {
        runCatching { wm.removeView(panel) }
        hintView?.let { runCatching { wm.removeView(it) } }
        selectView?.let { runCatching { wm.removeView(it) } }
        display?.release(); reader?.close(); projection?.stop()
        synchronized(imgLock) { latest?.close(); latest = null }
        if (::imgThread.isInitialized) imgThread.quitSafely()
        worker.execute { engine?.close() }; worker.shutdown()
        super.onDestroy()
    }
}
