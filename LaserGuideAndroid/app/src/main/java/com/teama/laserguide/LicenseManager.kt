package com.teama.laserguide

import android.annotation.SuppressLint
import android.content.Context
import android.provider.Settings
import java.security.MessageDigest
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

object LicenseManager {
    private const val SECRET_KEY = "xK9mP2vL7nQ4wR8tY3uJ6aB1cD5eF0gH_laser_2025_secret"
    private const val PREF_NAME = "laser_guide_license"
    private const val KEY_SERIAL = "saved_serial"

    @SuppressLint("HardwareIds")
    fun getHwid(context: Context): String {
        val androidId = Settings.Secure.getString(
            context.contentResolver,
            Settings.Secure.ANDROID_ID
        ) ?: "unknown_device"
        val raw = "android:$androidId"
        val digest = MessageDigest.getInstance("SHA-256").digest(raw.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }.take(32)
    }

    fun generateSerial(hwid: String): String {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(SECRET_KEY.toByteArray(Charsets.UTF_8), "HmacSHA256"))
        val digest = mac.doFinal(hwid.toByteArray(Charsets.UTF_8))
        val hex = digest.joinToString("") { "%02X".format(it) }.take(20)
        return hex.chunked(4).joinToString("-")
    }

    fun verifySerial(context: Context, serial: String): Boolean {
        val clean = serial.replace("-", "").replace(" ", "").uppercase()
        if (clean.length != 20) return false
        val expected = generateSerial(getHwid(context)).replace("-", "")
        return MessageDigest.isEqual(clean.toByteArray(), expected.toByteArray())
    }

    fun saveSerial(context: Context, serial: String) {
        context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_SERIAL, serial)
            .apply()
    }

    fun isActivated(context: Context): Boolean {
        val saved = context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            .getString(KEY_SERIAL, null) ?: return false
        return verifySerial(context, saved)
    }
}
