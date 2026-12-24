package com.driver.argocheck

import android.accessibilityservice.AccessibilityService
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.provider.Settings
import android.view.Display
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.core.graphics.toColorInt
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import java.text.NumberFormat
import java.util.Locale
import kotlin.coroutines.resume
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine

internal object ArgoDefaults {
    const val PREFS_NAME = "argo_prefs"
    const val HARGA_ENERGI = 10_000f
    const val EFISIENSI_ENERGI = 14.0f
    const val TARGET_BULANAN = 7_500_000f
    const val PENGELUARAN_HARIAN = 50_000f
    const val HARI_KERJA_BULAN = 25
    const val JAM_KERJA_HARI = 8.0f
    const val MIN_MARGIN_PER_KM = 2_000f
}

// =========================================================================
// 1. MESIN KALKULATOR & PARSER ORDERAN
// =========================================================================
object ArgoEngine {
    private const val MIN_VALID_FARE = 3_000.0
    private const val MIN_DISTANCE_KM = 0.1
    private const val MIN_EFFICIENCY = 0.1
    private const val AVG_SPEED_KMH = 24.0
    private const val MINUTES_PER_HOUR = 60.0
    private const val MIN_ESTIMATED_MINUTES = 3
    private const val MIN_HOURS_THRESHOLD = 0.05
    private const val CONSIDERATION_RATIO = 0.7

    data class EvalResult(
        val status: String,
        val colorHex: String,
        val marginBersih: Double,
        val biayaEnergi: Double,
        val marginPerKm: Double,
        val upahPerJam: Double,
        val totalJarak: Double,
        val menit: Int
    )

    data class EvalConfig(
        val hargaEnergi: Double = ArgoDefaults.HARGA_ENERGI.toDouble(),
        val efisiensi: Double = ArgoDefaults.EFISIENSI_ENERGI.toDouble(),
        val targetBulanan: Double = ArgoDefaults.TARGET_BULANAN.toDouble(),
        val pengeluaranHarian: Double = ArgoDefaults.PENGELUARAN_HARIAN.toDouble(),
        val hariKerja: Int = ArgoDefaults.HARI_KERJA_BULAN,
        val jamKerja: Double = ArgoDefaults.JAM_KERJA_HARI.toDouble(),
        val minMarginKm: Double = ArgoDefaults.MIN_MARGIN_PER_KM.toDouble()
    )

    private val fareRegex = Regex("""Rp\.?\s?([\d.,]+)""", RegexOption.IGNORE_CASE)
    private val kmRegex = Regex("""(\d+(?:[.,]\d+)?)\s?km(?!/)""", RegexOption.IGNORE_CASE)
    private val minRegex = Regex("""(\d+)\s?(?:mnt|menit|min)""", RegexOption.IGNORE_CASE)

    private fun parseFare(rawText: String): Double? {
        return fareRegex.findAll(rawText)
            .mapNotNull { match ->
                match.groupValues[1]
                    .replace(Regex("[.,]\\d{2}$"), "")
                    .replace(".", "")
                    .replace(",", "")
                    .toDoubleOrNull()
            }
            .firstOrNull { it >= MIN_VALID_FARE }
    }

    fun parseAndEvaluate(context: Context, rawText: String): EvalResult? {
        val prefs = context.getSharedPreferences(ArgoDefaults.PREFS_NAME, Context.MODE_PRIVATE)
        val config = EvalConfig(
            hargaEnergi = prefs.getFloat("hargaEnergi", ArgoDefaults.HARGA_ENERGI).toDouble(),
            efisiensi = prefs.getFloat("efisiensiEnergi", ArgoDefaults.EFISIENSI_ENERGI)
                .toDouble()
                .coerceAtLeast(MIN_EFFICIENCY),
            targetBulanan = prefs.getFloat("targetBulanan", ArgoDefaults.TARGET_BULANAN).toDouble(),
            pengeluaranHarian = prefs.getFloat(
                "pengeluaranHarian",
                ArgoDefaults.PENGELUARAN_HARIAN
            ).toDouble(),
            hariKerja = prefs.getInt("hariKerjaBulan", ArgoDefaults.HARI_KERJA_BULAN)
                .coerceAtLeast(1),
            jamKerja = prefs.getFloat("jamKerjaHari", ArgoDefaults.JAM_KERJA_HARI)
                .toDouble()
                .coerceAtLeast(1.0),
            minMarginKm = prefs.getFloat("minMarginPerKm", ArgoDefaults.MIN_MARGIN_PER_KM).toDouble()
        )
        return evaluate(rawText, config)
    }

