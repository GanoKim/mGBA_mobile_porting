#include <jni.h>
#include <string>
#include <vector>
#include <mgba/core/version.h>
#include <mgba/core/core.h>
#include <android/bitmap.h>
#include <fcntl.h>      // 파일 열기 옵션
#include <mgba-util/vfs.h>  // VFile, VFileOpen 정의
#include <mgba/core/blip_buf.h>

// 16bit 로 실행되면 경고문 뜨도록
static_assert(sizeof(color_t) == 4, "mGBA must be built with 32-bit color");

extern "C" JNIEXPORT jstring JNICALL    // text 변환
Java_com_example_gba_1import_MainActivity_stringFromJNI(
        JNIEnv* env,
        jobject /* this */) {
    std::string text = std::string("mGBA ") + projectVersion;
    return env->NewStringUTF(text.c_str());
}

struct Emulator{
    mCore* core = nullptr;
    std::vector<color_t> video;
    unsigned width = 0;
    unsigned height = 0;
};


// Video memory 를 Bitmap 으로 복사. 지난 단계의 복사 함수 재사용
static void copyToBitmap(JNIEnv* env, jobject bitmap, const Emulator* emu){
    AndroidBitmapInfo info;
    void* pixels = nullptr;
    if(AndroidBitmap_getInfo(env, bitmap, &info) != ANDROID_BITMAP_RESULT_SUCCESS
    || info.format != ANDROID_BITMAP_FORMAT_RGBA_8888
    || info.width != emu->width
    || info.height != emu->height
    || AndroidBitmap_lockPixels(env, bitmap, &pixels) != ANDROID_BITMAP_RESULT_SUCCESS){
        return;
    }
    for(unsigned y = 0; y < emu->height; y++) {
        auto *dst = reinterpret_cast<uint32_t *>
        (static_cast<uint8_t*>(pixels) + y * info.stride);
        const color_t* src = emu->video.data() + y * emu->width;
        for(unsigned x = 0; x < emu->width; x++){
            dst[x] = src[x] | 0xFF000000;
        }
    }
    AndroidBitmap_unlockPixels(env, bitmap);
}


// 코어 생성, 설정, ROM 로드, 전원 ON
extern "C" JNIEXPORT jlong JNICALL
Java_com_example_gba_1import_MainActivity_nativeCreate(
        JNIEnv* env, jobject, jstring jpath, jstring jsavePath, jint sampleRate){
    const char* path = env->GetStringUTFChars(jpath, nullptr);
    const char* savePath = env->GetStringUTFChars(jsavePath, nullptr);
    Emulator* emu = nullptr;

    mCore* core = mCoreFind(path);
    if(core && core->init(core)){
        mCoreInitConfig(core, nullptr);

        emu = new Emulator();
        emu->core = core;
        core->desiredVideoDimensions(core, &emu->width, &emu->height);
        emu->video.resize(emu->width * emu->height);
        core->setVideoBuffer(core, emu->video.data(), emu->width);

        if(mCoreLoadFile(core, path)){
            struct VFile* save = VFileOpen(savePath, O_CREAT | O_RDWR);
            if(save){
                core->loadSave(core, save);
            }
            core->setAudioBufferSize(core, 2048);
            blip_set_rates(core->getAudioChannel(core, 0), core->frequency(core), sampleRate);
            blip_set_rates(core->getAudioChannel(core, 1), core->frequency(core), sampleRate);
            core->reset(core);
        }
        else{
            mCoreConfigDeinit(&core->config);
            core->deinit(core);
            delete emu;
            emu = nullptr;
        }
    }
    env->ReleaseStringUTFChars(jsavePath, savePath);
    env->ReleaseStringUTFChars(jpath,path);
    return reinterpret_cast<jlong>(emu);    // pointer 를 64비트 정수로 바꿔 Kotlin 에 전달
}


// 1프레임 진행 + bitmap 에 복사. 이걸 초당 60번 호출
extern "C" JNIEXPORT jint JNICALL
Java_com_example_gba_1import_MainActivity_nativeRunFrame(
        JNIEnv* env, jobject, jlong handle, jobject bitmap, jint keys, jshortArray jaudio){
    auto* emu = reinterpret_cast<Emulator*>(handle);
    if(!emu) return 0;

    emu->core->setKeys(emu->core, static_cast<uint32_t>(keys)); // key를 받아서 core에 전달
    emu->core->runFrame(emu->core);
    copyToBitmap(env, bitmap, emu);

    // 오디오: 이번 프레임에 쌓인 샘플을 꺼내 [L, R, L, R, ...] 로 담기
    blip_t* left = emu->core->getAudioChannel(emu->core, 0);
    blip_t* right = emu->core->getAudioChannel(emu->core, 1);

    int maxSamples = env->GetArrayLength(jaudio) / 2;
    int samples = blip_samples_avail(left);
    if(samples>maxSamples) samples = maxSamples;

    std::vector<int16_t> buf(samples * 2);
    blip_read_samples(left, buf.data(), samples, 1);
    blip_read_samples(right, buf.data() + 1, samples, 1);

    env->SetShortArrayRegion(jaudio, 0, samples*2, buf.data());
    return samples;

}

// 모두 정리
extern "C" JNIEXPORT void JNICALL
Java_com_example_gba_1import_MainActivity_nativeDestroy(
        JNIEnv*, jobject, jlong handle){
    auto* emu = reinterpret_cast<Emulator*>(handle);
    if(!emu) return;
    mCoreConfigDeinit(&emu->core->config);
    emu->core->deinit(emu->core);
    delete emu;
}

