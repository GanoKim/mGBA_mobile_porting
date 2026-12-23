#include <jni.h>
#include <string>
#include <vector>
#include <mgba/core/version.h>
#include <mgba/core/core.h>
#include <android/bitmap.h>


extern "C" JNIEXPORT jstring JNICALL    // text 변환
Java_com_example_gba_1import_MainActivity_stringFromJNI(
        JNIEnv* env,
        jobject /* this */) {
    std::string text = std::string("mGBA ") + projectVersion;
    return env->NewStringUTF(text.c_str());
}



extern "C" JNIEXPORT jstring JNICALL    // Rom 불러오기
Java_com_example_gba_1import_MainActivity_loadRom(
        JNIEnv* env,
        jobject,            // this
        jstring jpath,
        jobject jbitmap){
    const char* path = env->GetStringUTFChars(jpath, nullptr);
    std::string result;

    struct mCore* core = mCoreFind(path);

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