    fun evaluate(rawText: String, config: EvalConfig = EvalConfig()): EvalResult? {
        val argo = parseFare(rawText)
        val kmList = kmRegex.findAll(rawText)
            .mapNotNull { it.groupValues[1].replace(",", ".").toDoubleOrNull() }
            .toList()
        if (argo == null || kmList.isEmpty()) {
            return null
        }

        val jemput = if (kmList.size >= 2) kmList[0] else 0.0
        val antar = if (kmList.size >= 2) kmList[1] else kmList[0]
        val totalJarak = (jemput + antar).coerceAtLeast(MIN_DISTANCE_KM)

        val menitParsed = minRegex.findAll(rawText)
            .mapNotNull { it.groupValues[1].toIntOrNull() }
            .sum()
        val menit = if (menitParsed > 0) {
            menitParsed
        } else {
            ((totalJarak / AVG_SPEED_KMH) * MINUTES_PER_HOUR)
                .toInt()
                .coerceAtLeast(MIN_ESTIMATED_MINUTES)
        }

        val efisiensi = config.efisiensi.coerceAtLeast(MIN_EFFICIENCY)
        val hariKerja = config.hariKerja.coerceAtLeast(1)
        val jamKerja = config.jamKerja.coerceAtLeast(1.0)

        val biayaEnergi = totalJarak * (config.hargaEnergi / efisiensi)
        val marginBersih = argo - biayaEnergi
        val marginPerKm = marginBersih / totalJarak
        val upahPerJam = marginBersih / (menit / MINUTES_PER_HOUR).coerceAtLeast(MIN_HOURS_THRESHOLD)

        val totalTargetHarian = (config.targetBulanan / hariKerja) + config.pengeluaranHarian
        val targetUpahJam = totalTargetHarian / jamKerja

        val (status, colorHex) = when {
            marginPerKm >= config.minMarginKm && upahPerJam >= targetUpahJam ->
                "✅ LAYAK" to "#1B5E20"
            marginPerKm >= config.minMarginKm * CONSIDERATION_RATIO ||
                upahPerJam >= targetUpahJam * CONSIDERATION_RATIO ->
                "⚠️ PERTIMBANGKAN" to "#E65100"
            else -> "❌ BONCOS" to "#B71C1C"
        }

        return EvalResult(
            status = status,
            colorHex = colorHex,
            marginBersih = marginBersih,
            biayaEnergi = biayaEnergi,
            marginPerKm = marginPerKm,
            upahPerJam = upahPerJam,
            totalJarak = totalJarak,
            menit = menit
        )
    }
}

// =========================================================================
// 2. SERVICE PEMBACA LAYAR + FALLBACK ML KIT OCR
// =========================================================================
class OrderAccessibilityService : AccessibilityService() {
    private val scope = CoroutineScope(Dispatchers.Default + SupervisorJob())
    private val ocrRecognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
    private var lastScan = 0L

    private val driverApps = setOf(
        "com.gojek.partner",
        "com.grabtaxi.driver2",
        "com.taxsee.driver",
        "sinet.startup.inDriver"
    )

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        val pkg = event?.packageName?.toString()
        val now = System.currentTimeMillis()
        val root = rootInActiveWindow
        val isReady = pkg in driverApps && now - lastScan >= SCAN_COOLDOWN_MS && root != null
        if (!isReady) return

        lastScan = now
        val texts = mutableListOf<String>()
        collectTexts(root, texts)
        val uiText = texts.joinToString(" | ")

        val directResult = ArgoEngine.parseAndEvaluate(this, uiText)
        if (directResult != null) {
            triggerOverlay(directResult)
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            scanViaOcr()
        }
    }

    private fun scanViaOcr() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return
        takeScreenshot(
            Display.DEFAULT_DISPLAY,
            mainExecutor,
            object : TakeScreenshotCallback {
                override fun onSuccess(res: ScreenshotResult) {
                    val bmp = Bitmap.wrapHardwareBuffer(res.hardwareBuffer, res.colorSpace)
                        ?.copy(Bitmap.Config.ARGB_8888, false)
                    res.hardwareBuffer.close()
                    if (bmp != null) {
                        scope.launch {
                            val ocrStr = runOcr(bmp)
                            bmp.recycle()
                            ArgoEngine.parseAndEvaluate(this@OrderAccessibilityService, ocrStr)
                                ?.let { triggerOverlay(it) }
                        }
                    }
                }

                override fun onFailure(errorCode: Int) = Unit
            }
        )
    }

    private suspend fun runOcr(bitmap: Bitmap): String = suspendCancellableCoroutine { cont ->
        ocrRecognizer.process(InputImage.fromBitmap(bitmap, 0))
            .addOnSuccessListener { cont.resume(it.text) }
            .addOnFailureListener { cont.resume("") }
    }

    private fun collectTexts(node: AccessibilityNodeInfo?, out: MutableList<String>) {
        if (node == null) return
        node.text?.toString()?.takeIf { it.isNotBlank() }?.let { out.add(it) }
        node.contentDescription?.toString()?.takeIf { it.isNotBlank() }?.let { out.add(it) }
        for (i in 0 until node.childCount) collectTexts(node.getChild(i), out)
    }

    private fun triggerOverlay(res: ArgoEngine.EvalResult) {
        val intent = Intent(this, FloatingOverlayService::class.java).apply {
            action = "SHOW_ARGO_BADGE"
            putExtra("STATUS", res.status)
            putExtra("COLOR", res.colorHex)
            putExtra("BERSIH", res.marginBersih)
            putExtra("ENERGI", res.biayaEnergi)
            putExtra("PER_KM", res.marginPerKm)
            putExtra("PER_JAM", res.upahPerJam)
            putExtra("JARAK", res.totalJarak)
            putExtra("MENIT", res.menit)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            ContextCompat.startForegroundService(this, intent)
        } else {
            startService(intent)
        }
    }

    override fun onInterrupt() = Unit

    override fun onDestroy() {
        super.onDestroy()
        scope.cancel()
        ocrRecognizer.close()
    }

    companion object {
        private const val SCAN_COOLDOWN_MS = 1200L
    }
}

