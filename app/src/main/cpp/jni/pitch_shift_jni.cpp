// JNI bridge for real-time 1:1 STFT phase-vocoder pitch shifting using
// Signalsmith Stretch (MIT, vendored under native/third_party/).
// Runs inside PrecisionAudioSink on both PCM16 and Float32 routes when
// pitch != 1.0f, avoiding Android/Sonic time-domain distortion.
#include <jni.h>

#include <algorithm>
#include <array>
#include <cmath>
#include <new>
#include <vector>

#include "signalsmith-stretch/signalsmith-stretch.h"

namespace {

constexpr int kMaxChannels = 8;
constexpr int kInitialMaxFrames = 4096;

struct PitchShifterState {
    signalsmith::stretch::SignalsmithStretch<float> stretch;
    int channels = 0;
    int sampleRate = 0;
    float pitchFactor = 1.0f;
    int capacityFrames = 0;
    std::vector<float> inPlanar;
    std::vector<float> outPlanar;
    std::array<float*, kMaxChannels> inPtrs{};
    std::array<float*, kMaxChannels> outPtrs{};

    PitchShifterState(int ch, int sr) : channels(ch), sampleRate(sr) {
        stretch.presetDefault(channels, static_cast<float>(sampleRate));
        stretch.setTransposeFactor(1.0f, tonalityLimit());
        ensureCapacity(kInitialMaxFrames);
    }

    float tonalityLimit() const {
        if (sampleRate <= 0) return 0.1667f;
        return std::clamp(8000.0f / static_cast<float>(sampleRate), 0.05f, 0.45f);
    }

    void ensureCapacity(int frames) {
        if (frames <= capacityFrames) return;
        capacityFrames = frames;
        const size_t total = static_cast<size_t>(channels) * static_cast<size_t>(capacityFrames);
        inPlanar.resize(total);
        outPlanar.resize(total);
        for (int c = 0; c < channels; ++c) {
            inPtrs[c] = inPlanar.data() + static_cast<size_t>(c) * static_cast<size_t>(capacityFrames);
            outPtrs[c] = outPlanar.data() + static_cast<size_t>(c) * static_cast<size_t>(capacityFrames);
        }
    }

    void setPitchFactor(float factor) {
        const float clamped = std::clamp(factor, 0.5f, 2.0f);
        if (std::fabs(clamped - pitchFactor) < 1e-5f) return;
        pitchFactor = clamped;
        stretch.setTransposeFactor(clamped, tonalityLimit());
    }

    void processInterleaved(float* interleaved, int frames) {
        if (frames <= 0 || channels <= 0) return;
        for (int f = 0; f < frames; ++f) {
            const size_t base = static_cast<size_t>(f) * static_cast<size_t>(channels);
            for (int c = 0; c < channels; ++c) {
                inPtrs[c][f] = interleaved[base + static_cast<size_t>(c)];
            }
        }
        stretch.process(inPtrs.data(), frames, outPtrs.data(), frames);
        for (int f = 0; f < frames; ++f) {
            const size_t base = static_cast<size_t>(f) * static_cast<size_t>(channels);
            for (int c = 0; c < channels; ++c) {
                interleaved[base + static_cast<size_t>(c)] = outPtrs[c][f];
            }
        }
    }

    int latencyFrames() const {
        return stretch.inputLatency() + stretch.outputLatency();
    }

    void reset() {
        stretch.reset();
    }
};

PitchShifterState* FromHandle(jlong handle) {
    return reinterpret_cast<PitchShifterState*>(handle);
}

}  // namespace

extern "C" {

JNIEXPORT jlong JNICALL
Java_com_music_bitchord_playback_audio_SignalsmithPitchNative_nativeCreate(
    JNIEnv*, jclass, jint channels, jint sampleRate) {
    if (channels < 1 || channels > kMaxChannels || sampleRate <= 0) return 0;
    auto* state = new (std::nothrow) PitchShifterState(channels, sampleRate);
    return reinterpret_cast<jlong>(state);
}

JNIEXPORT void JNICALL
Java_com_music_bitchord_playback_audio_SignalsmithPitchNative_nativeSetPitchFactor(
    JNIEnv*, jclass, jlong handle, jfloat factor) {
    if (handle == 0) return;
    FromHandle(handle)->setPitchFactor(factor);
}

JNIEXPORT void JNICALL
Java_com_music_bitchord_playback_audio_SignalsmithPitchNative_nativeProcessInterleaved(
    JNIEnv* env, jclass, jlong handle, jfloatArray interleaved, jint frameCount) {
    if (handle == 0 || interleaved == nullptr || frameCount <= 0) return;
    auto* state = FromHandle(handle);
    const jsize length = env->GetArrayLength(interleaved);
    if (state->channels <= 0 || frameCount > length / state->channels) return;
    // Grow planar scratch buffers before entering the GC-critical region (zero allocs inside critical).
    state->ensureCapacity(frameCount);
    auto* data = static_cast<jfloat*>(env->GetPrimitiveArrayCritical(interleaved, nullptr));
    if (data == nullptr) return;
    state->processInterleaved(data, frameCount);
    env->ReleasePrimitiveArrayCritical(interleaved, data, 0);
}

JNIEXPORT jint JNICALL
Java_com_music_bitchord_playback_audio_SignalsmithPitchNative_nativeLatencyFrames(
    JNIEnv*, jclass, jlong handle) {
    if (handle == 0) return 0;
    return FromHandle(handle)->latencyFrames();
}

JNIEXPORT void JNICALL
Java_com_music_bitchord_playback_audio_SignalsmithPitchNative_nativeReset(
    JNIEnv*, jclass, jlong handle) {
    if (handle == 0) return;
    FromHandle(handle)->reset();
}

JNIEXPORT void JNICALL
Java_com_music_bitchord_playback_audio_SignalsmithPitchNative_nativeDestroy(
    JNIEnv*, jclass, jlong handle) {
    delete FromHandle(handle);
}

}  // extern "C"
