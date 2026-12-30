package com.example.gba_import

import android.app.Application
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.Build
import android.util.Log // 진단용
import android.view.SurfaceHolder
import androidx.core.graphics.createBitmap
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData

class EmulatorViewModel(application: Application) : AndroidViewModel(application) {
    @Volatile private var running = false   // 게임 loop 를 계속 돌릴지 여부
    private var emuThread: Thread? = null   // Emulation Thread 를 가리킴
    @Volatile private var keys = 0          // key 입력용
    @Volatile private var paused =false     // 루프. 일시정지용

    //-----------------------
    private val surfaceLock = Any() // Surface lock용 빈 객체
    private var surfaceHolder: SurfaceHolder? = null
    private var surfaceWidth = 0
    private var surfaceHeight = 0
    private val pixelPaint = Paint().apply{ isFilterBitmap = false }
    private val srcRect = Rect(0, 0, 240, 160)
    private val dstRect = Rect()
    //--surface--

    private val _status = MutableLiveData("")   // 화면 아래 글자.
    val status: LiveData<String> = _status  // ViewModel 은 TextView를 직접 못 만지니 값만 내놓음

    // GBA 화면 크기의 빈 그림 bitmap 을 만듦
    private val bitmap = createBitmap(240, 160)
    // ImageView 에 이 Bitmap 을 한 번 연결. 이후에는 C++ 이 Bitmap 의 pixel 을 계속 바꿈 -> ImageView 때 쓰던것
    // binding.gameScreen.setImageBitmap(bitmap)

    init{
        startEmulation()
    }

    private fun startEmulation(){
        val app = getApplication<Application>() // Activity 대신 Application 에서 경로, 서비스 획득

        // getExternalFilesDir : 앱 전용 저장폴더 = \sdcard\Android\data\com.example.gba_import\files
        // 파일을 여는게 아니라, 경로만 들고 있음
        val romFile = java.io.File(app.getExternalFilesDir(null), "test.gba")

        if(!romFile.exists()){  // 파일이 없으면 경로를 화면에 보여줌. 그 후 startEmulation 종료
            _status.value = "ROM not found :\n${romFile.absolutePath}"
            return
        }
        val saveFile = java.io.File(romFile.parentFile, romFile.nameWithoutExtension + ".sav")

        // Emulation Thread
        running = true
        emuThread = Thread {    // Thread 가 코어 생성, 실행, 정리 = 코어를 소유
            val audioManager = app.getSystemService(Context.AUDIO_SERVICE) as android.media.AudioManager
            val sampleRate = audioManager
                .getProperty(android.media.AudioManager.PROPERTY_OUTPUT_SAMPLE_RATE)
                ?.toIntOrNull() ?: 48000

            val handle = nativeCreate(romFile.absolutePath, saveFile.absolutePath, sampleRate) // 코어 생성
            if (handle == 0L) {
                _status.postValue("Failed to load ROM")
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
                // ImageView -> SurfaceView 로 변경했기에 위 내용 삭제
                drawFrame(bitmap)

                if(samples > 0){
                    lastWrite = audioTrack.write(audioBuf, 0, samples *2)
                }
                else{
                    zeroFrames++
                }
                totalSamples += samples

                frames++
                val now = System.nanoTime()
                if(now - fpsTimer >= 1_000_000_000L){
                    val fps = frames    // 복사본을 만듦. ->
                    _status.postValue("FPS: $fps")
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

    fun setKey(bit: Int, pressed: Boolean){
        keys = if (pressed) keys or (1 shl bit) else keys and (1 shl bit).inv()
    }

    fun pause(){
        paused = true
        keys = 0
    }

    fun resume(){
        paused = false
    }

    // 기존 surfaceChanged / surfaceDestroyed 안의 내용
    fun attachSurface(holder: SurfaceHolder, width: Int, height: Int){
        synchronized(surfaceLock){
            surfaceHolder = holder
            surfaceWidth = width
            surfaceHeight = height
        }
    }

    fun detachSurface(holder: SurfaceHolder){
        synchronized(surfaceLock){
            if (surfaceHolder === holder) surfaceHolder = null  // 같은 화면일 때만 떼어냄
        }
    }

    // 기존 onDestroy 에서, 회전할 땐 호출x. 앱을 끝낼 때만 호출
    override fun onCleared(){
        running = false
        emuThread?.join()
    }

    // surface 용 frame 그리기
    private fun drawFrame(bitmap: Bitmap){
        synchronized(surfaceLock){  // Surface 에 그리는 도중 사라지지 않도록 lock
            val holder = surfaceHolder ?: return    // surfaceReady 확인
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

    private external fun nativeCreate(path: String, savePath: String, sampleRate: Int): Long
    private external fun nativeRunFrame(handle: Long, bitmap:android.graphics.Bitmap, keys: Int, audio: ShortArray): Int
    private external fun nativeDestroy(handle: Long)

    companion object{
        init{
            System.loadLibrary("gba_import")
        }
    }
}