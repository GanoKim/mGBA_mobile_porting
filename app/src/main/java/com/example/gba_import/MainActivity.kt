package com.example.gba_import

import androidx.appcompat.app.AppCompatActivity
import android.os.Bundle
import com.example.gba_import.databinding.ActivityMainBinding
import androidx.core.graphics.createBitmap

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    @Volatile private var running = false
    private var emuThread: Thread? = null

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

        val bitmap = createBitmap(240, 160)
        binding.gameScreen.setImageBitmap(bitmap)

        running = true
        emuThread = Thread {    // Thread 가 코어 생성, 실행, 정리 = 코어를 소유
            val handle = nativeCreate(romFile.absolutePath) // 코어 생성
            if (handle == 0L) {
                runOnUiThread { binding.sampleText.text = "Failed to load ROM" }
                return@Thread   // Kotlin lambda 에서 탈출
            }

            val frameNs = (1_000_000_000.0 / 59.7275).toLong()  // 한 프레임에 16.74ms 사용
            var nextFrame = System.nanoTime()   // 시작 시각
            var frames = 0
            var fpsTimer = System.nanoTime()

            while (running) {
                nativeRunFrame(handle, bitmap)
                binding.gameScreen.postInvalidate()

                frames++
                val now = System.nanoTime()
                if(now - fpsTimer >= 1_000_000_000L){
                    val fps = frames
                    runOnUiThread { binding.sampleText.text = "FPS: $fps" }
                    frames = 0
                    fpsTimer = now
                }

                nextFrame += frameNs        // 다음 프레임 목표 시각 = 이전 목표 + 16.74ms
                val sleepNs = nextFrame - System.nanoTime() // 목표까지 남은 시간
                if(sleepNs > 0){    // 남은 시간 만큼 sleep
                    Thread.sleep(sleepNs / 1_000_000, (sleepNs % 1_000_000).toInt())
                }
                else{ nextFrame = System.nanoTime() }
            }

            nativeDestroy(handle)       // 코어 정리
        }.also {it.start()}
    }

    override fun onDestroy(){
        running = false
        emuThread?.join()
        super.onDestroy()
    }

    /**
     * A native method that is implemented by the 'gba_import' native library,
     * which is packaged with this application.
     */
    external fun stringFromJNI(): String

    external fun nativeCreate(path: String): Long
    external fun nativeRunFrame(handle: Long, bitmap:android.graphics.Bitmap)
    external fun nativeDestroy(handle: Long)

    companion object {
        // Used to load the 'gba_import' library on application startup.
        init {
            System.loadLibrary("gba_import")
        }
    }
}