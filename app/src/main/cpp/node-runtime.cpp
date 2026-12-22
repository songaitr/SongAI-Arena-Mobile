#include <jni.h>
#include <node.h>
#include <cstdlib>
#include <string>
#include <vector>
#include <unistd.h>

extern "C"
JNIEXPORT jint JNICALL
Java_com_songai_arena_NodeRuntime_start(
        JNIEnv* env,
        jclass,
        jobjectArray arguments,
        jstring home,
        jstring temp,
        jstring workingDirectory) {
    const char* homePath = env->GetStringUTFChars(home, nullptr);
    const char* tempPath = env->GetStringUTFChars(temp, nullptr);
    const char* workPath = env->GetStringUTFChars(workingDirectory, nullptr);

    setenv("HOME", homePath, 1);
    setenv("TMPDIR", tempPath, 1);
    setenv("NODE_OPTIONS", "--max-old-space-size-percentage=20", 1);
    chdir(workPath);

    env->ReleaseStringUTFChars(home, homePath);
    env->ReleaseStringUTFChars(temp, tempPath);
    env->ReleaseStringUTFChars(workingDirectory, workPath);

    const jsize count = env->GetArrayLength(arguments);
    std::vector<std::string> values;
    std::vector<char*> argv;
    values.reserve(count);
    argv.reserve(count);

    for (jsize i = 0; i < count; ++i) {
        auto item = static_cast<jstring>(env->GetObjectArrayElement(arguments, i));
        const char* chars = env->GetStringUTFChars(item, nullptr);
        values.emplace_back(chars);
        env->ReleaseStringUTFChars(item, chars);
        env->DeleteLocalRef(item);
    }
    for (auto& value : values) argv.push_back(value.data());
    return static_cast<jint>(node::Start(static_cast<int>(argv.size()), argv.data()));
}
