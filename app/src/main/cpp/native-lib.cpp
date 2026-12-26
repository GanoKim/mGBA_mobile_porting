#include <jni.h>
#include <string>
#include <vector>
#include <mgba/core/version.h>
#include <mgba/core/core.h>
#include <android/bitmap.h>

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
        JNIEnv* env, jobject, jstring jpath){
    const char* path = env->GetStringUTFChars(jpath, nullptr);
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
            core->reset(core);
        }
        else{
            mCoreConfigDeinit(&core->config);
            core->deinit(core);
            delete emu;
            emu = nullptr;
        }
    }
    env->ReleaseStringUTFChars(jpath,path);
    return reinterpret_cast<jlong>(emu);    // pointer 를 64비트 정수로 바꿔 Kotlin 에 전달
}


// 1프레임 진행 + bitmap 에 복사. 이걸 초당 60번 호출
extern "C" JNIEXPORT void JNICALL
Java_com_example_gba_1import_MainActivity_nativeRunFrame(
        JNIEnv* env, jobject, jlong handle, jobject bitmap){
    auto* emu = reinterpret_cast<Emulator*>(handle);
    if(!emu) return;
    emu->core->runFrame(emu->core);
    copyToBitmap(env, bitmap, emu);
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




/*
// 이걸 나눌 거임
extern "C" JNIEXPORT jstring JNICALL    // Rom 불러오기
Java_com_example_gba_1import_MainActivity_loadRom(
        JNIEnv* env,
        jobject,            // this
        jstring jpath,
        jobject jbitmap){
    const char* path = env->GetStringUTFChars(jpath, nullptr);
    std::string result;

    mCore* core = mCoreFind(path);

    if(!core){
        result = "mCoreFind Failed";
    }       // core 가 없을 경우
    else if(!core->init(core)){
        result = "core init failed";
    }       // core 가 시작되지 않았을 경우
    else{
        mCoreInitConfig(core, nullptr);
        // 코어 안의 설정 구조를 만들고, hash table 초기화

        unsigned width = 0, height = 0;
        core->desiredVideoDimensions(core, &width, &height);    //화면 크기를 묻고, 그 크기만큼 메모리를 만들어 코어에 연결
        std::vector<color_t> video(width * height);
        core->setVideoBuffer(core, video.data(), width);

        if(!mCoreLoadFile(core, path)){
            result = "mCoreLoadFile failed";
        }       // ROM을 꽂고
        else{
            core->reset(core);  // 전원을 켜고
            for(int i =0;i<300;i++){ // 60 프레임 -> 300 프레임
                core->runFrame(core);
            }

            char title[17] = {};
            core->getGameTitle(core, title);    //제목을 읽어 결과 문자열을 만듦

            AndroidBitmapInfo info; // 화면 복사 코드
            void* pixels = nullptr;
            if(AndroidBitmap_getInfo(env, jbitmap, &info) == ANDROID_BITMAP_RESULT_SUCCESS
                && info.format == ANDROID_BITMAP_FORMAT_RGBA_8888
                && info.width == width
                && info. height == height
                && AndroidBitmap_lockPixels(env, jbitmap, &pixels) == ANDROID_BITMAP_RESULT_SUCCESS){

                for(unsigned y = 0; y < height; y++) {
                    auto *dst = reinterpret_cast<uint32_t *>
                            (static_cast<uint8_t*>(pixels) + y * info.stride);
                    const color_t* src = video.data() + y * width;
                    for(unsigned x = 0; x < width; x++){
                        dst[x] = src[x] | 0xFF000000;
                    }
                }
                AndroidBitmap_unlockPixels(env, jbitmap);
            }

            result = std::string("Title: ") + title + " / "
                    + std::to_string(width) + "x"
                    + std::to_string(height)
                    + " / 300 frames OK";
        }
        mCoreConfigDeinit(&core->config);
        core->deinit(core); // 코어를 정리
    }
    env->ReleaseStringUTFChars(jpath, path);    // 빌린 문자열을 반납
    return env->NewStringUTF(result.c_str());   // 결과를 Kotlin에 return
}
 */