// =========================================================================
// 3. FLOATING WIDGET OVERLAY SERVICE
// =========================================================================
class FloatingOverlayService : Service() {
    private lateinit var wm: WindowManager
    private lateinit var badgeLayout: LinearLayout
    private lateinit var tvTitle: TextView
    private lateinit var tvMetrics: TextView
    private lateinit var tvSub: TextView
    private var isOverlayAdded = false
    private val handler = Handler(Looper.getMainLooper())
    private val hideTask = Runnable { badgeLayout.visibility = View.GONE }

    override fun onCreate() {
        super.onCreate()
        startForegroundNotification()

        wm = getSystemService(WINDOW_SERVICE) as WindowManager
        badgeLayout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(BADGE_PAD_H, BADGE_PAD_V, BADGE_PAD_H, BADGE_PAD_V)
            visibility = View.GONE
            setOnClickListener { visibility = View.GONE }
        }
        tvTitle = TextView(this).apply {
            setTextColor(Color.WHITE)
            textSize = TITLE_TEXT_SIZE_SP
            setTypeface(null, Typeface.BOLD)
        }
        tvMetrics = TextView(this).apply {
            setTextColor(Color.WHITE)
            textSize = METRICS_TEXT_SIZE_SP
        }
        tvSub = TextView(this).apply {
            setTextColor(Color.LTGRAY)
            textSize = SUB_TEXT_SIZE_SP
        }

        badgeLayout.addView(tvTitle)
        badgeLayout.addView(tvMetrics)
        badgeLayout.addView(tvSub)

        val overlayType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            WindowManager.LayoutParams.TYPE_PHONE
        }
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            overlayType,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            y = OVERLAY_OFFSET_Y
        }
        if (Settings.canDrawOverlays(this)) {
            wm.addView(badgeLayout, params)
            isOverlayAdded = true
        } else {
            stopSelf()
        }
    }

    private fun startForegroundNotification() {
        val channelId = "argocheck_channel"
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                channelId,
                "ArgoCheck",
                NotificationManager.IMPORTANCE_LOW
            )
            getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }
        val notif = NotificationCompat.Builder(this, channelId)
            .setContentTitle("ArgoCheck Siaga")
            .setContentText("Membaca kelayakan order masuk secara otomatis")
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .build()
        startForeground(1, notif)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == "SHOW_ARGO_BADGE" && isOverlayAdded) {
            val locale = Locale("id", "ID")
            val fmt = NumberFormat.getInstance(locale).apply { maximumFractionDigits = 0 }
            val status = intent.getStringExtra("STATUS") ?: ""
            val color = intent.getStringExtra("COLOR") ?: "#1B5E20"
            val bersih = intent.getDoubleExtra("BERSIH", 0.0)
            val energi = intent.getDoubleExtra("ENERGI", 0.0)
            val perKm = intent.getDoubleExtra("PER_KM", 0.0)
            val perJam = intent.getDoubleExtra("PER_JAM", 0.0)
            val jarak = intent.getDoubleExtra("JARAK", 0.0)
            val menit = intent.getIntExtra("MENIT", 0)

            badgeLayout.setBackgroundColor(color.toColorInt())
            tvTitle.text = "$status • Bersih Rp${fmt.format(bersih)}"
            tvMetrics.text = "Rp${fmt.format(perKm)}/km  |  Rp${fmt.format(perJam)}/jam"
            val jarakFormatted = String.format(locale, "%.1f", jarak)
            tvSub.text = "Jarak $jarakFormatted km (~$menit mnt) • Energi Rp${fmt.format(energi)}"

            badgeLayout.visibility = View.VISIBLE
            handler.removeCallbacks(hideTask)
            handler.postDelayed(hideTask, BADGE_AUTO_HIDE_MS)
        }
        return START_STICKY
    }

    override fun onDestroy() {
        super.onDestroy()
        handler.removeCallbacks(hideTask)
        if (isOverlayAdded) {
            wm.removeView(badgeLayout)
            isOverlayAdded = false
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        private const val BADGE_PAD_H = 36
        private const val BADGE_PAD_V = 24
        private const val TITLE_TEXT_SIZE_SP = 15f
        private const val METRICS_TEXT_SIZE_SP = 13f
        private const val SUB_TEXT_SIZE_SP = 11f
        private const val OVERLAY_OFFSET_Y = 100
        private const val BADGE_AUTO_HIDE_MS = 10_000L
    }
}
