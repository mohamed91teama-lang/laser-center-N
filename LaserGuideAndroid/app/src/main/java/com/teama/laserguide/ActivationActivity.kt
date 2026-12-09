package com.teama.laserguide

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.teama.laserguide.databinding.ActivityActivationBinding

class ActivationActivity : AppCompatActivity() {

    private lateinit var binding: ActivityActivationBinding

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        if (LicenseManager.isActivated(this)) {
            openMain()
            return
        }

        binding = ActivityActivationBinding.inflate(layoutInflater)
        setContentView(binding.root)

        val hwid = LicenseManager.getHwid(this)
        binding.tvHwid.text = hwid

        binding.btnCopyHwid.setOnClickListener {
            val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            clipboard.setPrimaryClip(ClipData.newPlainText("HWID", hwid))
            Toast.makeText(this, "تم نسخ المعرف", Toast.LENGTH_SHORT).show()
        }

        binding.btnActivate.setOnClickListener {
            val serial = binding.etSerial.text.toString().trim()
            if (serial.isEmpty()) {
                binding.tvStatus.text = "⚠ أدخل السيريال أولاً"
                return@setOnClickListener
            }
            if (LicenseManager.verifySerial(this, serial)) {
                LicenseManager.saveSerial(this, serial)
                Toast.makeText(this, "✓ تم التفعيل بنجاح", Toast.LENGTH_SHORT).show()
                openMain()
            } else {
                binding.tvStatus.text = "✗ السيريال غير صحيح — تأكد إنه مطابق لجهازك"
            }
        }
    }

    private fun openMain() {
        startActivity(Intent(this, MainActivity::class.java))
        finish()
    }
}
