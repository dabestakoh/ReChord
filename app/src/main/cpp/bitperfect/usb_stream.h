/*
 * Copyright (C) 2026 BitChord Project
 *
 * Adapted from Mornye (https://github.com/mornyeapp/Mornye),
 * rust_backend/crates/mobile/src/usb_audio/{descriptors.rs (PacketClock), framing.rs},
 * Copyright 2026 zarzet.
 *
 * SPDX-License-Identifier: LGPL-3.0-only
 */
#pragma once

// The realtime arithmetic of the direct USB stream, free of libusb so a host
// compiler can test it: how many frames go into each isochronous packet, and
// how a transfer is completed when the queue runs short.

#include <algorithm>
#include <array>
#include <cmath>
#include <cstddef>
#include <cstdint>
#include <cstring>
#include <vector>

namespace usbaudio {

enum class Encoding : int { Pcm = 0, Dop = 1, DsdBe = 2, DsdLe = 3 };

struct Format {
    uint32_t sampleRate = 0;
    int channels = 0;
    int bits = 0;
    int subslot = 0;
    Encoding encoding = Encoding::Pcm;
};

struct MusicPacket {
    uint64_t generation = 0;
    uint64_t start = 0;
    size_t musicFrames = 0;
};

// Completion order need not match submission order. Keep the filled gaps
// until there is evidence for a contiguous prefix, even during cancellation.
class MusicCompletions {
    struct Range { uint64_t start; uint64_t end; };
    // Sixteen slots of at most 32 packets each can complete out of order.
    std::array<Range, 512> later{};
    size_t count = 0;
    uint64_t generation = 0;
    uint64_t confirmed = 0;

public:
    void restart(uint64_t nextGeneration, uint64_t firstFrame) {
        generation = nextGeneration;
        confirmed = firstFrame;
        count = 0;
    }

    uint64_t frames() const { return confirmed; }

    void nextAttempt(uint64_t nextGeneration) { generation = nextGeneration; }

    uint64_t firstUnresolved(uint64_t frame) const {
        frame = std::max(frame, confirmed);
        for (size_t i = 0; i < count; ++i) {
            if (later[i].start <= frame && frame < later[i].end) return later[i].end;
        }
        return frame;
    }

    size_t unresolvedPrefix(uint64_t frame, size_t maxFrames) const {
        for (size_t i = 0; i < count; ++i) {
            if (later[i].start >= frame) {
                maxFrames = std::min<uint64_t>(maxFrames, later[i].start - frame);
            }
        }
        return maxFrames;
    }

    bool complete(const MusicPacket &packet, size_t wholeFrames) {
        const auto end = packet.start + std::min(wholeFrames, packet.musicFrames);
        if (packet.generation != generation || packet.musicFrames == 0 || end <= confirmed || end == packet.start) {
            return true;
        }
        Range merged{packet.start, end};
        for (size_t i = 0; i < count;) {
            if (later[i].end < merged.start || later[i].start > merged.end) {
                ++i;
                continue;
            }
            merged.start = std::min(merged.start, later[i].start);
            merged.end = std::max(merged.end, later[i].end);
            later[i] = later[--count];
            i = 0;
        }
        if (merged.start <= confirmed) {
            confirmed = merged.end;
            return true;
        }
        if (count == later.size()) return false;
        later[count++] = merged;
        return true;
    }
};

// Frames per packet at the nominal rate, or at the rate the DAC's feedback
// endpoint reports. Fractional rates (44.1 kHz in 1 ms packets) accumulate a
// remainder so the long-run count is exact.
class PacketClock {
    double nominal;
    double feedbackFrames = 0;
    bool hasFeedback = false;
    double remainder = 0;

public:
    PacketClock(uint32_t rate, uint32_t intervalUs)
        : nominal(static_cast<double>(rate) * intervalUs / 1000000.0) {}

