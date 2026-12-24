package com.watch5.hub

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import com.google.zxing.BarcodeFormat
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.EncodeHintType
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeReader
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.text.Normalizer
import java.util.Locale

/**
 * 100% Offline On-Device Watchface Studio for Redmi Watch 5 Active (320x385, DeviceType 3651)
 * and Redmi Watch 5 Lite (410x502, DeviceType 3652).
 *
 * Features:
 *  - NAPAS EMVCo VietQR payload generator (22 Vietnamese banks, 100% offline)
 *  - Gallery QR screenshot scanner via ZXing (re-renders razor-sharp 1:1 QR)
 *  - Wi-Fi QR & Custom URL/Zalo/vCard QR watchface renderer
 *  - Custom Photo / Timetable watchface renderer with 240-color Floyd-Steinberg quantizer
 *  - Gen2 Indexed-8 Single-Strip RFC 1951 Dynamic Huffman + LZ77 Image Encoder
 *    (algorithm adapted from MIT-licensed hoangpixel/WristNav-OS W0.6 gen2_encoder.py)
 */
object Gen2WatchfaceStudio {

    data class BankInfo(val shortName: String, val bin: String, val displayName: String)

    val VN_BANKS = listOf(
        BankInfo("MB", "970422", "MB Bank (Quân Đội)"),
        BankInfo("VCB", "970436", "Vietcombank"),
        BankInfo("TCB", "970407", "Techcombank"),
        BankInfo("BIDV", "970418", "BIDV"),
        BankInfo("VTB", "970415", "VietinBank"),
        BankInfo("ACB", "970416", "ACB (Á Châu)"),
        BankInfo("TPB", "970423", "TPBank"),
        BankInfo("VPB", "970432", "VPBank"),
        BankInfo("STB", "970403", "Sacombank"),
        BankInfo("AGR", "970405", "Agribank"),
        BankInfo("HDB", "970437", "HDBank"),
        BankInfo("VIB", "970441", "VIB"),
        BankInfo("SHB", "970443", "SHB"),
        BankInfo("OCB", "970448", "OCB (Phương Đông)"),
        BankInfo("MSB", "970426", "MSB (Hàng Hải)"),
        BankInfo("SEAB", "970440", "SeABank"),
        BankInfo("EIB", "970431", "Eximbank"),
        BankInfo("LPB", "970449", "LPBank (Liên Việt)"),
        BankInfo("NAB", "970428", "Nam A Bank"),
        BankInfo("TIMO", "970454", "Timo / BVBank"),
        BankInfo("CAKE", "546034", "CAKE by VPBank"),
        BankInfo("UBANK", "546035", "Ubank by VPBank")
    )

    // ==================== 1. Offline NAPAS EMVCo VietQR Builder ====================

    private fun tlv(id: String, value: String): String {
        val len = value.toByteArray(Charsets.UTF_8).size
        return id + String.format(Locale.US, "%02d", len) + value
    }

    private fun crc16Ccitt(input: String): String {
        val bytes = input.toByteArray(Charsets.UTF_8)
        var crc = 0xFFFF
        for (b in bytes) {
            crc = crc xor ((b.toInt() and 0xFF) shl 8)
            for (bit in 0 until 8) {
                crc = if ((crc and 0x8000) != 0) ((crc shl 1) xor 0x1021) and 0xFFFF else (crc shl 1) and 0xFFFF
            }
        }
        return String.format(Locale.US, "%04X", crc)
    }

    fun buildVietQrPayload(
        bankBin: String,
        accountNumber: String,
        amountVnd: String = "",
        memo: String = ""
    ): String {
        val cleanAcc = accountNumber.trim().replace(" ", "")
        val cleanAmt = amountVnd.trim().filter { it.isDigit() }
        val cleanMemo = toAsciiSafe(memo.trim()).take(40)

        val consumerInfo = tlv("00", bankBin.trim()) + tlv("01", cleanAcc)
        val merchantAccount = tlv("00", "A000000727") + tlv("01", consumerInfo) + tlv("02", "QRIBFTTA")

        val sb = StringBuilder()
        sb.append(tlv("00", "01"))                                        // Payload Format Indicator
        sb.append(tlv("01", if (cleanAmt.isNotEmpty()) "12" else "11"))   // 11=Static, 12=Dynamic
        sb.append(tlv("38", merchantAccount))                             // NAPAS VietQR
        sb.append(tlv("53", "704"))                                       // VND
        if (cleanAmt.isNotEmpty()) sb.append(tlv("54", cleanAmt))         // Optional amount
        sb.append(tlv("58", "VN"))                                        // Country
        if (cleanMemo.isNotEmpty()) sb.append(tlv("62", tlv("08", cleanMemo)))
        sb.append("6304")
        val crc = crc16Ccitt(sb.toString())
        sb.append(crc)
        return sb.toString()
    }

    fun buildWifiQrPayload(ssid: String, password: String, security: String = "WPA"): String {
        fun esc(s: String) = s.replace("\\", "\\\\").replace(";", "\\;").replace(",", "\\,").replace(":", "\\:")
        val sec = if (password.isBlank()) "nopass" else security
        return "WIFI:T:$sec;S:${esc(ssid.trim())};P:${esc(password)};;"
    }

    fun decodeQrFromBitmap(bitmap: Bitmap): String? {
        return try {
            // Downscale huge gallery screenshots for fast reliable decode
            val maxDim = 1200
            val scaled = if (bitmap.width > maxDim || bitmap.height > maxDim) {
                val ratio = maxDim.toFloat() / maxOf(bitmap.width, bitmap.height).toFloat()
                Bitmap.createScaledBitmap(bitmap, (bitmap.width * ratio).toInt().coerceAtLeast(1), (bitmap.height * ratio).toInt().coerceAtLeast(1), true)
            } else bitmap

            try {
                val w = scaled.width
                val h = scaled.height
                val pixels = IntArray(w * h)
                scaled.getPixels(pixels, 0, w, 0, 0, w, h)
                val source = RGBLuminanceSource(w, h, pixels)
                val hints = mapOf(DecodeHintType.TRY_HARDER to true)
                val reader = QRCodeReader()
                val res = reader.decode(BinaryBitmap(HybridBinarizer(source)), hints)
                res.text?.trim()?.ifBlank { null }
            } finally {
                if (scaled !== bitmap) scaled.recycle()
            }
        } catch (_: Exception) {
            null
        }
    }

