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
        binding.sampleText.text = if(romFile.exists()){
            loadRom(romFile.absolutePath)
        }
        else{
            "ROM not found :\n${romFile.absolutePath}"
        }
    }

    /**
     * A native method that is implemented by the 'gba_import' native library,
     * which is packaged with this application.
     */
    external fun stringFromJNI(): String
    external fun loadRom(path: String): String

    companion object {
        // Used to load the 'gba_import' library on application startup.
        init {
            System.loadLibrary("gba_import")
        }
    }
}