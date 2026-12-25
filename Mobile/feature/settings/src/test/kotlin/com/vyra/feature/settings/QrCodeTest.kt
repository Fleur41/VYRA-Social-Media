package com.vyra.feature.settings

import com.google.zxing.BinaryBitmap
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeReader
import org.junit.Assert.assertEquals
import org.junit.Test

class QrCodeTest {
    @Test fun `a scanner reads back the same link`() {
        val uri = "otpauth://totp/VYRA:amina.k?secret=JBSWY3DPEHPK3PXPJBSWY3DPEHPK3PXP&issuer=VYRA&algorithm=SHA1&digits=6&period=30"
        val rows = qrCode(uri)
        val scale = 4
        val side = (rows.size + 8) * scale
        val pixels = IntArray(side * side) { i ->
            val dark = rows.getOrNull(i / side / scale - 4)?.getOrNull(i % side / scale - 4) == true
            if (dark) 0xFF000000.toInt() else 0xFFFFFFFF.toInt()
        }
        val image = BinaryBitmap(HybridBinarizer(RGBLuminanceSource(side, side, pixels)))
        assertEquals(uri, QRCodeReader().decode(image).text)
    }
}
