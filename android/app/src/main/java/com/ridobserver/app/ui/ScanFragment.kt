package com.ridobserver.app.ui

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.pm.PackageManager
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.core.content.ContextCompat
import androidx.fragment.app.Fragment
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import com.google.zxing.BarcodeFormat
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.LuminanceSource
import com.google.zxing.MultiFormatReader
import com.google.zxing.common.HybridBinarizer
import com.ridobserver.app.R
import com.ridobserver.app.data.Store
import java.util.concurrent.Executors

/** Camera QR / barcode tab — CameraX feed decoded by ZXing core, fully offline. */
class ScanFragment : Fragment() {
    private lateinit var preview: androidx.camera.view.PreviewView
    private lateinit var start: TextView
    private lateinit var stop: TextView
    private lateinit var result: TextView
    private val exec = Executors.newSingleThreadExecutor()
    private var running = false
    private val reader = MultiFormatReader()

    private val permLauncher = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) openCamera() else toast(getString(R.string.scan_perm_denied))
    }

    override fun onCreateView(i: LayoutInflater, c: ViewGroup?, s: Bundle?): View =
        i.inflate(R.layout.fragment_scan, c, false)

    override fun onViewCreated(v: View, s: Bundle?) {
        preview = v.findViewById(R.id.preview)
        start = v.findViewById(R.id.scanStart)
        stop = v.findViewById(R.id.scanStop)
        result = v.findViewById(R.id.scanResult)
        reader.setHints(mapOf(
            DecodeHintType.TRY_HARDER to true,
            DecodeHintType.POSSIBLE_FORMATS to listOf(
                BarcodeFormat.QR_CODE, BarcodeFormat.EAN_13, BarcodeFormat.EAN_8,
                BarcodeFormat.CODE_128, BarcodeFormat.CODE_39, BarcodeFormat.UPC_A,
                BarcodeFormat.UPC_E, BarcodeFormat.ITF, BarcodeFormat.CODABAR,
                BarcodeFormat.DATA_MATRIX, BarcodeFormat.AZTEC, BarcodeFormat.PDF_417)
        ))
        start.setOnClickListener {
            if (ContextCompat.checkSelfPermission(requireContext(), Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) openCamera()
            else permLauncher.launch(Manifest.permission.CAMERA)
        }
        stop.setOnClickListener { closeCamera() }
        v.findViewById<TextView>(R.id.scanCopy).setOnClickListener {
            val cm = requireContext().getSystemService(android.content.Context.CLIPBOARD_SERVICE) as ClipboardManager
            cm.setPrimaryClip(ClipData.newPlainText("scan", lastHit))
            toast(getString(R.string.scan_copied))
        }
        v.findViewById<TextView>(R.id.scanUse).setOnClickListener {
            if (lastHit.isNotEmpty()) {
                Store.setCfg("scanForCommands", lastHit)
                toast(getString(R.string.scan_sent))
            }
        }
    }

    private fun toast(m: String) = Toast.makeText(requireContext(), m, Toast.LENGTH_SHORT).show()

    private var lastHit = ""

    private fun openCamera() {
        val future = ProcessCameraProvider.getInstance(requireContext())
        future.addListener({
            try {
                val provider = future.get()
                val pv = Preview.Builder().build().also { it.setSurfaceProvider(preview.surfaceProvider) }
                val analysis = ImageAnalysis.Builder()
                    .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                    .build()
                analysis.setAnalyzer(exec) { img -> decode(img) }
                provider.unbindAll()
                provider.bindToLifecycle(this, CameraSelector.DEFAULT_BACK_CAMERA, pv, analysis)
                running = true
                start.isEnabled = false
                stop.isEnabled = true
                result.text = getString(R.string.scan_started)
            } catch (e: Exception) {
                result.text = e.message ?: getString(R.string.scan_perm_denied)
            }
        }, ContextCompat.getMainExecutor(requireContext()))
    }

    private fun closeCamera() {
        try {
            ProcessCameraProvider.getInstance(requireContext()).get().unbindAll()
        } catch (_: Exception) {}
        running = false
        start.isEnabled = true
        stop.isEnabled = false
    }

    private fun decode(img: ImageProxy) {
        try {
            val source = YuvLuminanceSource(img)
            val bitmap = BinaryBitmap(HybridBinarizer(source))
            val r = reader.decodeWithState(bitmap)
            val text = r.text
            reader.reset()
            if (text != lastHit) {
                lastHit = text
                view?.post { result.text = text }
            }
        } catch (_: Exception) {
            reader.reset()
        } finally {
            img.close()
        }
    }

    override fun onPause() { closeCamera(); super.onPause() }
    override fun onDestroyView() { exec.shutdown(); super.onDestroyView() }

    /** Luminance source straight from the Y plane (avoids a full YUV→RGB convert). */
    private class YuvLuminanceSource(img: ImageProxy) : LuminanceSource(img.width, img.height) {
        private val plane = img.planes[0]
        private val data = plane.buffer
        private val rowStride = plane.rowStride
        private val pixStride = plane.pixelStride

        override fun getRow(y: Int, row: ByteArray?): ByteArray {
            val out = row ?: ByteArray(width)
            var i = y * rowStride
            for (x in 0 until width) {
                out[x] = data.get(i + x * pixStride)
            }
            return out
        }

        override fun getMatrix(): ByteArray {
            val out = ByteArray(width * height)
            for (y in 0 until height) {
                System.arraycopy(getRow(y, null), 0, out, y * width, width)
            }
            return out
        }

        override fun crop(left: Int, top: Int, cw: Int, ch: Int): LuminanceSource {
            return super.crop(left, top, cw, ch) // not used at full-frame decode
        }
    }
}