    // ==================== 2. Watchface Canvas Renderers ====================

    private fun toAsciiSafe(input: String): String {
        val norm = Normalizer.normalize(input, Normalizer.Form.NFD)
            .replace(Regex("\\p{InCombiningDiacriticalMarks}+"), "")
            .replace('đ', 'd').replace('Đ', 'D')
        return norm.filter { it.code in 32..126 }
    }

    fun renderQrWatchfaceBitmap(
        isLite: Boolean,
        qrPayload: String,
        headerLabel: String,
        footerLabel: String,
        accentColor: Int = Color.parseColor("#10B981")
    ): Bitmap {
        val w = if (isLite) 410 else 320
        val h = if (isLite) 502 else 385
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)

        // Deep obsidian background
        c.drawColor(Color.rgb(6, 10, 18))

        val hudH = if (isLite) 76f else 60f
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)

        // Subtle top HUD bar for live HH:MM + BAT%
        paint.color = Color.rgb(12, 20, 34)
        c.drawRect(0f, 0f, w.toFloat(), hudH, paint)
        paint.color = accentColor
        c.drawRect(0f, hudH - 2f, w.toFloat(), hudH, paint)

        // Static green colon ':' aligned with wf_template clock digits!
        val colX = if (isLite) 98f else 79f
        val colY1 = if (isLite) 30f else 24f
        val colY2 = if (isLite) 48f else 39f
        val dotSz = if (isLite) 6f else 5f
        paint.color = Color.rgb(52, 211, 153)
        c.drawRect(colX, colY1, colX + dotSz, colY1 + dotSz, paint)
        c.drawRect(colX, colY2, colX + dotSz, colY2 + dotSz, paint)

        // "BAT" label next to live BatteryNum
        paint.color = Color.rgb(148, 163, 184)
        paint.textSize = if (isLite) 15f else 12f
        paint.typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
        paint.textAlign = Paint.Align.RIGHT
        c.drawText("BAT", if (isLite) 330f else 255f, if (isLite) 46f else 38f, paint)

        // Header label (e.g. "VIETQR • MB BANK" or "WI-FI QR")
        paint.color = accentColor
        paint.textSize = if (isLite) 22f else 17f
        paint.textAlign = Paint.Align.CENTER
        val cleanHead = headerLabel.trim().take(24).uppercase(Locale.getDefault())
        c.drawText(cleanHead, w / 2f, hudH + (if (isLite) 32f else 25f), paint)

        // Big crisp White QR Card with generous quiet zone!
        val cardSize = if (isLite) 326 else 252
        val cardLeft = (w - cardSize) / 2
        val cardTop = (hudH + (if (isLite) 44f else 34f)).toInt()
        val cardRect = RectF(cardLeft.toFloat(), cardTop.toFloat(), (cardLeft + cardSize).toFloat(), (cardTop + cardSize).toFloat())

        // Pure crisp white background for ultra-fast bank camera scanning
        paint.color = Color.WHITE
        c.drawRoundRect(cardRect, 14f, 14f, paint)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 3f
        paint.color = accentColor
        c.drawRoundRect(cardRect, 14f, 14f, paint)
        paint.style = Paint.Style.FILL

        // Generate exact 1:1 integer-scaled QR matrix (ZERO blurry anti-aliasing!)
        val safePayload = qrPayload.trim().ifBlank { "https://github.com/quanbt4567/watch5-super-hub" }
        val hints = mapOf(
            EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.M,
            EncodeHintType.MARGIN to 0,
            EncodeHintType.CHARACTER_SET to "UTF-8"
        )
        val matrix = QRCodeWriter().encode(safePayload, BarcodeFormat.QR_CODE, 0, 0, hints)
        val quietPad = if (isLite) 18 else 14
        val avail = cardSize - quietPad * 2
        val modSize = (avail / maxOf(matrix.width, matrix.height)).coerceAtLeast(2)
        val qrPxW = matrix.width * modSize
        val qrPxH = matrix.height * modSize
        val startX = cardLeft + (cardSize - qrPxW) / 2
        val startY = cardTop + (cardSize - qrPxH) / 2

        val qrPaint = Paint().apply {
            color = Color.BLACK
            isAntiAlias = false
        }
        for (my in 0 until matrix.height) {
            for (mx in 0 until matrix.width) {
                if (matrix.get(mx, my)) {
                    val rx = startX + mx * modSize
                    val ry = startY + my * modSize
                    c.drawRect(rx.toFloat(), ry.toFloat(), (rx + modSize).toFloat(), (ry + modSize).toFloat(), qrPaint)
                }
            }
        }

        // Footer subtitle (account holder / number / Wi-Fi name)
        paint.color = Color.rgb(226, 232, 240)
        paint.textSize = if (isLite) 20f else 15f
        paint.textAlign = Paint.Align.CENTER
        val cleanFoot = footerLabel.trim().take(28)
        c.drawText(cleanFoot, w / 2f, (cardTop + cardSize + (if (isLite) 36 else 27)).toFloat(), paint)

        // Quantize gently to keep exact <= 16 colors (super tiny .bin ~4-8 KB!)
        return quantizeBitmap240(bmp, dither = false)
    }

    fun renderPhotoWatchfaceBitmap(
        isLite: Boolean,
        sourcePhoto: Bitmap,
        fitCenter: Boolean = false
    ): Bitmap {
        val w = if (isLite) 410 else 320
        val h = if (isLite) 502 else 385
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        c.drawColor(Color.rgb(6, 10, 18))

        val hudH = if (isLite) 76 else 60
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)

        if (fitCenter) {
            // Best for Timetables / Barcodes / Documents: keep full content visible below top clock bar!
            val targetTop = hudH + 4
            val availH = h - targetTop - 4
            val scale = minOf(w.toFloat() / sourcePhoto.width, availH.toFloat() / sourcePhoto.height)
            val dw = (sourcePhoto.width * scale).toInt()
            val dh = (sourcePhoto.height * scale).toInt()
            val dx = (w - dw) / 2
            val dy = targetTop + (availH - dh) / 2
            c.drawBitmap(sourcePhoto, null, Rect(dx, dy, dx + dw, dy + dh), paint)
        } else {
            // Center-crop full bleed portrait photo!
            val scale = maxOf(w.toFloat() / sourcePhoto.width, h.toFloat() / sourcePhoto.height)
            val dw = (sourcePhoto.width * scale).toInt()
            val dh = (sourcePhoto.height * scale).toInt()
            val dx = (w - dw) / 2
            val dy = (h - dh) / 2
            c.drawBitmap(sourcePhoto, null, Rect(dx, dy, dx + dw, dy + dh), paint)
        }

        // Sleek dark gradient scrim at top so live HH:MM + BAT% stay crisp on bright photos!
        val scrimPaint = Paint()
        scrimPaint.shader = LinearGradient(
            0f, 0f, 0f, (hudH + 22).toFloat(),
            Color.argb(215, 6, 10, 18), Color.argb(0, 6, 10, 18),
            Shader.TileMode.CLAMP
        )
        c.drawRect(0f, 0f, w.toFloat(), (hudH + 22).toFloat(), scrimPaint)

        // Green colon ':' aligned with template clock digits
        val colX = if (isLite) 98f else 79f
        val colY1 = if (isLite) 30f else 24f
        val colY2 = if (isLite) 48f else 39f
        val dotSz = if (isLite) 6f else 5f
        val dotPaint = Paint().apply { color = Color.rgb(52, 211, 153) }
        c.drawRect(colX, colY1, colX + dotSz, colY1 + dotSz, dotPaint)
        c.drawRect(colX, colY2, colX + dotSz, colY2 + dotSz, dotPaint)

        return quantizeBitmap240(bmp, dither = true)
    }

    /**
     * Bảng thời khóa biểu 7 cột (T2..CN) + cột giờ bên trái,
     * tối đa 8 khung giờ, mỗi ô hiển thị tên môn rút gọn, màu ổn định theo tên môn.
     */
    fun renderTimetableWatchfaceBitmap(
        isLite: Boolean,
        entries: List<TimetableEntry>
    ): Bitmap {
        val w = if (isLite) 410 else 320
        val h = if (isLite) 502 else 385
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        c.drawColor(Color.rgb(6, 10, 18))

        val hudH = if (isLite) 76 else 60
        val s = if (isLite) 1.28f else 1f // scale factor for Lite
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)

        // Top HUD bar (giờ số 24h + BAT% live của template)
        paint.color = Color.rgb(12, 20, 34)
        c.drawRect(0f, 0f, w.toFloat(), hudH.toFloat(), paint)
        paint.color = Color.rgb(186, 251, 102)
        c.drawRect(0f, hudH - 2f, w.toFloat(), hudH.toFloat(), paint)
        // Colon static của template clock
        val colX = if (isLite) 98f else 79f
        val colY1 = if (isLite) 30f else 24f
        val colY2 = if (isLite) 48f else 39f
        val dotSz = if (isLite) 6f else 5f
        paint.color = Color.rgb(52, 211, 153)
        c.drawRect(colX, colY1, colX + dotSz, colY1 + dotSz, paint)
        c.drawRect(colX, colY2, colX + dotSz, colY2 + dotSz, paint)
        paint.color = Color.rgb(148, 163, 184)
        paint.textSize = if (isLite) 15f else 12f
        paint.typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
        paint.textAlign = Paint.Align.RIGHT
        c.drawText("BAT", if (isLite) 330f else 255f, if (isLite) 46f else 38f, paint)

        // Title
        paint.typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        paint.textAlign = Paint.Align.CENTER
        paint.color = Color.rgb(186, 251, 102)
        paint.textSize = 15f * s
        c.drawText("THỜI KHÓA BIỂU", w / 2f, hudH + 20f * s, paint)

        if (entries.isEmpty()) {
            paint.color = Color.rgb(133, 133, 142)
            paint.textSize = 13f * s
            c.drawText("Chưa có môn học nào", w / 2f, hudH + 60f * s, paint)
            return quantizeBitmap240(bmp, dither = false)
        }

        // Rows = các khung giờ duy nhất, tối đa 8
        val times = entries.map { it.hour * 60 + it.minute }.distinct().sorted().take(8)
        val marginX = 4f * s
        val timeColW = 34f * s
        val gridLeft = marginX + timeColW
        val gridW = w - gridLeft - marginX
        val colW = gridW / 7f
        val headerH = 18f * s
        val gridTop = hudH + 28f * s
        val gridBottom = h - 6f * s
        val rowH = ((gridBottom - gridTop - headerH) / times.size).coerceAtLeast(22f * s)

        val dayLabels = arrayOf("T2", "T3", "T4", "T5", "T6", "T7", "CN")
        val palette = intArrayOf(
            Color.rgb(186, 251, 102), Color.rgb(109, 228, 245), Color.rgb(255, 184, 77),
            Color.rgb(184, 158, 255), Color.rgb(255, 107, 122), Color.rgb(128, 150, 255),
            Color.rgb(52, 211, 153), Color.rgb(240, 171, 238)
        )

        // Header ngày
        paint.typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
        paint.textSize = 11f * s
        paint.color = Color.rgb(148, 163, 184)
        paint.textAlign = Paint.Align.CENTER
        for (d in 0 until 7) {
            val cx = gridLeft + colW * d + colW / 2f
            c.drawText(dayLabels[d], cx, gridTop + headerH - 4f * s, paint)
        }
        // Đường kẻ header
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 1f
        paint.color = Color.rgb(41, 41, 46)
        c.drawLine(gridLeft, gridTop + headerH, gridLeft + gridW, gridTop + headerH, paint)
        paint.style = Paint.Style.FILL

        // Cột giờ + ô lưới
        val cellPaint = Paint().apply { color = Color.rgb(23, 23, 25) }
        val timePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(133, 133, 142)
            textSize = 9f * s
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.NORMAL)
            textAlign = Paint.Align.RIGHT
        }
        for ((ri, t) in times.withIndex()) {
            val top = gridTop + headerH + rowH * ri
            // nhãn giờ
            c.drawText(String.format(java.util.Locale.US, "%02d:%02d", t / 60, t % 60), gridLeft - 3f * s, top + rowH / 2f + 3f * s, timePaint)
            for (d in 0 until 7) {
                val left = gridLeft + colW * d
                val rect = RectF(left + 1f, top + 1f, left + colW - 1f, top + rowH - 1f)
                c.drawRoundRect(rect, 4f * s, 4f * s, cellPaint)
            }
        }
        // Đường kẻ dọc nhẹ
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 1f
        paint.color = Color.rgb(34, 34, 38)
        for (d in 0..7) {
            val x = gridLeft + colW * d
            c.drawLine(x, gridTop + headerH, x, gridTop + headerH + rowH * times.size, paint)
        }
        paint.style = Paint.Style.FILL

        // Đặt môn vào ô
        val subjectPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textAlign = Paint.Align.CENTER
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        for (e in entries) {
            val ri = times.indexOf(e.hour * 60 + e.minute)
            if (ri < 0) continue
            val dowIdx = when (e.dayOfWeek) {
                2 -> 0; 3 -> 1; 4 -> 2; 5 -> 3; 6 -> 4; 7 -> 5; else -> 6
            }
            val left = gridLeft + colW * dowIdx
            val top = gridTop + headerH + rowH * ri
            val cx = left + colW / 2f
            val cy = top + rowH / 2f
            // Màu ổn định theo tên môn
            val colorIdx = (e.subject.hashCode() and 0x7FFFFFFF) % palette.size
            subjectPaint.color = palette[colorIdx]
            subjectPaint.textSize = 9.5f * s
            val label = e.subject.trim().take(7)
            // Cắt vừa chiều rộng ô
            while (subjectPaint.measureText(label) > colW - 6f && subjectPaint.textSize > 6f * s) {
                subjectPaint.textSize -= 0.5f * s
            }
            c.drawText(label, cx, cy + 3f * s, subjectPaint)
        }

        return quantizeBitmap240(bmp, dither = false)
    }

    /**
     * Renders the user's current CyberDragon Pet stage, level, stats & high score
     * into a hardware-ready 320x385 (Watch 5 Active) or 410x502 (Watch 5 Lite) watchface bitmap.
     */
    fun renderPetWatchfaceBitmap(
        isLite: Boolean,
        petName: String,
        level: Int,
        stage: Int,
        stageName: String,
        hunger: Int,
        happy: Int,
        energy: Int,
        dodgeBest: Int
    ): Bitmap {
        val w = if (isLite) 410 else 320
        val h = if (isLite) 502 else 385
        val s = if (isLite) 1.28f else 1f
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)

        val stageAccent = when (stage) {
            0 -> Color.rgb(109, 228, 245)
            1 -> Color.rgb(186, 251, 102)
            2 -> Color.rgb(255, 140, 66)
            3 -> Color.rgb(184, 158, 255)
            else -> Color.rgb(251, 191, 36)
        }

        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        paint.shader = LinearGradient(
            0f, 0f, 0f, h.toFloat(),
            Color.rgb(8, 12, 24), Color.rgb(16, 22, 38),
            Shader.TileMode.CLAMP
        )
        c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), paint)
        paint.shader = null

        val hudH = if (isLite) 76f else 60f
        paint.color = Color.rgb(12, 20, 34)
        c.drawRect(0f, 0f, w.toFloat(), hudH, paint)
        paint.color = stageAccent
        c.drawRect(0f, hudH - 2f, w.toFloat(), hudH, paint)

        // Clock colon & BAT label aligned with template digits
        val colX = if (isLite) 98f else 79f
        val colY1 = if (isLite) 30f else 24f
        val colY2 = if (isLite) 48f else 39f
        val dotSz = if (isLite) 6f else 5f
        paint.color = Color.rgb(52, 211, 153)
        c.drawRect(colX, colY1, colX + dotSz, colY1 + dotSz, paint)
        c.drawRect(colX, colY2, colX + dotSz, colY2 + dotSz, paint)
        paint.color = Color.rgb(148, 163, 184)
        paint.textSize = if (isLite) 15f else 12f
        paint.typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
        paint.textAlign = Paint.Align.RIGHT
        c.drawText("BAT", if (isLite) 330f else 255f, if (isLite) 46f else 38f, paint)

        // Stage & Level banner
        paint.textAlign = Paint.Align.CENTER
        paint.color = stageAccent
        paint.textSize = 16f * s
        c.drawText("LV$level • ${toAsciiSafe(stageName).uppercase(Locale.US)}", w / 2f, hudH + 26f * s, paint)

        // Aura circle + stylized CyberDragon stage silhouette
        val cx = w / 2f
        val cy = hudH + 128f * s
        paint.color = Color.argb(48, Color.red(stageAccent), Color.green(stageAccent), Color.blue(stageAccent))
        c.drawCircle(cx, cy, 74f * s, paint)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 2.5f * s
        paint.color = stageAccent
        c.drawCircle(cx, cy, 62f * s, paint)
        paint.style = Paint.Style.FILL

        WatchfaceGameView.drawDragonSprite(c, cx, cy, 48f * s, stage, stageAccent, false, 0f)

        // Pet name
        paint.color = Color.WHITE
        paint.textSize = 18f * s
        paint.typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        c.drawText(toAsciiSafe(petName).take(18), cx, cy + 88f * s, paint)

        // Compact 3 stat bars
        val barW = w - 44f * s
        val barL = 22f * s
        val barTop = cy + 104f * s
        val stats = listOf(
            Triple("DOI", hunger, Color.rgb(52, 211, 153)),
            Triple("VUI", happy, Color.rgb(109, 228, 245)),
            Triple("NL", energy, Color.rgb(255, 184, 77))
        )
        val colW = barW / 3f
        stats.forEachIndexed { idx, (lbl, pct, col) ->
            val x0 = barL + idx * colW + 4f * s
            val cw = colW - 8f * s
            paint.color = Color.rgb(148, 163, 184)
            paint.textSize = 10f * s
            paint.textAlign = Paint.Align.LEFT
            c.drawText("$lbl $pct%", x0, barTop, paint)
            paint.color = Color.rgb(30, 41, 59)
            c.drawRoundRect(RectF(x0, barTop + 5f * s, x0 + cw, barTop + 13f * s), 4f * s, 4f * s, paint)
            paint.color = col
            c.drawRoundRect(RectF(x0, barTop + 5f * s, x0 + cw * (pct.coerceIn(0, 100) / 100f), barTop + 13f * s), 4f * s, 4f * s, paint)
        }

        // Dodge best footer
        paint.textAlign = Paint.Align.CENTER
        paint.color = Color.rgb(148, 163, 184)
        paint.textSize = 11f * s
        c.drawText("DODGE BEST: $dodgeBest  •  REDMI WATCH HUB", cx, h - 14f * s, paint)

        return quantizeBitmap240(bmp, dither = false)
    }

    /**
     * Renders upcoming Calendar Events & Notes with full date & time directly onto a
     * Watch 5 Active (320x385) or Watch 5 Lite (410x502) .bin watchface!
     */
    fun renderAgendaNotesWatchfaceBitmap(
        isLite: Boolean,
        items: List<AgendaDisplayItem>,
        headerTitle: String = "LỊCH & GHI CHÚ"
    ): Bitmap {
        val w = if (isLite) 410 else 320
        val h = if (isLite) 502 else 385
        val s = if (isLite) 1.28f else 1f
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        c.drawColor(Color.rgb(6, 10, 18))

        val hudH = if (isLite) 76f else 60f
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)

        // Top live clock + battery HUD bar
        paint.color = Color.rgb(12, 20, 34)
        c.drawRect(0f, 0f, w.toFloat(), hudH, paint)
        paint.color = Color.rgb(109, 228, 245)
        c.drawRect(0f, hudH - 2f, w.toFloat(), hudH, paint)

        val colX = if (isLite) 98f else 79f
        val colY1 = if (isLite) 30f else 24f
        val colY2 = if (isLite) 48f else 39f
        val dotSz = if (isLite) 6f else 5f
        paint.color = Color.rgb(52, 211, 153)
        c.drawRect(colX, colY1, colX + dotSz, colY1 + dotSz, paint)
        c.drawRect(colX, colY2, colX + dotSz, colY2 + dotSz, paint)
        paint.color = Color.rgb(148, 163, 184)
        paint.textSize = if (isLite) 15f else 12f
        paint.typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
        paint.textAlign = Paint.Align.RIGHT
        c.drawText("BAT", if (isLite) 330f else 255f, if (isLite) 46f else 38f, paint)

        // Section title
        paint.textAlign = Paint.Align.CENTER
        paint.color = Color.rgb(186, 251, 102)
        paint.textSize = 14f * s
        paint.typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        c.drawText(headerTitle.take(26), w / 2f, hudH + 20f * s, paint)

        val topStart = hudH + 28f * s
        val visible = items.take(5)
        if (visible.isEmpty()) {
            paint.color = Color.rgb(133, 133, 142)
            paint.textSize = 13f * s
            c.drawText("Chưa có lịch / ghi chú nào", w / 2f, topStart + 50f * s, paint)
            return quantizeBitmap240(bmp, dither = false)
        }

        val padX = 10f * s
        val gap = 6f * s
        val cardH = ((h - topStart - 10f * s - gap * (visible.size - 1)) / visible.size).coerceAtMost(58f * s)
        val dtPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            textSize = 10.5f * s
        }
        val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            textSize = 12.5f * s
            color = Color.WHITE
        }

        visible.forEachIndexed { idx, item ->
            val top = topStart + idx * (cardH + gap)
            val rect = RectF(padX, top, w - padX, top + cardH)
            paint.color = Color.rgb(20, 24, 34)
            c.drawRoundRect(rect, 8f * s, 8f * s, paint)

            val accent = if (item.isEvent) Color.rgb(109, 228, 245) else Color.rgb(186, 251, 102)
            paint.color = accent
            c.drawRoundRect(RectF(padX, top, padX + 4f * s, top + cardH), 3f * s, 3f * s, paint)

            dtPaint.color = accent
            c.drawText(item.headerDateTime.take(30), padX + 10f * s, top + 16f * s, dtPaint)

            val tagPrefix = if (item.isEvent) "[L] " else "[N] "
            c.drawText((tagPrefix + item.title).take(30), padX + 10f * s, top + 34f * s, titlePaint)
        }

        return quantizeBitmap240(bmp, dither = false)
    }

    /**
     * Fast 240-color quantizer (6x6x6 RGB cube = 216 + 24 pure grays = 240 <= 256 colors)
     * with optional Floyd-Steinberg dithering so photos look crisp and compress cleanly.
     */
    private fun quantizeBitmap240(src: Bitmap, dither: Boolean): Bitmap {
        val w = src.width
        val h = src.height
        val pixels = IntArray(w * h)
        src.getPixels(pixels, 0, w, 0, 0, w, h)

        // Check if already <= 240 unique colors (e.g. crisp QR code!) -> skip quantization!
        val uniq = HashSet<Int>(256)
        var underLimit = true
        for (px in pixels) {
            uniq.add(px or (0xFF shl 24))
            if (uniq.size > 240) {
                underLimit = false
                break
            }
        }
        if (underLimit) return src

        // Build 6x6x6 RGB cube + 24 gray ramp palette (240 entries)
        val levels = intArrayOf(0, 51, 102, 153, 204, 255)
        val rBuf = IntArray(w * h)
        val gBuf = IntArray(w * h)
        val bBuf = IntArray(w * h)
        for (i in pixels.indices) {
            val c = pixels[i]
            rBuf[i] = (c shr 16) and 0xFF
            gBuf[i] = (c shr 8) and 0xFF
            bBuf[i] = c and 0xFF
        }

        val out = IntArray(w * h)
        for (y in 0 until h) {
            for (x in 0 until w) {
                val idx = y * w + x
                val r = rBuf[idx].coerceIn(0, 255)
                val g = gBuf[idx].coerceIn(0, 255)
                val b = bBuf[idx].coerceIn(0, 255)

                // Nearest in 6x6x6 cube
                val qr = levels[(r * 5 + 127) / 255]
                val qg = levels[(g * 5 + 127) / 255]
                val qb = levels[(b * 5 + 127) / 255]
                val dCube = (r - qr) * (r - qr) + (g - qg) * (g - qg) + (b - qb) * (b - qb)

                // Nearest in 24-step gray ramp
                val gray = ((r * 30 + g * 59 + b * 11) / 100)
                val gIdx = (gray * 23 + 127) / 255
                val qGray = (gIdx * 255) / 23
                val dGray = (r - qGray) * (r - qGray) + (g - qGray) * (g - qGray) + (b - qGray) * (b - qGray)

                val nr: Int
                val ng: Int
                val nb: Int
                if (dGray < dCube) {
                    nr = qGray; ng = qGray; nb = qGray
                } else {
                    nr = qr; ng = qg; nb = qb
                }
                out[idx] = (0xFF shl 24) or (nr shl 16) or (ng shl 8) or nb

                if (dither) {
                    val er = r - nr
                    val eg = g - ng
                    val eb = b - nb
                    if (x + 1 < w) {
                        val n1 = idx + 1
                        rBuf[n1] += (er * 7) / 16; gBuf[n1] += (eg * 7) / 16; bBuf[n1] += (eb * 7) / 16
                    }
                    if (y + 1 < h) {
                        if (x > 0) {
                            val n2 = idx + w - 1
                            rBuf[n2] += (er * 3) / 16; gBuf[n2] += (eg * 3) / 16; bBuf[n2] += (eb * 3) / 16
                        }
                        val n3 = idx + w
                        rBuf[n3] += (er * 5) / 16; gBuf[n3] += (eg * 5) / 16; bBuf[n3] += (eb * 5) / 16
                        if (x + 1 < w) {
                            val n4 = idx + w + 1
                            rBuf[n4] += er / 16; gBuf[n4] += eg / 16; bBuf[n4] += eb / 16
                        }
                    }
                }
            }
        }
        val res = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        res.setPixels(out, 0, w, 0, 0, w, h)
        return res
    }

    // ==================== 3. Gen2 Indexed-8 RFC 1951 Encoder (MIT WristNav-OS) ====================

    private class BitWriter {
        val data = ByteArrayOutputStream()
        var pending = 0
        var bits = 0

        fun put(value: Int, width: Int) {
            pending = pending or (value shl bits)
            bits += width
            while (bits >= 8) {
                data.write(pending and 0xFF)
                bits -= 8
                pending = pending ushr 8
            }
        }

        fun finish(): ByteArray {
            if (bits > 0) {
                data.write(pending and 0xFF)
                bits = 0
                pending = 0
            }
            return data.toByteArray()
        }
    }

    private fun align4(src: ByteArray): ByteArray {
        val rem = src.size and 3
        if (rem == 0) return src
        return src + ByteArray(4 - rem)
    }

    private fun reverseBits(v: Int, n: Int): Int {
        var x = v
        var r = 0
        for (i in 0 until n) {
            r = (r shl 1) or (x and 1)
            x = x ushr 1
        }
        return r
    }

    private fun buildCodes(freq: IntArray): Pair<IntArray, Array<IntArray?>> {
        val symbols = ArrayList<Int>()
        for (i in freq.indices) if (freq[i] > 0) symbols.add(i)
        symbols.sortWith(compareByDescending<Int> { freq[it] }.thenBy { it })
        if (symbols.size == 1) {
            symbols.add(if (symbols[0] == 0) 1 else 0)
        }
        val width = 32 - Integer.numberOfLeadingZeros(symbols.size - 1)
        val shortCount = (1 shl width) - symbols.size
        val maxSym = symbols.maxOrNull() ?: 0
        val lengths = IntArray(maxSym + 1)
        for (i in symbols.indices) {
            lengths[symbols[i]] = width - if (i < shortCount) 1 else 0
        }
        val table = arrayOfNulls<IntArray>(maxSym + 1)
        var code = 0
        var last = 0
        val byLen = symbols.sortedWith(compareBy<Int> { lengths[it] }.thenBy { it })
        for (s in byLen) {
            val n = lengths[s]
            code = code shl (n - last)
            table[s] = intArrayOf(reverseBits(code, n), n)
            code += 1
            last = n
        }
        return Pair(lengths, table)
    }

    private val LENGTH_BASE = intArrayOf(
        3, 4, 5, 6, 7, 8, 9, 10, 11, 13, 15, 17, 19, 23, 27, 31,
        35, 43, 51, 59, 67, 83, 99, 115, 131, 163, 195, 227, 258
    )
    private val DIST_BASE = intArrayOf(
        1, 2, 3, 4, 5, 7, 9, 13, 17, 25, 33, 49, 65, 97, 129, 193, 257,
        385, 513, 769, 1025, 1537, 2049, 3073, 4097
    )
    private val CL_ORDER = intArrayOf(16, 17, 18, 0, 8, 7, 9, 6, 10, 5, 11, 4, 12, 3, 13, 2, 14, 1, 15)

    private fun bisectRight(arr: IntArray, x: Int): Int {
        var lo = 0
        var hi = arr.size
        while (lo < hi) {
            val mid = (lo + hi) ushr 1
            if (x < arr[mid]) hi = mid else lo = mid + 1
        }
        return lo
    }

    private fun tokenize(raw: ByteArray, stride: Int, onToken: (sym: Int, extra: Int, d: Int, distExtra: Int) -> Unit) {
        val candidates = intArrayOf(1, stride, 2 * stride, 4 * stride, 8 * stride)
        var i = 0
        val total = raw.size
        while (i < total) {
            var bestLen = 2
            var bestDist = 0
            for (back in candidates) {
                if (i < back || bestLen == 258) break
                var n = 0
                val maxN = minOf(258, total - i)
                while (n < maxN && raw[i + n] == raw[i + n - back]) n++
                if (n > bestLen) {
                    bestLen = n
                    bestDist = back
                }
            }
            if (bestLen < 3) {
                onToken(raw[i].toInt() and 0xFF, 0, 0, 0)
                i += 1
            } else {
                val lcode = bisectRight(LENGTH_BASE, bestLen) - 1
                val d = bisectRight(DIST_BASE, bestDist) - 1
                onToken(257 + lcode, bestLen - LENGTH_BASE[lcode], d, bestDist - DIST_BASE[d])
                i += bestLen
            }
        }
        onToken(256, 0, 0, 0)
    }

    /**
     * Encodes an ARGB Bitmap (<= 256 unique colors) into a full Gen2 0x0c28 image chunk
     * (12-byte descriptor header + Gen2 frame payload, 4-byte aligned).
     */
    fun encodeGen2ImageChunk(bmp: Bitmap): ByteArray {
        val w = bmp.width
        val h = bmp.height
        val pixels = IntArray(w * h)
        bmp.getPixels(pixels, 0, w, 0, 0, w, h)

        val palMap = LinkedHashMap<Int, Int>(256)
        val stride = w + 1
        val raw = ByteArray(stride * h)
        var rIdx = 0
        for (y in 0 until h) {
            raw[rIdx++] = 0 // PNG row filter byte 0
            for (x in 0 until w) {
                val px = pixels[y * w + x] or (0xFF shl 24)
                var pi = palMap[px]
                if (pi == null) {
                    pi = palMap.size
                    if (pi >= 256) {
                        // Safety fallback to index 0 if somehow >256
                        pi = 0
                    } else {
                        palMap[px] = pi
                    }
                }
                raw[rIdx++] = pi.toByte()
            }
        }

        // Pass 1: gather frequencies
        val litFreq = IntArray(286)
        val distFreq = IntArray(30)
        var hasDist = false
        tokenize(raw, stride) { sym, _, d, _ ->
            litFreq[sym]++
            if (sym > 256) {
                distFreq[d]++
                hasDist = true
            }
        }
        if (!hasDist) distFreq[0] = 1

        val (llRaw, litTable) = buildCodes(litFreq)
        val (dl, distTable) = buildCodes(distFreq)
        // Ensure ll has at least 257 entries (RFC 1951 HLIT >= 257)
        val ll = if (llRaw.size < 257) llRaw.copyOf(257) else llRaw

        val clFreq = IntArray(19)
        for (n in ll) clFreq[n]++
        for (n in dl) clFreq[n]++
        val (clRaw, alphabet) = buildCodes(clFreq)
        val cl = IntArray(19)
        for (i in clRaw.indices) if (i < 19) cl[i] = clRaw[i]

        val hdrWriter = BitWriter()
        hdrWriter.put(ll.size - 257, 5)
        hdrWriter.put(dl.size - 1, 5)
        hdrWriter.put(15, 4) // HCLEN = 19 - 4 = 15
        for (s in CL_ORDER) hdrWriter.put(cl[s], 3)
        for (n in ll) {
            val c = alphabet[n]!!
            hdrWriter.put(c[0], c[1])
        }
        for (n in dl) {
            val c = alphabet[n]!!
            hdrWriter.put(c[0], c[1])
        }
        val treeHeader = align4(hdrWriter.finish())

        // Pass 2: encode single strip
        val stripWriter = BitWriter()
        stripWriter.put(5, 3) // BFINAL=1, BTYPE=10 (dynamic)
        tokenize(raw, stride) { sym, extra, d, distExtra ->
            val lc = litTable[sym]!!
            stripWriter.put(lc[0], lc[1])
            if (sym > 256) {
                val lExtraBits = if (sym == 285) 0 else maxOf(0, (sym - 261) / 4)
                if (lExtraBits > 0) stripWriter.put(extra, lExtraBits)
                val dc = distTable[d]!!
                stripWriter.put(dc[0], dc[1])
                val dExtraBits = maxOf(0, d / 2 - 1)
                if (dExtraBits > 0) stripWriter.put(distExtra, dExtraBits)
            }
        }
        val stripChunk = align4(stripWriter.finish())

        // Assemble Gen2 metadata + body
        val palCount = palMap.size
        val meta = ByteArrayOutputStream()
        meta.write(byteArrayOf(0x43, 0x08, 0x20, 0x00))
        fun writeU16BE(out: ByteArrayOutputStream, v: Int) {
            out.write((v ushr 8) and 0xFF); out.write(v and 0xFF)
        }
        fun writeU32BE(out: ByteArrayOutputStream, v: Int) {
            out.write((v ushr 24) and 0xFF); out.write((v ushr 16) and 0xFF)
            out.write((v ushr 8) and 0xFF); out.write(v and 0xFF)
        }
        writeU16BE(meta, w)
        writeU16BE(meta, h)
        if (palCount == 256) {
            writeU16BE(meta, 0); writeU16BE(meta, 256)
        } else {
            writeU16BE(meta, palCount); writeU16BE(meta, 0)
        }
        // Palette in BGRA order
        for (px in palMap.keys) {
            meta.write(px and 0xFF)          // B
            meta.write((px ushr 8) and 0xFF) // G
            meta.write((px ushr 16) and 0xFF)// R
            meta.write((px ushr 24) and 0xFF)// A
        }
        writeU16BE(meta, h) // rows per strip
        writeU16BE(meta, 1) // 1 strip
        val metaBytes = meta.toByteArray()

        val base = 4 + metaBytes.size + 4 // +4 for len field, +4 for 1 strip offset
        val stripOffset = base + treeHeader.size
        val body = treeHeader + stripChunk
        val totalFrameLen = base + body.size

        // Frame payload: u32 LE (w*h), u32 LE (0), u32 BE (totalFrameLen), meta, u32 BE (stripOffset), aligned body
        val frame = ByteArrayOutputStream()
        val le8 = ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN)
            .putInt(w * h).putInt(0).array()
        frame.write(le8)
        writeU32BE(frame, totalFrameLen)
        frame.write(metaBytes)
        writeU32BE(frame, stripOffset)
        frame.write(align4(body))
        val frameBytes = frame.toByteArray()

        // 12-byte 0x0c28 descriptor header: u32 LE (0x0c28), u16 LE (w), u16 LE (h), u32 LE (frameBytes.size)
        val desc = ByteBuffer.allocate(12).order(ByteOrder.LITTLE_ENDIAN)
            .putInt(0x00000C28)
            .putShort(w.toShort())
            .putShort(h.toShort())
            .putInt(frameBytes.size)
            .array()

        return desc + frameBytes
    }

    // ==================== 4. Template .bin Patcher & Export ====================

    /**
     * Builds a complete, hardware-safe Gen2 .bin watchface on-device by patching
     * assets/wf_template_3651.bin (Watch 5 Active) or wf_template_3652.bin (Watch 5 Lite).
     */
    fun buildWatchfaceBin(
        context: Context,
        isLite: Boolean,
        customBg: Bitmap,
        title: String,
        uniqueNumericId: String
    ): ByteArray {
        val assetName = if (isLite) "wf_template_3652.bin" else "wf_template_3651.bin"
        val tpl = context.assets.open(assetName).use { it.readBytes() }
        val bb = ByteBuffer.wrap(tpl).order(ByteOrder.LITTLE_ENDIAN)

        val oldBodySize = bb.getInt(0x20)
        val imgTbl = bb.getInt(0xC4)
        val ilCnt = bb.getInt(0xC8)
        val ilTbl = bb.getInt(0xCC)

        val bgOff = bb.getInt(imgTbl + 8)
        val oldBgSize = bb.getInt(imgTbl + 12)

        val newBgChunk = encodeGen2ImageChunk(customBg)
        val delta = newBgChunk.size - oldBgSize
        val newBodySize = oldBodySize + delta

        // Build patched prefix (0..bgOff) + newBgChunk + middle widgets/digits (bgOff+oldBgSize..oldBodySize) + tail preview
        val prefix = tpl.copyOfRange(0, bgOff)
        val middle = tpl.copyOfRange(bgOff + oldBgSize, oldBodySize)

        val pbb = ByteBuffer.wrap(prefix).order(ByteOrder.LITTLE_ENDIAN)
        // Update body sizes (preview offset at 0x20 and 0xac)
        pbb.putInt(0x20, newBodySize)
        pbb.putInt(0xAC, newBodySize)
        // Update unique 9-digit Xiaomi ID at 0x28
        val cleanId = uniqueNumericId.filter { it.isDigit() }.take(9).padStart(9, '1')
        val idBytes = cleanId.toByteArray(Charsets.US_ASCII)
        for (i in 0 until 9) prefix[0x28 + i] = idBytes[i]
        // Update ASCII title at 0x68 (max 24 chars, zero-padded)
        val cleanTitle = toAsciiSafe(title).ifBlank { "Watch5QR" }.take(24)
        val tBytes = cleanTitle.toByteArray(Charsets.US_ASCII)
        for (i in 0 until 28) prefix[0x68 + i] = if (i < tBytes.size) tBytes[i] else 0
        // Update background entry size
        pbb.putInt(imgTbl + 12, newBgChunk.size)
        // Shift image-list offsets (clock & battery digit sprites)
        for (i in 0 until ilCnt) {
            val entryOff = ilTbl + i * 16 + 8
            pbb.putInt(entryOff, pbb.getInt(entryOff) + delta)
        }

        val out = ByteArrayOutputStream(prefix.size + newBgChunk.size + middle.size + newBgChunk.size)
        out.write(prefix)
        out.write(newBgChunk)
        out.write(middle)
        out.write(newBgChunk) // Tail preview uses the exact same crisp rendered frame!
        return out.toByteArray()
    }

    fun saveBinToDownloads(context: Context, fileName: String, data: ByteArray): Pair<File, String> {
        val safeName = fileName.replace(Regex("[^A-Za-z0-9_.-]"), "_")
        val cacheDir = File(context.cacheDir, "watchfaces").apply { mkdirs() }
        val localFile = File(cacheDir, safeName)
        localFile.writeBytes(data)

        var savedDisplay = "Downloads/Watch5Faces/$safeName"
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                // Xóa file trùng tên trước khi insert để tránh sinh "(1)"
                val projection = arrayOf(MediaStore.MediaColumns._ID)
                val selection = "${MediaStore.MediaColumns.DISPLAY_NAME}=? AND ${MediaStore.MediaColumns.RELATIVE_PATH} LIKE ?"
                val selectionArgs = arrayOf(safeName, "%Watch5Faces%")
                context.contentResolver.query(MediaStore.Downloads.EXTERNAL_CONTENT_URI, projection, selection, selectionArgs, null)?.use { cursor ->
                    while (cursor.moveToNext()) {
                        val id = cursor.getLong(0)
                        context.contentResolver.delete(MediaStore.Downloads.EXTERNAL_CONTENT_URI.buildUpon().appendPath(id.toString()).build(), null, null)
                    }
                }
                val values = ContentValues().apply {
                    put(MediaStore.MediaColumns.DISPLAY_NAME, safeName)
                    put(MediaStore.MediaColumns.MIME_TYPE, "application/octet-stream")
                    put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/Watch5Faces")
                }
                val uri = context.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                if (uri != null) {
                    context.contentResolver.openOutputStream(uri)?.use { it.write(data) }
                }
            } else {
                @Suppress("DEPRECATION")
                val dl = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "Watch5Faces")
                dl.mkdirs()
                File(dl, safeName).writeBytes(data)
            }
        } catch (e: Exception) {
            savedDisplay = "Cache/${safeName} (${e.message})"
        }
        return Pair(localFile, savedDisplay)
    }
}