    // 10.14 (full speed, 3 bytes) or 16.16 (high speed, 4 bytes) frames per
    // (micro)frame. A value more than 2% from nominal is ignored: a broken
    // feedback endpoint must never push packets past the endpoint's capacity.
    bool feedback(const uint8_t *bytes, size_t size, bool highSpeed, uint32_t intervalUs) {
        double frames;
        if (size == 3 && !highSpeed) {
            const uint32_t value = bytes[0] | (bytes[1] << 8) | (bytes[2] << 16);
            frames = value / 16384.0;
        } else if (size == 4) {
            uint32_t value;
            std::memcpy(&value, bytes, 4);
            frames = value / 65536.0;
        } else {
            return false;
        }
        frames = frames * intervalUs / (highSpeed ? 125.0 : 1000.0);
        if (!std::isfinite(frames) || std::fabs(frames - nominal) > nominal * 0.02) return false;
        feedbackFrames = frames;
        hasFeedback = true;
        return true;
    }

    size_t next() {
        remainder += hasFeedback ? feedbackFrames : nominal;
        const auto frames = static_cast<size_t>(std::floor(remainder));
        remainder -= static_cast<double>(frames);
        return frames;
    }
};

// Completes an underrun without putting PCM zero words into a DSD stream.
// DoP markers describe wire frames, so they continue through silence too.
inline void finishTransfer(uint8_t *bytes, size_t total, size_t realBytes, const Format &format, uint8_t &marker) {
    std::memset(bytes + realBytes, format.encoding == Encoding::Pcm ? 0 : 0x69, total - realBytes);
    if (format.encoding != Encoding::Dop) return;
    const size_t subslot = static_cast<size_t>(format.subslot);
    const size_t frame = subslot * static_cast<size_t>(format.channels);
    for (size_t at = 0; at + frame <= total; at += frame) {
        for (size_t sample = at; sample < at + frame; sample += subslot) {
            bytes[sample + subslot - 1] = marker;
            if (subslot == 4) bytes[sample] = 0;
        }
        marker ^= 0xff;
    }
}

// Pre-allocated contiguous ring buffer so the realtime USB worker never
// allocates or frees blocks under the queue mutex.
class RingBuffer {
    std::vector<uint8_t> buf_;
    size_t head_ = 0;
    size_t tail_ = 0;
    size_t count_ = 0;

public:
    explicit RingBuffer(size_t capacityBytes = 0) : buf_(capacityBytes) {}

    void reset(size_t capacityBytes) {
        buf_.assign(capacityBytes, 0);
        head_ = 0;
        tail_ = 0;
        count_ = 0;
    }

    void clear() {
        head_ = 0;
        tail_ = 0;
        count_ = 0;
    }

    size_t size() const { return count_; }
    size_t capacity() const { return buf_.size(); }
    size_t freeSpace() const { return buf_.size() - count_; }

    size_t write(const uint8_t *data, size_t len) {
        const size_t n = std::min(len, freeSpace());
        if (n == 0) return 0;
        const size_t first = std::min(n, buf_.size() - tail_);
        std::memcpy(buf_.data() + tail_, data, first);
        if (n > first) {
            std::memcpy(buf_.data(), data + first, n - first);
        }
        tail_ = (tail_ + n) % buf_.size();
        count_ += n;
        return n;
    }

    size_t read(uint8_t *dest, size_t maxBytes) {
        const size_t n = peek(dest, maxBytes);
        consume(n);
        return n;
    }

    size_t peek(uint8_t *dest, size_t maxBytes, size_t offset = 0) const {
        if (offset >= count_) return 0;
        const size_t n = std::min(maxBytes, count_ - offset);
        if (n == 0) return 0;
        const size_t start = (head_ + offset) % buf_.size();
        const size_t first = std::min(n, buf_.size() - start);
        std::memcpy(dest, buf_.data() + start, first);
        if (n > first) {
            std::memcpy(dest + first, buf_.data(), n - first);
        }
        return n;
    }

    void consume(size_t len) {
        const size_t n = std::min(len, count_);
        if (n == 0) return;
        head_ = (head_ + n) % buf_.size();
        count_ -= n;
    }
};

} // namespace usbaudio
