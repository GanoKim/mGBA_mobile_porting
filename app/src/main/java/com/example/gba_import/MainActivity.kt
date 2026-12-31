package com.example.gba_import

import androidx.appcompat.app.AppCompatActivity
import android.os.Bundle
import com.example.gba_import.databinding.ActivityMainBinding
import android.annotation.SuppressLint
import android.view.MotionEvent
import android.view.View
import android.view.SurfaceHolder   // SurfaceView 수정용
import androidx.lifecycle.ViewModelProvider
//------------------------
import androidx.activity.enableEdgeToEdge
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
// 시스템 영역 비우기


class MainActivity : AppCompatActivity() {  // 앱을 켰을 때 처음 뜨는 화면

    private lateinit var binding: ActivityMainBinding   // layout 접근 도구
    private lateinit var emulator: EmulatorViewModel    // 에뮬레이터 실행 담당


    // Activity 가 처음 만들어질 때 Android 가 자동으로 호출 (lifecycle 함수)
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        // XML 레이아웃을 읽어서 실제 화면 View (객체) 들로 만듦
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)    // 만든 화면을 이 Activity 에 표시

        // 상태바, 내비게이션 바, 카메라 구멍만큼 안쪽으로 밀기
        ViewCompat.setOnApplyWindowInsetsListener(binding.root){v, insets->
            val bars = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()
            )
            v.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            insets
        }

        emulator = ViewModelProvider(this)[EmulatorViewModel::class.java]

        // ViewModel 의 글자가 바뀔 때 마다 TextView 에 표시
        emulator.status.observe(this) { text ->
            binding.sampleText.text = text
        }

        //ImageView -> SurfaceView
        binding.gameScreen.holder.addCallback(object : SurfaceHolder.Callback {
            override fun surfaceCreated(holder: SurfaceHolder) {}
            override fun surfaceChanged(
                holder: SurfaceHolder,
                format: Int,
                width: Int,
                height: Int
            ) {
                emulator.attachSurface(holder, width, height)   // Surface 부착
            }

            override fun surfaceDestroyed(holder: SurfaceHolder) {
                emulator.detachSurface(holder)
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
    }

    override fun onPause(){
        emulator.pause()
        super.onPause()
    }

    override fun onResume(){
        super.onResume()
        emulator.resume()
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun bindKey (view: View, bit: Int){
        view.setOnTouchListener { v, event ->
            when(event.actionMasked){
                MotionEvent.ACTION_DOWN ->{
                    emulator.setKey(bit, true)
                    v.isPressed = true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL ->{
                    emulator.setKey(bit, false)
                    v.isPressed = false
                }
            }
            true
        }
    }

    companion object {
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

    }
}