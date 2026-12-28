// The bridge between Recorder and whisper.cpp.
#include <android/asset_manager_jni.h>
#include <atomic>
#include <jni.h>
#include <string>
#include "whisper.h"

struct Ear { whisper_context *whisper; std::atomic<bool> stop{false}; };

static void quiet(ggml_log_level, const char *, void *) {}
static jlong made(whisper_context *whisper) { return whisper ? reinterpret_cast<jlong>(new Ear{whisper}) : 0; }

extern "C" {

JNIEXPORT jlong JNICALL Java_org_yiuos_recorder_Whisper_openInside(JNIEnv *env, jclass, jobject assets, jstring name) {
    whisper_log_set(quiet, nullptr);
    const char *text = env->GetStringUTFChars(name, nullptr);
    AAsset *asset = AAssetManager_open(AAssetManager_fromJava(env, assets), text, AASSET_MODE_STREAMING);
    env->ReleaseStringUTFChars(name, text);
    if (!asset) return 0;
    whisper_model_loader loader = {};
    loader.context = asset;
    loader.read = [](void *from, void *to, size_t size) -> size_t { int n = AAsset_read((AAsset *) from, to, size); return n < 0 ? 0 : n; };
    loader.eof = [](void *from) { return AAsset_getRemainingLength64((AAsset *) from) <= 0; };
    loader.close = [](void *from) { AAsset_close((AAsset *) from); };
    whisper_context_params how = whisper_context_default_params();
    how.use_gpu = false;
    return made(whisper_init_with_params(&loader, how));
}

JNIEXPORT jlong JNICALL Java_org_yiuos_recorder_Whisper_openFile(JNIEnv *env, jclass, jstring path) {
    whisper_log_set(quiet, nullptr);
    const char *text = env->GetStringUTFChars(path, nullptr);
    whisper_context_params how = whisper_context_default_params();
    how.use_gpu = false;
    whisper_context *whisper = whisper_init_from_file_with_params(text, how);
    env->ReleaseStringUTFChars(path, text);
    return made(whisper);
}

// Gives the language in the first line, then "from to words" for every line that was understood. Null when it was stopped.
JNIEXPORT jbyteArray JNICALL Java_org_yiuos_recorder_Whisper_hear(JNIEnv *env, jclass, jlong at, jfloatArray sound, jstring language, jint threads) {
    Ear *ear = reinterpret_cast<Ear *>(at);
    const char *spoken = env->GetStringUTFChars(language, nullptr);
    whisper_full_params how = whisper_full_default_params(WHISPER_SAMPLING_GREEDY);
    how.n_threads = threads;
    how.language = spoken;
    how.no_context = true;
    how.print_progress = how.print_realtime = how.print_timestamps = how.print_special = false;
    how.suppress_blank = true;
    how.suppress_nst = true;
    how.greedy.best_of = 1;
    how.temperature_inc = .4f;
    how.abort_callback = [](void *data) { return ((Ear *) data)->stop.load(); };
    how.abort_callback_user_data = ear;
    jsize count = env->GetArrayLength(sound);
    jfloat *samples = env->GetFloatArrayElements(sound, nullptr);
    // The model thinks in pieces of 30 seconds. For a shorter sound it looks only at that part, which takes half the time and is understood as well.
    how.audio_ctx = count >= 28 * 16000 ? 0 : count / 320 + 100;
    int failed = whisper_full(ear->whisper, how, samples, count);
    env->ReleaseFloatArrayElements(sound, samples, JNI_ABORT);
    env->ReleaseStringUTFChars(language, spoken);
    if (failed || ear->stop) return nullptr;
    std::string all = whisper_lang_str(whisper_full_lang_id(ear->whisper));
    for (int i = 0; i < whisper_full_n_segments(ear->whisper); i++) {
        if (whisper_full_get_segment_no_speech_prob(ear->whisper, i) > .75f) continue;
        std::string words = whisper_full_get_segment_text(ear->whisper, i);
        for (char &letter : words) if (letter == '\n') letter = ' ';
        all += "\n" + std::to_string(whisper_full_get_segment_t0(ear->whisper, i) * 10) + " " + std::to_string(whisper_full_get_segment_t1(ear->whisper, i) * 10) + " " + words;
    }
    // Not a Java string: a letter can be split between two parts, which Java would not take.
    jbyteArray out = env->NewByteArray((jsize) all.size());
    env->SetByteArrayRegion(out, 0, (jsize) all.size(), reinterpret_cast<const jbyte *>(all.data()));
    return out;
}

JNIEXPORT void JNICALL Java_org_yiuos_recorder_Whisper_stop(JNIEnv *, jclass, jlong at) { reinterpret_cast<Ear *>(at)->stop = true; }

JNIEXPORT void JNICALL Java_org_yiuos_recorder_Whisper_close(JNIEnv *, jclass, jlong at) {
    Ear *ear = reinterpret_cast<Ear *>(at);
    whisper_free(ear->whisper);
    delete ear;
}

}
