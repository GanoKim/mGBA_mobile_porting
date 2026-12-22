#include <jni.h>
#include <string>
#include <mgba/core/version.h>

extern "C" JNIEXPORT jstring JNICALL
Java_com_example_gba_1import_MainActivity_stringFromJNI(
        JNIEnv* env,
        jobject /* this */) {
    std::string text = std::string("mGBA ") + projectVersion;
    return env->NewStringUTF(text.c_str());
}