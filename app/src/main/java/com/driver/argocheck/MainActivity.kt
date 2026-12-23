package com.driver.argocheck

import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.graphics.Typeface
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.text.InputType
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.content.edit
import androidx.core.net.toUri

class MainActivity : AppCompatActivity() {

    private data class FormInputs(
        val hargaEnergi: EditText,
        val efisiensi: EditText,
        val targetBulanan: EditText,
        val pengeluaranHarian: EditText,
        val hariKerja: EditText,
        val jamKerja: EditText,
        val minMarginKm: EditText
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val prefs = getSharedPreferences(ArgoDefaults.PREFS_NAME, Context.MODE_PRIVATE)
        val scroll = ScrollView(this)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(ROOT_PADDING_H, ROOT_PADDING_TOP, ROOT_PADDING_H, ROOT_PADDING_BOTTOM)
        }
        scroll.addView(root)

        val inputs = buildSettingsForm(root, prefs)
        root.addView(buildSaveButton(prefs, inputs))
        buildServiceControls(root)

        setContentView(scroll)
    }

    private fun buildSettingsForm(root: LinearLayout, prefs: SharedPreferences): FormInputs {
        addTitle(root, "1. Profil Energi Kendaraan")
        val etHargaEnergi = addInput(
            root,
            "Harga BBM (Rp/L) atau Listrik (Rp/kWh)",
            prefs.getFloat("hargaEnergi", ArgoDefaults.HARGA_ENERGI).toInt().toString()
        )
        val etEfisiensi = addInput(
            root,
            "Konsumsi (km/L atau km/kWh)",
            prefs.getFloat("efisiensiEnergi", ArgoDefaults.EFISIENSI_ENERGI).toString(),
            isDecimal = true
        )

        addTitle(root, "2. Target Keuangan & Pengeluaran")
        val etTargetBulanan = addInput(
            root,
            "Target Bersih Bulanan (Rp)",
            prefs.getFloat("targetBulanan", ArgoDefaults.TARGET_BULANAN).toLong().toString()
        )
        val etPengeluaranHarian = addInput(
            root,
            "Pengeluaran Harian: Makan/Kopi/Kuota (Rp)",
            prefs.getFloat("pengeluaranHarian", ArgoDefaults.PENGELUARAN_HARIAN).toLong().toString()
        )
        val etHariKerja = addInput(
            root,
            "Hari Kerja per Bulan (Hari)",
            prefs.getInt("hariKerjaBulan", ArgoDefaults.HARI_KERJA_BULAN).toString()
        )
        val etJamKerja = addInput(
            root,
            "Jam Kerja per Hari (Jam)",
            prefs.getFloat("jamKerjaHari", ArgoDefaults.JAM_KERJA_HARI).toString(),
            isDecimal = true
        )
        val etMinMarginKm = addInput(
            root,
            "Batas Minimal Margin per Km (Rp)",
            prefs.getFloat("minMarginPerKm", ArgoDefaults.MIN_MARGIN_PER_KM).toInt().toString()
        )

        return FormInputs(
            hargaEnergi = etHargaEnergi,
            efisiensi = etEfisiensi,
            targetBulanan = etTargetBulanan,
            pengeluaranHarian = etPengeluaranHarian,
            hariKerja = etHariKerja,
            jamKerja = etJamKerja,
            minMarginKm = etMinMarginKm
        )
    }

    private fun buildSaveButton(prefs: SharedPreferences, inputs: FormInputs): Button {
        return Button(this).apply {
            text = "Simpan Pengaturan"
            setOnClickListener {
                saveSettings(prefs, inputs)
                Toast.makeText(this@MainActivity, "Pengaturan disimpan!", Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun saveSettings(prefs: SharedPreferences, inputs: FormInputs) {
        prefs.edit {
            putFloat(
                "hargaEnergi",
                inputs.hargaEnergi.text.toString().toFloatOrNull() ?: ArgoDefaults.HARGA_ENERGI
            )
            putFloat(
                "efisiensiEnergi",
                inputs.efisiensi.text.toString().toFloatOrNull() ?: ArgoDefaults.EFISIENSI_ENERGI
            )
            putFloat(
                "targetBulanan",
                inputs.targetBulanan.text.toString().toFloatOrNull() ?: ArgoDefaults.TARGET_BULANAN
            )
            putFloat(
                "pengeluaranHarian",
                inputs.pengeluaranHarian.text.toString().toFloatOrNull()
                    ?: ArgoDefaults.PENGELUARAN_HARIAN
            )
            putInt(
                "hariKerjaBulan",
                inputs.hariKerja.text.toString().toIntOrNull() ?: ArgoDefaults.HARI_KERJA_BULAN
            )
            putFloat(
                "jamKerjaHari",
                inputs.jamKerja.text.toString().toFloatOrNull() ?: ArgoDefaults.JAM_KERJA_HARI
            )
            putFloat(
                "minMarginPerKm",
                inputs.minMarginKm.text.toString().toFloatOrNull() ?: ArgoDefaults.MIN_MARGIN_PER_KM
            )
        }
    }

    private fun buildServiceControls(root: LinearLayout) {
        addTitle(root, "3. Aktivasi Izin & Layanan")
        root.addView(buildOverlayButton())
        root.addView(buildAccessibilityButton())
        root.addView(buildStartServiceButton())
    }

    private fun buildOverlayButton(): Button {
        return Button(this).apply {
            text = "1. Izinkan Tampil di Atas Aplikasi Lain"
            setOnClickListener {
                if (!Settings.canDrawOverlays(this@MainActivity)) {
                    startActivity(
                        Intent(
                            Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                            "package:$packageName".toUri()
                        )
                    )
                } else {
                    Toast.makeText(
                        this@MainActivity,
                        "Izin Overlay sudah aktif",
                        Toast.LENGTH_SHORT
                    ).show()
                }
            }
        }
    }

    private fun buildAccessibilityButton(): Button {
        return Button(this).apply {
            text = "2. Aktifkan Pembaca Layar (Accessibility)"
            setOnClickListener {
                startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
            }
        }
    }

    private fun buildStartServiceButton(): Button {
        return Button(this).apply {
            text = "3. Mulai Siaga Floating Widget"
            setOnClickListener {
                if (!Settings.canDrawOverlays(this@MainActivity)) {
                    Toast.makeText(
                        this@MainActivity,
                        "Aktifkan izin Overlay dulu!",
                        Toast.LENGTH_LONG
                    ).show()
                } else {
                    val intent = Intent(this@MainActivity, FloatingOverlayService::class.java)
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                        ContextCompat.startForegroundService(this@MainActivity, intent)
                    } else {
                        startService(intent)
                    }
                    Toast.makeText(
                        this@MainActivity,
                        "ArgoCheck Aktif & Siaga!",
                        Toast.LENGTH_SHORT
                    ).show()
                }
            }
        }
    }

    private fun addTitle(root: LinearLayout, text: String) {
        root.addView(
            TextView(this).apply {
                this.text = text
                textSize = TITLE_SIZE_SP
                setPadding(0, TITLE_PADDING_TOP, 0, TITLE_PADDING_BOTTOM)
                setTypeface(null, Typeface.BOLD)
            }
        )
    }

    private fun addInput(
        root: LinearLayout,
        hint: String,
        defaultVal: String,
        isDecimal: Boolean = false
    ): EditText {
        val tv = TextView(this).apply {
            text = hint
            textSize = LABEL_SIZE_SP
        }
        val et = EditText(this).apply {
            setText(defaultVal)
            inputType = if (isDecimal) {
                InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL
            } else {
                InputType.TYPE_CLASS_NUMBER
            }
        }
        root.addView(tv)
        root.addView(et)
        return et
    }

    companion object {
        private const val ROOT_PADDING_H = 48
        private const val ROOT_PADDING_TOP = 48
        private const val ROOT_PADDING_BOTTOM = 64
        private const val TITLE_SIZE_SP = 18f
        private const val TITLE_PADDING_TOP = 24
        private const val TITLE_PADDING_BOTTOM = 12
        private const val LABEL_SIZE_SP = 13f
    }
}
