package com.example.gba_import

import androidx.appcompat.app.AppCompatActivity
import android.os.Bundle
import com.example.gba_import.databinding.ActivityMainBinding
import androidx.core.graphics.createBitmap
import android.annotation.SuppressLint
import android.view.MotionEvent
import android.view.View
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack

import android.util.Log // 진단용

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.os.Build
import android.view.SurfaceHolder   // SurfaceView 수정용

class MainActivity : AppCompatActivity() {  // 앱을 켰을 때 처음 뜨는 화면

    private lateinit var binding: ActivityMainBinding   // layout 접근 도구
    @Volatile private var running = false   // 게임 loop 를 계속 돌릴지 여부
    private var emuThread: Thread? = null   // Emulation Thread 를 가리킴
    @Volatile private var keys = 0          // key 입력용
    @Volatile private var paused =false     // 루프. 일시정지용

    //-----------------------
    private val surfaceLock = Any() // Surface lock용 빈 객체
    private var surfaceReady = false
    private var surfaceWidth = 0
    private var surfaceHeight = 0
    private val pixelPaint = Paint().apply{ isFilterBitmap = false }
    private val srcRect = Rect(0, 0, 240, 160)
    private val dstRect = Rect()
    //--surface--

    // Activity 가 처음 만들어질 때 Android 가 자동으로 호출 (lifecycle 함수)
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // XML 레이아웃을 읽어서 실제 화면 View (객체) 들로 만듦
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)    // 만든 화면을 이 Activity 에 표시

        // getExternalFilesDir : 앱 전용 저장폴더 = \sdcard\Android\data\com.example.gba_import\files
        // 파일을 여는게 아니라, 경로만 들고 있음
        val romFile = java.io.File(getExternalFilesDir(null), "test.gba")

        if(!romFile.exists()){  // 파일이 없으면 경로를 화면에 보여줌. 그 후 onCreate 로 끝냄
            binding.sampleText.text = "ROM not found :\n${romFile.absolutePath}"
            return
        }
        val saveFile = java.io.File(romFile.parentFile, romFile.nameWithoutExtension + ".sav")

        // GBA 화면 크기의 빈 그림 bitmap 을 만듦
        val bitmap = createBitmap(240, 160)
        // ImageView 에 이 Bitmap 을 한 번 연결. 이후에는 C++ 이 Bitmap 의 pixel 을 계속 바꿈
        // binding.gameScreen.setImageBitmap(bitmap)

        //ImageView -> SurfaceView
        binding.gameScreen.holder.addCallback(object: SurfaceHolder.Callback{
            override fun surfaceCreated(holder:SurfaceHolder) {}
            override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int){
                synchronized(surfaceLock){
                    surfaceWidth = width
                    surfaceHeight = height
                    surfaceReady = true
                }
            }

            override fun surfaceDestroyed(holder: SurfaceHolder){
                synchronized(surfaceLock){
                    surfaceReady = false
                }
            }
        })

        //key binding
        bindKey(binding.btnA, KEY_A)
        bindKey(binding.btnB, KEY_B)
        bindKey(binding.btnSelect, KEY_SELECT)
        bindKey(binding.btnStart, KEY_START)
        bindKey(binding.btnRight, KEY_RIGHT)
        bindKey(binding.btnLeft, KEY_LEFT)
        bindKey(binding.btnUp, KEY_UP)
        bindKey(binding.btnDown, KEY_DOWN)
        bindKey(binding.btnR, KEY_R)
        bindKey(binding.btnL, KEY_L)

        // Emulation Thread
        running = true
        emuThread = Thread {    // Thread 가 코어 생성, 실행, 정리 = 코어를 소유
            val audioManager = getSystemService(AUDIO_SERVICE) as android.media.AudioManager
            val sampleRate = audioManager
                .getProperty(android.media.AudioManager.PROPERTY_OUTPUT_SAMPLE_RATE)
                ?.toIntOrNull() ?: 48000

            val handle = nativeCreate(romFile.absolutePath, saveFile.absolutePath, sampleRate) // 코어 생성
            if (handle == 0L) {
                runOnUiThread { binding.sampleText.text = "Failed to load ROM" }
                return@Thread   // Kotlin lambda 에서 탈출
            }

            val minBuf = AudioTrack.getMinBufferSize(
                sampleRate, AudioFormat.CHANNEL_OUT_STEREO, AudioFormat.ENCODING_PCM_16BIT)
            val audioTrack = AudioTrack.Builder().setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_GAME)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build())
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setSampleRate(sampleRate)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO)
                        .build())
                .setBufferSizeInBytes(minBuf*2)
                .setTransferMode(AudioTrack.MODE_STREAM)
                .build()
            audioTrack.play()

            val audioBuf= ShortArray(4096)
            var frames = 0
            var fpsTimer = System.nanoTime()

            //-----------------------
            var totalSamples =0
            var zeroFrames =0
            var lastWrite =0
            // 문제 확인용 코드


            val frameNs = (1_000_000_000.0 / 59.7275).toLong()  // 한 프레임에 16.74ms 사용
            var nextFrame = System.nanoTime()   // 시작 시각


            // 게임 loop
            while (running) {
                if(paused){
                    audioTrack.pause()
                    audioTrack.flush()
                    while(paused && running){
                        Thread.sleep(50)
                    }
                    if(!running) break
                    audioTrack.play()
                    nextFrame = System.nanoTime()
                    fpsTimer=System.nanoTime()
                    frames = 0
                    continue
                }

                val samples = nativeRunFrame(handle, bitmap, keys, audioBuf)  // GBA 를 한 frame 진행, 화면을 Bitmap 에 옮김
                // main thread 에 imageView 다시 그려달라 요청
                // binding.gameScreen.postInvalidate()
                // ImageView -> SurfaceView
                drawFrame(bitmap)

                if(samples > 0){
                    lastWrite = audioTrack.write(audioBuf, 0, samples *2)

                //    audioTrack.write(audioBuf, 0, samples *2)
                }
                else{
                    zeroFrames++
                }
                totalSamples += samples

                frames++
                val now = System.nanoTime()
                if(now - fpsTimer >= 1_000_000_000L){
                    val fps = frames    // 복사본을 만듦. ->
                    runOnUiThread { binding.sampleText.text = "FPS: $fps" }
                    //-----------------------
                    Log.d("GBA", "fps=$fps samples/sec=$totalSamples zeroFrames=$zeroFrames " +
                            "lastWrite=$lastWrite underruns=${audioTrack.underrunCount} " +
                            "rate=${audioTrack.sampleRate} state=${audioTrack.playState}")
                    totalSamples =0
                    zeroFrames =0
                    //문제 확인용 코드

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

            audioTrack.stop()
            audioTrack.release()
            nativeDestroy(handle)       // 코어 정리
        }.also {it.start()}
    }

    override fun onPause(){
        paused = true
        keys = 0
        super.onPause()
    }

    override fun onResume(){
        super.onResume()
        paused = false
    }

    override fun onDestroy(){
        running = false
        emuThread?.join()
        super.onDestroy()
    }

    // surface 용 frame 그리기
    private fun drawFrame(bitmap: Bitmap){
        synchronized(surfaceLock){  // Surface 에 그리는 도중 사라지지 않도록 lock
            if(!surfaceReady) return
            val holder = binding.gameScreen.holder
            val canvas = (if(Build.VERSION.SDK_INT >= 26) holder.lockHardwareCanvas()   // 가능하면 GPU 사용
                    else holder.lockCanvas()) ?: return // canvas를 못받으면 이번 프레임은 그리지 않고 넘어감
            try {   // 그리기 부분
                canvas.drawColor(Color.BLACK)

                val scale = minOf(surfaceWidth / 240, surfaceHeight / 160)  // 그림이 판 밖으로 나가지 않도록 만듬
                if (scale >= 1){
                    val w = 240 * scale
                    val h = 160 * scale
                    val left = (surfaceWidth - w) / 2
                    val top = (surfaceHeight - h) / 2
                    dstRect.set(left, top, left + w, top + h)
                } else {    // 판이 240x160 보다 작으면 걍 판에 맞춤
                    dstRect.set(0, 0, surfaceWidth, surfaceHeight)
                }

                canvas.drawBitmap(bitmap, srcRect, dstRect, pixelPaint)
            } finally {
                holder.unlockCanvasAndPost(canvas)
            }
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun bindKey (view: View, bit: Int){
        view.setOnTouchListener { v, event ->
            when(event.actionMasked){
                MotionEvent.ACTION_DOWN ->{
                    keys = keys or (1 shl bit)
                    v.isPressed = true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL ->{
                    keys=keys and (1 shl bit).inv()
                    v.isPressed = false
                }
            }
            true
        }
    }

    /**
     * A native method that is implemented by the 'gba_import' native library,
     * which is packaged with this application.
     */
    external fun stringFromJNI(): String

    external fun nativeCreate(path: String, savePath: String, sampleRate: Int): Long
    external fun nativeRunFrame(handle: Long, bitmap:android.graphics.Bitmap, keys: Int, audio: ShortArray): Int
    external fun nativeDestroy(handle: Long)

    companion object {
        // Used to load the 'gba_import' library on application startup.
        const val KEY_A = 0
        const val KEY_B = 1
        const val KEY_SELECT = 2
        const val KEY_START = 3
        const val KEY_RIGHT = 4
        const val KEY_LEFT = 5
        const val KEY_UP = 6
        const val KEY_DOWN = 7
        const val KEY_R = 8
        const val KEY_L = 9

        init {
            System.loadLibrary("gba_import")
        }
    }
}