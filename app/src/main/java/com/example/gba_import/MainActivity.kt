package com.example.gba_import

import androidx.appcompat.app.AppCompatActivity
import android.os.Bundle
import android.widget.TextView
import com.example.gba_import.databinding.ActivityMainBinding

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        // Example of a call to a native method -> Change
        // binding.sampleText.text = stringFromJNI()
        val romFile = java.io.File(getExternalFilesDir(null), "test.gba")

        if(!romFile.exists()){
            binding.sampleText.text = "ROM not found :\n${romFile.absolutePath}"
            return
        }

        val bitmap = android.graphics.Bitmap.createBitmap(
            240, 160, android.graphics.Bitmap.Config.ARGB_8888)

        Thread {
            val result = loadRom(romFile.absolutePath, bitmap)
            runOnUiThread {
                binding.gameScreen.setImageBitmap(bitmap)
                binding.sampleText.text = result
            }
        }.start()
    }

    /**
     * A native method that is implemented by the 'gba_import' native library,
     * which is packaged with this application.
     */
    external fun stringFromJNI(): String
    external fun loadRom(path: String, bitmap: android.graphics.Bitmap): String

    companion object {
        // Used to load the 'gba_import' library on application startup.
        init {
            System.loadLibrary("gba_import")
        }
    }
}