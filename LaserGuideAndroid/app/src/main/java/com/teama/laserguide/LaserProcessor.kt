package com.teama.laserguide

import android.graphics.*
import kotlin.math.*

data class LaserResult(
    val overlayBitmap: Bitmap,
    val maskBitmap: Bitmap,
    val liveText: String
)

object LaserProcessor {
    private const val W = 960
    private const val H = 720
    private const val V_MIN = 80f

    // OpenCV Hue range [0..180] equivalent in degrees [0..360]:
    // RED_LO_1=0..12 => 0..24 deg, RED_LO_2=168..180 => 336..360 deg
    private const val HUE_1_MAX = 24f
    private const val HUE_2_MIN = 336f

    private val visited = IntArray(W * H)
    private val queue = IntArray(W * H)
    private val maskPixels = IntArray(W * H)

    fun process(srcBitmap: Bitmap, settings: LaserSettings): LaserResult {
        val scaled = if (srcBitmap.width == W && srcBitmap.height == H) {
            srcBitmap
        } else {
            Bitmap.createScaledBitmap(srcBitmap, W, H, false)
        }

        val outBitmap = scaled.copy(Bitmap.Config.ARGB_8888, true)
        val pixels = IntArray(W * H)
        scaled.getPixels(pixels, 0, W, 0, 0, W, H)

        val cx = settings.centerX
        val cy = settings.centerY
        val roiR = settings.roiRadius
        val roiR2 = roiR * roiR
        val sMinNorm = settings.sMin / 255f
        val vMinNorm = V_MIN / 255f

        val hsv = FloatArray(3)
        for (y in 0 until H) {
            val dy = y - cy
            val dy2 = dy * dy
            val rowOffset = y * W
            for (x in 0 until W) {
                val dx = x - cx
                val idx = rowOffset + x
                if (dx * dx + dy2 > roiR2) {
                    maskPixels[idx] = Color.BLACK
                    continue
                }
                val c = pixels[idx]
                Color.RGBToHSV((c shr 16) and 0xFF, (c shr 8) and 0xFF, c and 0xFF, hsv)
                val h = hsv[0]
                val s = hsv[1]
                val v = hsv[2]
                val isRed = (h <= HUE_1_MAX || h >= HUE_2_MIN) && s >= sMinNorm && v >= vMinNorm
                maskPixels[idx] = if (isRed) Color.WHITE else Color.BLACK
            }
        }

        // Connected components (4-neighbor BFS)
        visited.fill(0)
        var nTotal = 0
        var nArea = 0
        var nShape = 0
        var bestArea = 0
        var bestCx = 0.0
        var bestCy = 0.0
        var bestRadius = 10f

        for (i in 0 until W * H) {
            if (maskPixels[i] == Color.WHITE && visited[i] == 0) {
                nTotal++
                var head = 0
                var tail = 0
                queue[tail++] = i
                visited[i] = 1

                var area = 0
                var sumX = 0L
                var sumY = 0L
                var minX = W
                var maxX = 0
                var minY = H
                var maxY = 0

                while (head < tail) {
                    val curr = queue[head++]
                    val px = curr % W
                    val py = curr / W
                    area++
                    sumX += px
                    sumY += py
                    if (px < minX) minX = px
                    if (px > maxX) maxX = px
                    if (py < minY) minY = py
                    if (py > maxY) maxY = py

                    if (px > 0 && maskPixels[curr - 1] == Color.WHITE && visited[curr - 1] == 0) {
                        visited[curr - 1] = 1; queue[tail++] = curr - 1
                    }
                    if (px < W - 1 && maskPixels[curr + 1] == Color.WHITE && visited[curr + 1] == 0) {
                        visited[curr + 1] = 1; queue[tail++] = curr + 1
                    }
                    if (py > 0 && maskPixels[curr - W] == Color.WHITE && visited[curr - W] == 0) {
                        visited[curr - W] = 1; queue[tail++] = curr - W
                    }
                    if (py < H - 1 && maskPixels[curr + W] == Color.WHITE && visited[curr + W] == 0) {
                        visited[curr + W] = 1; queue[tail++] = curr + W
                    }
                }

                if (area < settings.minArea) continue
                nArea++

                val bw = (maxX - minX + 1).toFloat()
                val bh = (maxY - minY + 1).toFloat()
                if (settings.filterShape) {
                    val roundness = min(bw, bh) / max(bw, bh)
                    if (roundness < settings.aspectMin) {
                        nShape++
                        continue
                    }
                }

                if (area > bestArea) {
                    bestArea = area
                    bestCx = sumX.toDouble() / area
                    bestCy = sumY.toDouble() / area
                    bestRadius = max(bw, bh) / 2f + 4f
                }
            }
        }

        val canvas = Canvas(outBitmap)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)

        // Draw ROI & Target Crosshair
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 2f
        paint.color = Color.rgb(60, 180, 180)
        canvas.drawCircle(cx.toFloat(), cy.toFloat(), roiR.toFloat(), paint)

        paint.color = Color.CYAN
        paint.strokeWidth = 3f
        canvas.drawCircle(cx.toFloat(), cy.toFloat(), settings.centerTol.toFloat(), paint)
        canvas.drawLine(cx - 15f, cy.toFloat(), cx + 15f, cy.toFloat(), paint)
        canvas.drawLine(cx.toFloat(), cy - 15f, cx.toFloat(), cy + 15f, paint)

