package com.driver.argocheck

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class ArgoEngineTest {

    @Test
    fun `evaluate returns LAYAK for profitable order`() {
        val result = ArgoEngine.evaluate("Order Masuk | Rp 30.000 | 1.0 km | 4.0 km | 15 mnt")
        assertNotNull(result)
        assertEquals("✅ LAYAK", result?.status)
        assertEquals(EXPECTED_TOTAL_KM, result?.totalJarak ?: 0.0, DELTA)
        assertEquals(EXPECTED_MINUTES, result?.menit)
    }

    @Test
    fun `evaluate parses Rp with dot and decimal cents correctly`() {
        val result = ArgoEngine.evaluate("Tarif Rp. 15.000,00 jarak 3,0 km waktu 12 menit")
        assertNotNull(result)
        val expectedEnergy = EXPECTED_DISTANCE_3_KM * (HARGA_ENERGI / EFISIENSI)
        val expectedNet = EXPECTED_FARE_15K - expectedEnergy
        assertEquals(expectedNet, result?.marginBersih ?: 0.0, DELTA)
    }

    @Test
    fun `evaluate skips small promo fare and picks valid order fare`() {
        val result = ArgoEngine.evaluate("Diskon Rp 2.000 | Total Rp 22.000 | 4.0 km | 10 min")
        assertNotNull(result)
        assertEquals(EXPECTED_DISTANCE_4_KM, result?.totalJarak ?: 0.0, DELTA)
        assertEquals("✅ LAYAK", result?.status)
    }

    @Test
    fun `evaluate ignores speed units like km per jam`() {
        val result = ArgoEngine.evaluate("Rp 20.000 | Kec 40 km/jam | Jarak 3.5 km | 10 mnt")
        assertNotNull(result)
        assertEquals(EXPECTED_DISTANCE_3_5_KM, result?.totalJarak ?: 0.0, DELTA)
    }

    @Test
    fun `evaluate returns BONCOS for low fare long distance`() {
        val result = ArgoEngine.evaluate("Rp 8.000 | 2.0 km | 8.0 km | 30 mnt")
        assertNotNull(result)
        assertEquals("❌ BONCOS", result?.status)
    }

    @Test
    fun `evaluate parses Grab Driver multiline Rp format accurately`() {
        val grabText = "Rp\n22.800\nNet earnings\nGrabCar XL\nJava Paragon\n0.84 km\nTunjungan Plaza 1\n6.15 km"
        val result = ArgoEngine.evaluate(grabText)
        assertNotNull(result)
        assertEquals(EXPECTED_GRAB_KM, result?.totalJarak ?: 0.0, DELTA)
        val expectedEnergy = EXPECTED_GRAB_KM * (HARGA_ENERGI / EFISIENSI)
        val expectedNet = EXPECTED_GRAB_FARE - expectedEnergy
        assertEquals(expectedNet, result?.marginBersih ?: 0.0, DELTA)
    }

    @Test
    fun `evaluate returns null when fare or distance is missing`() {
        assertNull(ArgoEngine.evaluate("Tidak ada nominal atau jarak"))
        assertNull(ArgoEngine.evaluate("Rp 15.000 tanpa jarak"))
        assertNull(ArgoEngine.evaluate("5.0 km tanpa tarif"))
    }

    companion object {
        private const val DELTA = 0.01
        private const val EXPECTED_TOTAL_KM = 5.0
        private const val EXPECTED_MINUTES = 15
        private const val EXPECTED_DISTANCE_3_KM = 3.0
        private const val EXPECTED_DISTANCE_4_KM = 4.0
        private const val EXPECTED_DISTANCE_3_5_KM = 3.5
        private const val EXPECTED_GRAB_KM = 6.99
        private const val EXPECTED_FARE_15K = 15_000.0
        private const val EXPECTED_GRAB_FARE = 22_800.0
        private const val HARGA_ENERGI = 10_000.0
        private const val EFISIENSI = 14.0
    }
}
