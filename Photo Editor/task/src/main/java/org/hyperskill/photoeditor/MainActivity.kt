package org.hyperskill.photoeditor

import android.Manifest
import android.content.ContentValues
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
import android.widget.Button
import android.widget.ImageView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.PermissionChecker
import androidx.core.graphics.drawable.toBitmap
import androidx.lifecycle.lifecycleScope
import com.google.android.material.slider.Slider
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.GlobalScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlin.math.exp
import kotlin.math.pow

class MainActivity : AppCompatActivity() {

    private lateinit var currentImage: ImageView
    private lateinit var galleryButton: Button
    private lateinit var saveButton: Button
    private lateinit var brightnessFilter: Slider
    private lateinit var contrastFilter: Slider
    private lateinit var saturationFilter: Slider
    private lateinit var gammaFilter: Slider
    private lateinit var sourceBitmap: Bitmap
    private var lastJob: Job? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        bindViews()
        bindActions()

        //do not change this line
        currentImage.setImageBitmap(createBitmap())
        sourceBitmap = currentImage.drawable.toBitmap()
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)

        when (requestCode) {
            0 -> {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    savePicture()
                } else if (grantResults.isNotEmpty() && grantResults.first() == PackageManager.PERMISSION_GRANTED) {
                    saveButton.callOnClick()
                } else {
                    Toast.makeText(this, "Permission denied", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    // do not change this function
    fun createBitmap(): Bitmap {
        val width = 200
        val height = 100
        val pixels = IntArray(width * height)

        // get pixel array from source
        var R: Int
        var G: Int
        var B: Int
        var index: Int

        for (y in 0 until height) {
            for (x in 0 until width) {
                // get current index in 2D-matrix
                index = y * width + x
                // get color
                R = x % 100 + 40
                G = y % 100 + 80
                B = (x + y) % 100 + 120

                pixels[index] = Color.rgb(R, G, B)
            }
        }

        // output bitmap
        val bitmapOut = Bitmap.createBitmap(width, height, Bitmap.Config.RGB_565)
        bitmapOut.setPixels(pixels, 0, width, 0, 0, width, height)
        return bitmapOut
    }

    private fun bindViews() {
        currentImage = findViewById(R.id.ivPhoto)
        galleryButton = findViewById(R.id.btnGallery)
        saveButton = findViewById(R.id.btnSave)
        brightnessFilter = findViewById(R.id.slBrightness)
        contrastFilter = findViewById(R.id.slContrast)
        saturationFilter = findViewById(R.id.slSaturation)
        gammaFilter = findViewById(R.id.slGamma)
    }

    private fun bindActions() {
        bindGalleryButtonAction()
        bindSaveButtonAction()
        brightnessFilter.addOnChangeListener { _, value, _ ->
            editPhoto(
                value.toDouble(),
                contrastFilter.value.toDouble(),
                saturationFilter.value.toDouble(),
                gammaFilter.value.toDouble()
            )
        }
        contrastFilter.addOnChangeListener { _, value, _ ->
            editPhoto(
                brightnessFilter.value.toDouble(),
                value.toDouble(),
                saturationFilter.value.toDouble(),
                gammaFilter.value.toDouble()
            )
        }
        saturationFilter.addOnChangeListener { _, value, _ ->
            editPhoto(
                brightnessFilter.value.toDouble(),
                contrastFilter.value.toDouble(),
                value.toDouble(),
                gammaFilter.value.toDouble()
            )
        }
        gammaFilter.addOnChangeListener { _, value, _ ->
            editPhoto(
                brightnessFilter.value.toDouble(),
                contrastFilter.value.toDouble(),
                saturationFilter.value.toDouble(),
                value.toDouble()
            )
        }
    }

    private fun bindGalleryButtonAction() {
        val activityResultLauncher = registerForActivityResult(StartActivityForResult()) { result ->
            if (result.resultCode == RESULT_OK) {
                val photoUri = result.data?.data ?: return@registerForActivityResult
                currentImage.setImageURI(photoUri)
                sourceBitmap = currentImage.drawable.toBitmap()
                brightnessFilter.value = 0.toFloat()
                contrastFilter.value = 0.toFloat()
                saturationFilter.value = 0.toFloat()
                gammaFilter.value = 1.toFloat()
            }
        }
        val galleryIntent = Intent(Intent.ACTION_PICK, MediaStore.Images.Media.EXTERNAL_CONTENT_URI)

        galleryButton.setOnClickListener { activityResultLauncher.launch(galleryIntent) }
    }

    private fun bindSaveButtonAction() {
        saveButton.setOnClickListener {
            if (checkSavePermission()) {
                savePicture()
            } else {
                ActivityCompat.requestPermissions(
                    this,
                    arrayOf(Manifest.permission.WRITE_EXTERNAL_STORAGE),
                    0
                )
            }
        }
    }

    private fun editPhoto(brightness: Double, contrast: Double, saturation: Double, gamma: Double) {
        lastJob?.cancel()
        lastJob = lifecycleScope.launch(Dispatchers.Default) {
            val workingBitmap = sourceBitmap.copy(Bitmap.Config.RGB_565, true)
            val avgBrightness: Deferred<Int> = this.async {
                changeBrightness(workingBitmap, brightness).toInt()
            }

            changeContrast(workingBitmap, contrast, avgBrightness.await())
            changeSaturation(workingBitmap, saturation)
            changeGamma(workingBitmap, gamma)
            ensureActive()
            runOnUiThread { currentImage.setImageBitmap(workingBitmap) }
        }
    }

    private fun changeBrightness(bitmap: Bitmap, brightness: Double): Double {
        val pixels = IntArray(bitmap.width * bitmap.height)
        var brightnessAcc = 0.0

        bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)

        for (i in pixels.indices) {
            val newRed = Color.red(pixels[i]) + brightness
            val newGreen = Color.green(pixels[i]) + brightness
            val newBlue = Color.blue(pixels[i]) + brightness
            pixels[i] = Color.rgb(
                newRed.toInt().coerceIn(0, 255),
                newGreen.toInt().coerceIn(0, 255),
                newBlue.toInt().coerceIn(0, 255)
            )

            brightnessAcc += Color.red(pixels[i]) + Color.green(pixels[i]) + Color.blue(pixels[i])
        }
        bitmap.setPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
        return brightnessAcc / (bitmap.width * bitmap.height * 3)
    }

    private fun changeContrast(bitmap: Bitmap, contrast: Double, avgBrightness: Int) {
        val pixels = IntArray(bitmap.width * bitmap.height)
        val alpha = (255 + contrast) / (255 - contrast)

        bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
        for (i in pixels.indices) {
            val newRed = alpha * (Color.red(pixels[i]) - avgBrightness) + avgBrightness
            val newGreen = alpha * (Color.green(pixels[i]) - avgBrightness) + avgBrightness
            val newBlue = alpha * (Color.blue(pixels[i]) - avgBrightness) + avgBrightness
            pixels[i] = Color.rgb(
                newRed.toInt().coerceIn(0, 255),
                newGreen.toInt().coerceIn(0, 255),
                newBlue.toInt().coerceIn(0, 255)
            )
        }
        bitmap.setPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
    }

    private fun changeSaturation(bitmap: Bitmap, saturation: Double) {
        val pixels = IntArray(bitmap.width * bitmap.height)
        val alpha = (255 + saturation) / (255 - saturation)

        bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
        for (i in pixels.indices) {
            val rgbAvg =
                (Color.red(pixels[i]) + Color.green(pixels[i]) + Color.blue(pixels[i])).toDouble() / 3
            val newRed = alpha * (Color.red(pixels[i]) - rgbAvg) + rgbAvg
            val newGreen = alpha * (Color.green(pixels[i]) - rgbAvg) + rgbAvg
            val newBlue = alpha * (Color.blue(pixels[i]) - rgbAvg) + rgbAvg
            pixels[i] = Color.rgb(
                newRed.toInt().coerceIn(0, 255),
                newGreen.toInt().coerceIn(0, 255),
                newBlue.toInt().coerceIn(0, 255)
            )
        }
        bitmap.setPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
    }

    private fun changeGamma(bitmap: Bitmap, gamma: Double) {
        val pixels = IntArray(bitmap.width * bitmap.height)

        bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
        for (i in pixels.indices) {
            val newRed = 255 * (Color.red(pixels[i]).toDouble() / 255).pow(gamma)
            val newGreen = 255 * (Color.green(pixels[i]).toDouble() / 255).pow(gamma)
            val newBlue = 255 * (Color.blue(pixels[i]).toDouble() / 255).pow(gamma)
            pixels[i] = Color.rgb(
                newRed.toInt().coerceIn(0, 255),
                newGreen.toInt().coerceIn(0, 255),
                newBlue.toInt().coerceIn(0, 255)
            )
        }
        bitmap.setPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
    }

    private fun checkSavePermission(): Boolean {
        return when {
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.M -> this.checkSelfPermission(
                Manifest.permission.WRITE_EXTERNAL_STORAGE
            ) == PackageManager.PERMISSION_GRANTED

            else -> PermissionChecker.checkSelfPermission(
                this,
                Manifest.permission.WRITE_EXTERNAL_STORAGE
            ) == PermissionChecker.PERMISSION_GRANTED
        }
    }

    private fun savePicture() {
        val pictureBitmap = currentImage.drawable.toBitmap()
        val values = ContentValues()
        values.put(MediaStore.Images.Media.DATE_TAKEN, System.currentTimeMillis())
        values.put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
        values.put(MediaStore.Images.ImageColumns.WIDTH, pictureBitmap.width)
        values.put(MediaStore.Images.ImageColumns.HEIGHT, pictureBitmap.height)

        val uri =
            this.contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
                ?: return
        contentResolver.openOutputStream(uri)
            ?.use { pictureBitmap.compress(Bitmap.CompressFormat.JPEG, 100, it) }
    }
}