        val blobsLabel = if (settings.lang == "ar") "النقاط" else "Blobs"
        val liveText: String

        if (bestArea > 0) {
            val ex = bestCx - cx
            val ey = bestCy - cy
            val dist = hypot(ex, ey)
            val centered = dist <= settings.centerTol
            val (leftAction, rightAction) = getScrewActions(ex, ey, settings.centerTol)

            val beamColor = if (centered) Color.rgb(0, 220, 0) else Color.rgb(255, 60, 0)
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = 3f
            paint.color = beamColor
            canvas.drawCircle(bestCx.toFloat(), bestCy.toFloat(), bestRadius, paint)

            paint.style = Paint.Style.FILL
            canvas.drawCircle(bestCx.toFloat(), bestCy.toFloat(), 4f, paint)

            if (!centered) {
                paint.color = Color.rgb(255, 200, 0)
                paint.strokeWidth = 3f
                canvas.drawLine(bestCx.toFloat(), bestCy.toFloat(), cx.toFloat(), cy.toFloat(), paint)
            }

            drawHud(canvas, centered, leftAction, rightAction)

            liveText = " dx  : %+.1f px\n dy  : %+.1f px\n Dist: %.1f px\n Area: %d px²\n %s: %d  (✓ %d | ✗ %d)"
                .format(ex, ey, dist, bestArea, blobsLabel, nTotal, nArea, nShape)
        } else {
            paint.style = Paint.Style.FILL
            paint.color = Color.rgb(255, 60, 0)
            paint.textSize = 26f
            paint.typeface = Typeface.DEFAULT_BOLD
            canvas.drawText("NO LASER IN ROI", 20f, 40f, paint)

            val noLaser = if (settings.lang == "ar") "لا يوجد ليزر داخل ROI" else "No laser in ROI"
            liveText = " $noLaser\n $blobsLabel: $nTotal  (✓ $nArea | ✗ $nShape)"
        }

        // Watermark
        paint.style = Paint.Style.FILL
        paint.color = Color.rgb(150, 150, 150)
        paint.textSize = 18f
        paint.typeface = Typeface.DEFAULT
        canvas.drawText("M. teama  |  01093087546", 16f, H - 16f, paint)

        val fullMask = Bitmap.createBitmap(maskPixels, W, H, Bitmap.Config.ARGB_8888)
        val maskPreview = Bitmap.createScaledBitmap(fullMask, 160, 120, false)

        return LaserResult(outBitmap, maskPreview, liveText)
    }

    private fun getScrewActions(ex: Double, ey: Double, tol: Int): Pair<String?, String?> {
        if (abs(ex) <= tol && abs(ey) <= tol) return null to null
        val isLeft = ex < -tol
        val isRight = ex > tol
        val isTop = ey < -tol
        val isBottom = ey > tol
        var l: String? = null
        var r: String? = null
        when {
            isLeft && isTop -> l = "CCW"
            isRight && isTop -> r = "CCW"
            isLeft && isBottom -> l = "CW"
            isRight && isBottom -> r = "CW"
            isTop -> { l = "CCW"; r = "CCW" }
            isBottom -> { l = "CW"; r = "CW" }
            isLeft -> { l = "CW"; r = "CCW" }
            isRight -> { l = "CCW"; r = "CW" }
        }
        return l to r
    }

    private fun drawHud(canvas: Canvas, centered: Boolean, left: String?, right: String?) {
        val hudW = 480f
        val hudH = 100f
        val hudX = (W - hudW) / 2f
        val hudY = H - hudH - 12f

        val bgPaint = Paint().apply {
            color = Color.argb(220, 20, 20, 20)
            style = Paint.Style.FILL
        }
        canvas.drawRect(hudX, hudY, hudX + hudW, hudY + hudH, bgPaint)

        val borderPaint = Paint().apply {
            color = Color.rgb(120, 120, 120)
            style = Paint.Style.STROKE
            strokeWidth = 2f
        }
        canvas.drawRect(hudX, hudY, hudX + hudW, hudY + hudH, borderPaint)

        val txtPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = Typeface.DEFAULT_BOLD
        }

        if (centered) {
            txtPaint.color = Color.rgb(0, 220, 0)
            txtPaint.textSize = 42f
            canvas.drawText("CENTERED   OK", hudX + 95f, hudY + 65f, txtPaint)
        } else {
            canvas.drawLine(hudX + hudW / 2f, hudY + 10f, hudX + hudW / 2f, hudY + hudH - 10f, borderPaint)

            txtPaint.color = Color.rgb(180, 180, 180)
            txtPaint.textSize = 18f
            canvas.drawText("LEFT SCREW", hudX + 20f, hudY + 32f, txtPaint)
            canvas.drawText("RIGHT SCREW", hudX + 260f, hudY + 32f, txtPaint)

            txtPaint.textSize = 30f
            txtPaint.color = if (left != null) Color.YELLOW else Color.GRAY
            canvas.drawText(left ?: "OK", hudX + 20f, hudY + 74f, txtPaint)

            txtPaint.color = if (right != null) Color.YELLOW else Color.GRAY
            canvas.drawText(right ?: "OK", hudX + 260f, hudY + 74f, txtPaint)
        }
    }
}
