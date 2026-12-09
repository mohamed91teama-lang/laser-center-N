package com.teama.laserguide

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageFormat
import android.graphics.Rect
import android.graphics.YuvImage
import android.os.Bundle
import android.view.View
import android.widget.SeekBar
import android.widget.Toast
import com.jiangdg.ausbc.MultiCameraClient
import com.jiangdg.ausbc.base.CameraActivity
import com.jiangdg.ausbc.callback.ICameraStateCallBack
import com.jiangdg.ausbc.callback.IPreviewDataCallBack
import com.jiangdg.ausbc.camera.bean.CameraRequest
import com.jiangdg.ausbc.widget.AspectRatioTextureView
import com.jiangdg.ausbc.widget.IAspectRatio
import com.teama.laserguide.databinding.ActivityMainBinding
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.util.concurrent.Executors

class MainActivity : CameraActivity(), IPreviewDataCallBack {

    private lateinit var binding: ActivityMainBinding
    private lateinit var settingsManager: SettingsManager
    private lateinit var currentSettings: LaserSettings

    private var settingsVisible = false
    private val processingExecutor = Executors.newSingleThreadExecutor()
    @Volatile
    private var isProcessing = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        settingsManager = SettingsManager(this)
        currentSettings = settingsManager.load()
        applySettingsToUi()
        retranslate()
    }

    override fun getRootView(): View {
        binding = ActivityMainBinding.inflate(layoutInflater)
        setupUiListeners()
        return binding.root
    }

    override fun getCameraView(): IAspectRatio = binding.cameraTextureView

    override fun getCameraViewContainer(): android.view.ViewGroup? = null

    override fun getCameraRequest(): CameraRequest {
        return CameraRequest.Builder()
            .setPreviewWidth(960)
            .setPreviewHeight(720)
            .setRenderMode(CameraRequest.RenderMode.OPENGL)
            .create()
    }

    override fun onCameraState(
        self: MultiCameraClient.ICamera,
        code: ICameraStateCallBack.State,
        msg: String?
    ) {
        runOnUiThread {
            when (code) {
                ICameraStateCallBack.State.OPENED -> {
                    binding.tvCameraStatus.visibility = View.GONE
                    self.addPreviewDataCallBack(this)
                }
                ICameraStateCallBack.State.CLOSED -> {
                    binding.tvCameraStatus.visibility = View.VISIBLE
                    binding.tvCameraStatus.text = if (currentSettings.lang == "ar")
                        "تم فصل الكاميرا (OTG)" else "USB OTG Camera Disconnected"
                }
                ICameraStateCallBack.State.ERROR -> {
                    binding.tvCameraStatus.visibility = View.VISIBLE
                    binding.tvCameraStatus.text = "Camera Error: $msg"
                }
            }
        }
    }

    override fun onPreviewData(
        data: ByteArray?,
        width: Int,
        height: Int,
        format: IPreviewDataCallBack.DataFormat
    ) {
        if (data == null || isProcessing) return
        isProcessing = true

        processingExecutor.execute {
            try {
                val bmp = decodeFrameToBitmap(data, width, height, format)
                if (bmp != null) {
                    val result = LaserProcessor.process(bmp, currentSettings)
                    runOnUiThread {
                        binding.ivProcessed.setImageBitmap(result.overlayBitmap)
                        binding.ivMaskPreview.setImageBitmap(result.maskBitmap)
                        binding.tvLiveInfo.text = result.liveText
                    }
                }
            } catch (_: Exception) {
            } finally {
                isProcessing = false
            }
        }
    }

    private fun decodeFrameToBitmap(
        data: ByteArray,
        width: Int,
        height: Int,
        format: IPreviewDataCallBack.DataFormat
    ): Bitmap? {
        return when (format) {
            IPreviewDataCallBack.DataFormat.NV21 -> {
                val yuv = YuvImage(data, ImageFormat.NV21, width, height, null)
                val out = ByteArrayOutputStream()
                yuv.compressToJpeg(Rect(0, 0, width, height), 85, out)
                val bytes = out.toByteArray()
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
            }
            IPreviewDataCallBack.DataFormat.RGBA -> {
                val bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
                bmp.copyPixelsFromBuffer(ByteBuffer.wrap(data))
                bmp
            }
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
        processingExecutor.shutdown()
    }
}
