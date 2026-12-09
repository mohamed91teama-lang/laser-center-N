package com.teama.laserguide

import android.graphics.Bitmap
import android.hardware.usb.UsbDevice
import android.os.Bundle
import android.view.SurfaceHolder
import android.view.View
import android.widget.SeekBar
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.herohan.uvcapp.CameraHelper
import com.herohan.uvcapp.ICameraHelper
import com.serenegiant.usb.IFrameCallback
import com.serenegiant.usb.UVCCamera
import com.teama.laserguide.databinding.ActivityMainBinding
import java.util.concurrent.Executors

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private lateinit var settingsManager: SettingsManager
    private lateinit var currentSettings: LaserSettings

    private var cameraHelper: ICameraHelper? = null
    private var settingsVisible = false
    private val processingExecutor = Executors.newSingleThreadExecutor()

    @Volatile
    private var isProcessing = false

    private val stateCallback = object : ICameraHelper.StateCallback {
        override fun onAttach(device: UsbDevice) {
            cameraHelper?.selectDevice(device)
        }

        override fun onDeviceOpen(device: UsbDevice, isFirstOpen: Boolean) {
            cameraHelper?.openCamera()
        }

        override fun onCameraOpen(device: UsbDevice) {
            val helper = cameraHelper ?: return
            val previewSize = helper.previewSize
            val w = previewSize?.width ?: 640
            val h = previewSize?.height ?: 480

            runOnUiThread {
                binding.tvCameraStatus.visibility = View.GONE
            }

            if (binding.cameraSurfaceView.holder.surface.isValid) {
                helper.addSurface(binding.cameraSurfaceView.holder.surface, false)
            }
            helper.startPreview()

            helper.setFrameCallback(IFrameCallback { frame ->
                if (isProcessing) return@IFrameCallback
                isProcessing = true
                val copyBuf = ByteArray(frame.remaining())
                frame.get(copyBuf)

                processingExecutor.execute {
                    try {
                        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                        bmp.copyPixelsFromBuffer(java.nio.ByteBuffer.wrap(copyBuf))
                        val result = LaserProcessor.process(bmp, currentSettings)
                        runOnUiThread {
                            binding.ivProcessed.setImageBitmap(result.overlayBitmap)
                            binding.ivMaskPreview.setImageBitmap(result.maskBitmap)
                            binding.tvLiveInfo.text = result.liveText
                        }
                    } catch (_: Exception) {
                    } finally {
                        isProcessing = false
                    }
                }
            }, UVCCamera.PIXEL_FORMAT_RGBX)
        }

        override fun onCameraClose(device: UsbDevice) {
            runOnUiThread {
                binding.tvCameraStatus.visibility = View.VISIBLE
                binding.tvCameraStatus.text = if (currentSettings.lang == "ar")
                    "تم فصل الكاميرا (OTG)" else "USB OTG Camera Disconnected"
            }
        }

        override fun onDeviceClose(device: UsbDevice) {}
        override fun onDetach(device: UsbDevice) {}
        override fun onCancel(device: UsbDevice) {}
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        settingsManager = SettingsManager(this)
        currentSettings = settingsManager.load()

        setupUiListeners()
        applySettingsToUi()
        retranslate()

        binding.cameraSurfaceView.holder.addCallback(object : SurfaceHolder.Callback {
            override fun surfaceCreated(holder: SurfaceHolder) {
                cameraHelper?.addSurface(holder.surface, false)
            }

            override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {}

            override fun surfaceDestroyed(holder: SurfaceHolder) {
                cameraHelper?.removeSurface(holder.surface)
            }
        })

        cameraHelper = CameraHelper().apply {
            setStateCallback(stateCallback)
        }
    }

    private fun setupUiListeners() {
        binding.btnToggleSettings.setOnClickListener {
            settingsVisible = !settingsVisible
            binding.settingsScroll.visibility = if (settingsVisible) View.VISIBLE else View.GONE
            binding.liveDataPanel.visibility = if (settingsVisible) View.GONE else View.VISIBLE
            retranslate()
        }

        binding.rgLang.setOnCheckedChangeListener { _, checkedId ->
            val newLang = if (checkedId == R.id.rbAr) "ar" else "en"
            if (currentSettings.lang != newLang) {
                currentSettings = currentSettings.copy(lang = newLang)
                retranslate()
            }
        }

        fun bindSeek(sb: SeekBar, onUpdate: (Int) -> Unit) {
            sb.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(s: SeekBar?, progress: Int, fromUser: Boolean) {
                    if (fromUser) {
                        onUpdate(progress)
                        updateSliderLabels()
                    }
                }
                override fun onStartTrackingTouch(s: SeekBar?) {}
                override fun onStopTrackingTouch(s: SeekBar?) {}
            })
        }

        bindSeek(binding.sbSaturation) { currentSettings = currentSettings.copy(sMin = it) }
        bindSeek(binding.sbMinArea) { currentSettings = currentSettings.copy(minArea = maxOf(1, it)) }
        bindSeek(binding.sbRoundness) { currentSettings = currentSettings.copy(aspectMin = it / 100f) }
        bindSeek(binding.sbCenterX) { currentSettings = currentSettings.copy(centerX = it) }
        bindSeek(binding.sbCenterY) { currentSettings = currentSettings.copy(centerY = it) }
        bindSeek(binding.sbRoiRadius) { currentSettings = currentSettings.copy(roiRadius = maxOf(30, it)) }
        bindSeek(binding.sbDeadband) { currentSettings = currentSettings.copy(centerTol = it) }

        binding.cbFilterShape.setOnCheckedChangeListener { _, isChecked ->
            currentSettings = currentSettings.copy(filterShape = isChecked)
        }

        binding.btnResetCenter.setOnClickListener {
            currentSettings = currentSettings.copy(centerX = 480, centerY = 360)
            binding.sbCenterX.progress = 480
            binding.sbCenterY.progress = 360
            updateSliderLabels()
        }

        binding.btnSaveSettings.setOnClickListener {
            settingsManager.save(currentSettings)
            val msg = if (currentSettings.lang == "ar")
                "✓ تم حفظ الإعدادات بنجاح" else "✓ Settings saved"
            Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
        }
    }

    private fun applySettingsToUi() {
        if (currentSettings.lang == "ar") binding.rbAr.isChecked = true else binding.rbEn.isChecked = true
        binding.sbSaturation.progress = currentSettings.sMin
        binding.sbMinArea.progress = currentSettings.minArea
        binding.sbRoundness.progress = (currentSettings.aspectMin * 100).toInt()
        binding.cbFilterShape.isChecked = currentSettings.filterShape
        binding.sbCenterX.progress = currentSettings.centerX
        binding.sbCenterY.progress = currentSettings.centerY
        binding.sbRoiRadius.progress = currentSettings.roiRadius
        binding.sbDeadband.progress = currentSettings.centerTol
        updateSliderLabels()
    }

    private fun updateSliderLabels() {
        val ar = currentSettings.lang == "ar"
        binding.lblSaturation.text = (if (ar) "⚡  التشبع: " else "⚡  Saturation: ") + currentSettings.sMin
        binding.lblMinArea.text = (if (ar) "🧹  أقل مساحة: " else "🧹  Min Area: ") + currentSettings.minArea
        binding.lblRoundness.text = (if (ar) "الاستدارة: " else "Roundness: ") + "%.2f".format(currentSettings.aspectMin)
        binding.lblCenterX.text = (if (ar) "🎯  المركز X: " else "🎯  Center X: ") + currentSettings.centerX
        binding.lblCenterY.text = (if (ar) "🎯  المركز Y: " else "🎯  Center Y: ") + currentSettings.centerY
        binding.lblRoiRadius.text = (if (ar) "نصف قطر ROI: " else "ROI Radius: ") + currentSettings.roiRadius
        binding.lblDeadband.text = (if (ar) "التسامح: " else "Deadband: ") + currentSettings.centerTol
    }

    private fun retranslate() {
        val ar = currentSettings.lang == "ar"
        binding.lblHeader.text = if (ar) "🎯  دليل الليزر" else "🎯  LASER GUIDE"
        binding.btnToggleSettings.text = if (settingsVisible) {
            if (ar) "✕  إغلاق" else "✕  Close"
        } else {
            if (ar) "⚙  الإعدادات" else "⚙  Settings"
        }
        binding.lblLang.text = if (ar) "🌐  اللغة" else "🌐  Language"
        binding.lblMaskPreview.text = if (ar) "🔍  معاينة الليزر" else "🔍  Laser Preview"
        binding.cbFilterShape.text = if (ar) "تفعيل فلتر الاستدارة" else "Enable roundness filter"
        binding.btnResetCenter.text = if (ar) "⟲  إعادة ضبط المركز" else "⟲  Reset Center"
        binding.btnSaveSettings.text = if (ar) "💾  حفظ الإعدادات" else "💾  Save Settings"
        binding.lblLive.text = if (ar) "📊  البيانات المباشرة" else "📊  LIVE DATA"
        binding.lblCredit.text = if (ar) "تصميم المهندس محمد طعيمه" else "Designed by Eng. Mohamed Teama"
        binding.tvCameraStatus.text = if (ar) "في انتظار كاميرا USB OTG..." else "Waiting for USB OTG Camera..."
        updateSliderLabels()
    }

    override fun onDestroy() {
        super.onDestroy()
        cameraHelper?.release()
        cameraHelper = null
        processingExecutor.shutdown()
    }
}
