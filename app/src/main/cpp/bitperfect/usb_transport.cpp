/*
 * Copyright (C) 2026 BitChord Project
 *
 * Adapted from Mornye (https://github.com/mornyeapp/Mornye),
 * rust_backend/crates/mobile/src/usb_audio/transport.rs,
 * Copyright 2026 zarzet.
 *
 * SPDX-License-Identifier: LGPL-3.0-only
 */

// A mixer-free USB Audio Class output: Android grants permission and opens
// the device; one worker thread here owns libusb, the claimed interfaces,
// six isochronous OUT transfers and the explicit feedback transfer. No
// resampling or gain happens anywhere below the queue.
//
// Every raw libusb pointer belongs to the worker. Transfer buffers keep
// stable addresses until libusb acknowledges completion or cancellation,
// including on detach and error paths, before any memory is freed. Class
// control requests (the DAC's volume) are queued to the same worker rather
// than issued from another thread.
//
// Descriptor parsing and the choice of alternate setting happen in Kotlin
// (UsbDescriptors.kt); this side is handed the candidates in preference order
// and opens the first one the device accepts.

#include <android/log.h>
#include <time.h>
#include <jni.h>
#include <libusb.h>
#include <sys/resource.h>
#include <poll.h>
#include <pthread.h>
#include <sys/eventfd.h>
#include <unistd.h>
#include <cerrno>
#include <sys/time.h>

#include <algorithm>
#include <atomic>
#include <chrono>
#include <condition_variable>
#include <cstring>
#include <deque>
#include <future>
#include <memory>
#include <mutex>
#include <stdexcept>
#include <string>
#include <thread>
#include <unordered_map>
#include <vector>

#include "usb_stream.h"

using namespace usbaudio;

namespace {
void require(bool condition, const char *message) {
    if (!condition) throw std::runtime_error(message);
}

void check(int code) {
    if (code < 0) throw std::runtime_error(std::string("USB error ") + libusb_error_name(code));
}

struct Endpoint {
    uint8_t address = 0;
    uint8_t attributes = 0;
    size_t maxPacket = 0;
    int interval = 0;
    bool rateControl = false;
};

struct Candidate {
    int control = 0;
    int interface = 0;
    int alternate = 0;
    bool uac2 = false;
    int clock = 0;
    Endpoint data;
    bool hasFeedback = false;
    Endpoint feedback;
    Format format;
};

constexpr int kCandidateInts = 17;

struct ControlRequest {
    bool input;
    uint8_t request;
    uint16_t value;
    uint16_t index;
    std::vector<uint8_t> data;
    std::chrono::steady_clock::time_point deadline;
    std::promise<std::vector<uint8_t>> reply;
};

/** A request to move an open session to another format without giving the DAC up. */
struct RetuneRequest {
    std::vector<Candidate> candidates;
    std::promise<std::pair<int, Format>> reply;
};

struct State {
    const int wakeFd = eventfd(0, EFD_NONBLOCK | EFD_CLOEXEC);
    State() { require(wakeFd >= 0, "USB wake descriptor failed"); }
    ~State() { ::close(wakeFd); }
    void wake() const {
        const uint64_t signal = 1;
        while (::write(wakeFd, &signal, sizeof(signal)) < 0 && errno == EINTR) {}
    }

    std::mutex mutex;
    std::condition_variable changed;
    RingBuffer bytes;
    bool playing = false;
    bool closed = false;
    uint64_t frames = 0;
    std::atomic<uint64_t> confirmed{0};
    std::atomic<bool> draining{false};
    std::atomic<bool> faulted{false};
    std::atomic<bool> stopRequested{false};
    bool fenced = true;
    uint64_t flush = 0;
    uint64_t flushed = 0;
    std::string error;
    std::deque<std::unique_ptr<ControlRequest>> controls;
    std::unique_ptr<RetuneRequest> retune;
};

struct Slot {
    libusb_transfer *transfer = nullptr;
    std::vector<uint8_t> bytes;
    bool pending = false;
    bool submitted = false;
    std::array<MusicPacket, 32> music{};

    Slot(int packets, size_t maxBytes) : bytes(static_cast<size_t>(packets) * maxBytes) {
        transfer = libusb_alloc_transfer(packets);
        require(transfer != nullptr, "USB transfer allocation failed");
    }
    ~Slot() {
        // Freed only if no longer pending in the kernel; if drain() timed out
        // on a wedged transfer, keep the struct alive rather than use-after-free.
        if (transfer && !pending) libusb_free_transfer(transfer);
    }

    static void LIBUSB_CALL completed(libusb_transfer *transfer) {
        static_cast<Slot *>(transfer->user_data)->pending = false;
    }

    void submit(libusb_device_handle *handle, uint8_t address, const size_t *lengths, int count) {
        size_t total = 0;
        for (int i = 0; i < count; ++i) total += lengths[i];
        libusb_fill_iso_transfer(transfer, handle, address, bytes.data(), static_cast<int>(total), count,
                                 completed, this, 2000);
        for (int i = 0; i < count; ++i) {
            auto &packet = transfer->iso_packet_desc[i];
            packet.length = static_cast<unsigned>(lengths[i]);
            packet.actual_length = 0;
        }
        check(libusb_submit_transfer(transfer));
        pending = true;
        submitted = true;
    }

    bool success() const {
        if (transfer->status != LIBUSB_TRANSFER_COMPLETED) return false;
        for (int i = 0; i < transfer->num_iso_packets; ++i) {
            const auto &packet = transfer->iso_packet_desc[i];
            if (packet.status != LIBUSB_TRANSFER_COMPLETED) return false;
            if ((transfer->endpoint & 0x80) == 0 && packet.actual_length != packet.length) return false;
        }
        return true;
    }

    size_t actual() const { return transfer->iso_packet_desc[0].actual_length; }
};

class Session {
    using Clock = std::chrono::steady_clock;
    Clock::time_point configurationDeadline = Clock::now() + std::chrono::seconds(2);

    void checkConfigurationDeadline() const {
        require(Clock::now() < configurationDeadline, "USB startup timed out");
    }

    void waitForConfiguration(std::chrono::milliseconds delay) const {
        std::this_thread::sleep_until(std::min(configurationDeadline, Clock::now() + delay));
        checkConfigurationDeadline();
    }

public:
    libusb_context *context = nullptr;
    libusb_device_handle *handle = nullptr;
    std::vector<int> claimed;
    Candidate chosen;
    int chosenIndex = -1;
    int deviceSpeed = LIBUSB_SPEED_UNKNOWN;
    bool highSpeed = false;
    uint32_t interval = 0;
    std::vector<std::unique_ptr<Slot>> slots;
    std::unique_ptr<Slot> feedbackSlot;

    Session(int fd, const std::vector<Candidate> &candidates) {
        try {
            // NO_DEVICE_DISCOVERY is required on Android: the USB permission grant
            // is the file descriptor, not a scan of /dev.
            libusb_init_option option{};
            option.option = LIBUSB_OPTION_NO_DEVICE_DISCOVERY;
            check(libusb_init_context(&context, &option, 1));
            check(libusb_wrap_sys_device(context, static_cast<intptr_t>(fd), &handle));
            deviceSpeed = libusb_get_device_speed(libusb_get_device(handle));
            highSpeed = deviceSpeed >= LIBUSB_SPEED_HIGH;
            check(libusb_set_auto_detach_kernel_driver(handle, 1));
            start(candidates, false);
        } catch (...) {
            closeDevice();
            throw;
        }
    }

    // Configures the first candidate that will and allocates its transfers. With
    // keepClaims a refused candidate only has its stream stopped: the interfaces
    // stay claimed, so the DAC never goes back to Android between formats.
    void start(const std::vector<Candidate> &candidates, bool keepClaims) {
        std::string failure = "No supported USB endpoint";
        for (size_t i = 0; i < candidates.size(); ++i) {
            checkConfigurationDeadline();
            try {
                configure(candidates[i]);
            } catch (const std::exception &e) {
                failure = e.what();
                if (!keepClaims) {
                    release();
                } else if (chosen.alternate > 0) {
                    libusb_set_interface_alt_setting(handle, chosen.interface, 0);
                }
                checkConfigurationDeadline();
                continue;
            }
            chosenIndex = static_cast<int>(i);
            const int packets = packetsPerTransfer();
            constexpr int kTargetSlots = 16;
            for (int s = 0; s < kTargetSlots; ++s) slots.push_back(std::make_unique<Slot>(packets, chosen.data.maxPacket));
            if (chosen.hasFeedback) feedbackSlot = std::make_unique<Slot>(1, chosen.feedback.maxPacket);
            controlBuffer.reserve(LIBUSB_CONTROL_SETUP_SIZE + 1024);
            checkConfigurationDeadline();
            configurationDeadline = Clock::time_point::max();
            return;
        }
        throw std::runtime_error(failure);
    }

    // Only after run() has returned, with every transfer drained.
    void retune(const std::vector<Candidate> &candidates) {
        if (chosen.alternate > 0) check(libusb_set_interface_alt_setting(handle, chosen.interface, 0));
        slots.clear();
        feedbackSlot.reset();
        chosenIndex = -1;
        configurationDeadline = Clock::now() + std::chrono::seconds(2);
        start(candidates, true);
    }

    ~Session() {
        bool drained = drain();
        if (!drained && activeControl && controlTransfer) {
            libusb_cancel_transfer(controlTransfer.get());
            const auto deadline = std::chrono::steady_clock::now() + std::chrono::milliseconds(100);
            auto anyPending = [&]() {
                if (activeControl) return true;
                if (feedbackSlot && feedbackSlot->pending) return true;
                for (const auto &slot : slots) {
                    if (slot && slot->pending) return true;
                }
                return false;
            };
            while (anyPending() && std::chrono::steady_clock::now() < deadline) {
                timeval timeout{0, 1000};
                libusb_handle_events_timeout(context, &timeout);
            }
            drained = !anyPending();
        }
        if (!drained) {
            for (auto &slot : slots) {
                if (slot && slot->pending) slot.release();
            }
            if (feedbackSlot && feedbackSlot->pending) feedbackSlot.release();
            if (activeControl) controlTransfer.release();
            slots.clear();
            feedbackSlot.reset();
            return;
        }
        slots.clear();
        feedbackSlot.reset();
        controlTransfer.reset();
        closeDevice();
    }

    void closeDevice() {
        release();
        if (handle) libusb_close(handle);
        if (context) libusb_exit(context);
    }

    int packetsPerTransfer() const {
        return static_cast<int>(std::min<uint32_t>(std::max<uint32_t>(4000 / interval, 1), 32));
    }

    int tryControl(bool input, uint8_t request, uint16_t value, uint16_t index, uint8_t *data, uint16_t size,
                   bool endpoint) {
        const uint8_t kind = (input ? 0x80 : 0) | 0x20 | (endpoint ? 2 : 1);
        constexpr unsigned int defaultTimeoutMs = 500;
        unsigned int timeoutMs = defaultTimeoutMs;
        if (configurationDeadline != Clock::time_point::max()) {
            const auto remaining = configurationDeadline - Clock::now();
            require(remaining > Clock::duration::zero(), "USB startup timed out");
            // A timeout of zero disables libusb's deadline.
            const auto milliseconds = std::chrono::ceil<std::chrono::milliseconds>(remaining).count();
            timeoutMs = static_cast<unsigned int>(std::min<int64_t>(milliseconds, defaultTimeoutMs));
        }
        return libusb_control_transfer(handle, kind, request, value, index, data, size, timeoutMs);
    }

    void control(bool input, uint8_t request, uint16_t value, uint16_t index, uint8_t *data, uint16_t size,
                 bool endpoint) {
        const int n = tryControl(input, request, value, index, data, size, endpoint);
        check(n);
        require(n == size, "Short USB control response");
    }

    void setSampleRate(const Candidate &c, bool verifyUac1) {
        const auto &ep = c.data;
        if (c.uac2) {
            const uint16_t index = static_cast<uint16_t>((c.clock << 8) | c.control);
            uint8_t rate[4];
            std::memcpy(rate, &c.format.sampleRate, 4);
            // A read-only clock already at the exact rate needs no SET_CUR; if GET_CUR stalls, try SET_CUR anyway.
            uint8_t current[4] = {};
            const int pre = tryControl(true, 1, 0x100, index, current, 4, false);
            if (pre != 4 || std::memcmp(current, rate, 4) != 0) {
                control(false, 1, 0x100, index, rate, 4, false);
                bool verified = false;
                bool stalled = false;
                for (int attempt = 0; attempt < 5; ++attempt) {
                    waitForConfiguration(std::chrono::milliseconds(20));
                    const int got = tryControl(true, 1, 0x100, index, current, 4, false);
                    if (got == 4 && std::memcmp(current, rate, 4) == 0) {
                        verified = true;
                        break;
                    }
                    if (got == LIBUSB_ERROR_PIPE) {
                        stalled = true;
                        break;
                    }
                    if (got < 0) check(got);
                }
                if (stalled) {
                    __android_log_print(ANDROID_LOG_WARN, "ReChordUsb",
                                        "UAC2 clock GET_CUR stalled after SET_CUR; proceeding");
                } else {
                    require(verified, "USB clock rate could not be verified");
                }
            }
        }
        checkConfigurationDeadline();
        check(libusb_set_interface_alt_setting(handle, c.interface, c.alternate));
        if (!c.uac2 && ep.rateControl) {
            uint8_t rate[3] = {static_cast<uint8_t>(c.format.sampleRate), static_cast<uint8_t>(c.format.sampleRate >> 8),
                               static_cast<uint8_t>(c.format.sampleRate >> 16)};
            control(false, 1, 0x100, ep.address, rate, 3, true);
            waitForConfiguration(std::chrono::milliseconds(30));
            if (verifyUac1) {
                uint8_t current[3] = {};
                const int got = tryControl(true, 0x81, 0x100, ep.address, current, 3, true);
                if (got == LIBUSB_ERROR_PIPE || (got >= 0 && got < 3)) {
                    __android_log_print(ANDROID_LOG_WARN, "ReChordUsb",
                                        "UAC1 endpoint GET_CUR unsupported (rc=%d); proceeding", got);
                } else {
                    check(got);
                    require(std::memcmp(current, rate, 3) == 0, "USB clock rate could not be verified");
                }
            }
        }
    }

    void configure(const Candidate &c) {
        const auto &ep = c.data;
        require(ep.interval >= 1 && ep.interval <= 4 && ep.maxPacket > 0 && ep.maxPacket <= 3072,
                "Unsupported USB interval/packet size");
        const bool hs = (deviceSpeed == LIBUSB_SPEED_UNKNOWN)
                            ? (c.uac2 || ep.maxPacket > 1023 || ep.interval > 1)
                            : (deviceSpeed >= LIBUSB_SPEED_HIGH);
        const uint32_t period = (hs ? 125u : 1000u) * (1u << (ep.interval - 1));
        const uint64_t maximumFrames = (static_cast<uint64_t>(c.format.sampleRate) * period + 999999) / 1000000;
        require(maximumFrames * c.format.channels * c.format.subslot <= ep.maxPacket,
                "USB endpoint bandwidth too small");
        for (int interface : {c.control, c.interface}) {
            if (std::find(claimed.begin(), claimed.end(), interface) != claimed.end()) continue;
            checkConfigurationDeadline();
            check(libusb_claim_interface(handle, interface));
            claimed.push_back(interface);
        }
        chosen = c;
        checkConfigurationDeadline();
        check(libusb_set_interface_alt_setting(handle, c.interface, 0));
        setSampleRate(c, true);
        waitForConfiguration(std::chrono::milliseconds(15));
        highSpeed = hs;
        interval = period;
    }

    void events() {
        timeval timeout{};
        check(libusb_handle_events_timeout(context, &timeout));
    }

    // Cancellation is asynchronous: keep every buffer and the context alive
    // until libusb acknowledges it, or time out safely if the kernel wedges.
    bool drain() {
        auto any = [this] {
            for (auto &slot : slots) if (slot->pending) return true;
            return activeControl || (feedbackSlot && feedbackSlot->pending);
        };
        for (auto &slot : slots) if (slot->pending) libusb_cancel_transfer(slot->transfer);
        if (feedbackSlot && feedbackSlot->pending) libusb_cancel_transfer(feedbackSlot->transfer);
        if (activeControl) libusb_cancel_transfer(controlTransfer.get());
        const auto deadline = std::chrono::steady_clock::now() + std::chrono::milliseconds(500);
        while (any() && std::chrono::steady_clock::now() < deadline) {
            timeval timeout{0, 1000};
            libusb_handle_events_timeout(context, &timeout);
        }
        if (any()) {
            __android_log_print(ANDROID_LOG_WARN, "ReChordUsb", "drain timed out with pending transfers");
            return false;
        }
        return true;
    }

    void recoverInterface() {
        check(libusb_set_interface_alt_setting(handle, chosen.interface, 0));
        setSampleRate(chosen, false);
        std::this_thread::sleep_for(std::chrono::milliseconds(15));
    }

    void release() {
        if (!handle) return;
        if (chosen.alternate > 0) libusb_set_interface_alt_setting(handle, chosen.interface, 0);
        for (auto it = claimed.rbegin(); it != claimed.rend(); ++it) libusb_release_interface(handle, *it);
        claimed.clear();
        chosen = Candidate{};
    }

    std::unique_ptr<ControlRequest> activeControl;
    std::vector<uint8_t> controlBuffer;
    std::unique_ptr<libusb_transfer, decltype(&libusb_free_transfer)> controlTransfer{nullptr, libusb_free_transfer};

    static void LIBUSB_CALL controlComplete(libusb_transfer *transfer) {
        auto &session = *static_cast<Session *>(transfer->user_data);
        auto request = std::move(session.activeControl);
        if (transfer->status != LIBUSB_TRANSFER_COMPLETED ||
            static_cast<size_t>(transfer->actual_length) != request->data.size()) {
            request->reply.set_exception(std::make_exception_ptr(std::runtime_error("USB control transfer failed")));
            return;
        }
        if (request->input) {
            std::copy_n(libusb_control_transfer_get_data(transfer), request->data.size(), request->data.begin());
        }
        request->reply.set_value(std::move(request->data));
    }

    void startControl(std::unique_ptr<ControlRequest> request) {
        try {
            require(std::chrono::steady_clock::now() < request->deadline, "USB control request expired");
            if (!controlTransfer) controlTransfer.reset(libusb_alloc_transfer(0));
            require(controlTransfer != nullptr, "USB control allocation failed");
            controlBuffer.resize(LIBUSB_CONTROL_SETUP_SIZE + request->data.size());
            libusb_fill_control_setup(controlBuffer.data(),
                request->input ? 0xa1 : 0x21, request->request, request->value, request->index,
                static_cast<uint16_t>(request->data.size()));
            if (!request->input) std::copy(request->data.begin(), request->data.end(),
                controlBuffer.begin() + LIBUSB_CONTROL_SETUP_SIZE);
            libusb_fill_control_transfer(controlTransfer.get(), handle, controlBuffer.data(), controlComplete, this, 500);
            check(libusb_submit_transfer(controlTransfer.get()));
            activeControl = std::move(request);
        } catch (...) {
            request->reply.set_exception(std::current_exception());
        }
    }

    static void LIBUSB_CALL onPollFdChanged(int, short, void *userData) {
        *static_cast<bool *>(userData) = true;
    }
    static void LIBUSB_CALL onPollFdRemoved(int, void *userData) {
        *static_cast<bool *>(userData) = true;
    }

    void run(State &state) {
        const size_t frame = static_cast<size_t>(chosen.format.subslot) * chosen.format.channels;
        const int packets = packetsPerTransfer();
        PacketClock clock(chosen.format.sampleRate, interval);
        uint8_t marker = 0x05;
        auto lastFeedback = std::chrono::steady_clock::now();
        auto lastUnderrunLog = std::chrono::steady_clock::time_point{};
        bool started = false;
        bool hadInFlight = false;
        uint64_t generation = 1;
        uint64_t reserved = 0;
        MusicCompletions completions;
        completions.restart(generation, 0);
        auto reconcile = [&] {
            auto error = LIBUSB_TRANSFER_COMPLETED;
            for (auto &slot : slots) {
                if (slot->pending || !slot->submitted) continue;
                for (int i = 0; i < slot->transfer->num_iso_packets; ++i) {
                    const auto &packet = slot->transfer->iso_packet_desc[i];
                    const size_t actual = packet.status == LIBUSB_TRANSFER_COMPLETED
                        ? std::min(packet.actual_length, packet.length) / frame : 0;
                    require(completions.complete(slot->music[i], actual), "USB completion window exceeded");
                }
                if (!slot->success() && error != LIBUSB_TRANSFER_NO_DEVICE) {
                    error = slot->transfer->status == LIBUSB_TRANSFER_COMPLETED
                        ? LIBUSB_TRANSFER_ERROR : slot->transfer->status;
                }
                slot->submitted = false;
            }
            const auto confirmed = completions.frames();
            state.bytes.consume((confirmed - state.frames) * frame);
            state.frames = confirmed;
            state.confirmed.store(confirmed, std::memory_order_release);
            return error;
        };
        auto rewind = [&] {
            reserved = state.frames;
            completions.nextAttempt(++generation);
        };
        auto settle = [&] {
            const auto deadline = std::chrono::steady_clock::now() + std::chrono::milliseconds(100);
            while (std::any_of(slots.begin(), slots.end(), [](const auto &slot) { return slot->pending; }) &&
                   std::chrono::steady_clock::now() < deadline) {
                timeval timeout{0, 1000};
                libusb_handle_events_timeout(context, &timeout);
            }
            return drain();
        };
        bool priming = true;
        auto primingSince = std::chrono::steady_clock::now();
        const size_t primeTarget = std::min(
            state.bytes.capacity() / 2,
            std::max<size_t>(static_cast<size_t>(chosen.format.sampleRate) * frame / 4, 16384)
        ) / frame * frame;
        constexpr size_t kMinSlots = 6;
        size_t activeSlots = slots.size();
        bool pollFdsDirty = true;
        int transientRecoveries = 0;
        auto recoveryWindowStart = std::chrono::steady_clock::now();
        auto recover = [&](std::unique_lock<std::mutex> &lock) {
            lock.unlock();
            const bool drained = settle();
            lock.lock();
            const auto error = reconcile();
            require(drained, "USB transfer cancellation timed out");
            require(error != LIBUSB_TRANSFER_NO_DEVICE, "USB device disconnected");
            rewind();
            lock.unlock();
            recoverInterface();
            lock.lock();
            if (feedbackSlot) feedbackSlot->submitted = false;
            clock = PacketClock(chosen.format.sampleRate, interval);
            marker = 0x05;
            hadInFlight = false;
            priming = true;
            primingSince = std::chrono::steady_clock::now();
            lastFeedback = primingSince;
        };
        libusb_set_pollfd_notifiers(context, onPollFdChanged, onPollFdRemoved, &pollFdsDirty);
        struct PollFdGuard {
            libusb_context *ctx;
            ~PollFdGuard() { libusb_set_pollfd_notifiers(ctx, nullptr, nullptr, nullptr); }
        } pollFdGuard{context};
        std::vector<pollfd> pollFds;
        auto pump = [&] {
            for (;;) {
                events();
                std::unique_lock<std::mutex> lock(state.mutex);
                if (state.stopRequested.load(std::memory_order_acquire)) state.playing = false;
                if (state.closed || state.retune) {
                    lock.unlock();
                    const bool drained = settle();
                    lock.lock();
                    reconcile();
                    require(drained, "USB transfer cancellation timed out");
                    break;
                }
                if (state.flush != state.flushed) {
                    lock.unlock();
                    require(drain(), "USB cancellation timed out");
                    lock.lock();
                    state.bytes.clear();
                    state.frames = 0;
                    state.confirmed.store(0, std::memory_order_release);
                    state.flushed = state.flush;
                    state.draining = false;
                    state.fenced = true;
                    for (auto &slot : slots) slot->submitted = false;
                    reserved = 0;
                    completions.restart(++generation, 0);
                    if (feedbackSlot) feedbackSlot->submitted = false;
                    clock = PacketClock(chosen.format.sampleRate, interval);
                    marker = 0x05;
                    started = false;
                    hadInFlight = false;
                    priming = true;
                    primingSince = std::chrono::steady_clock::now();
                    state.changed.notify_all();
                }
                // Account for transfers that completed, playing or not, so a pause
                // does not hold back the frame count by what was in flight.
                const auto error = reconcile();
                require(error != LIBUSB_TRANSFER_NO_DEVICE, "USB device disconnected");
                if (error != LIBUSB_TRANSFER_COMPLETED && state.playing) {
                    if (error == LIBUSB_TRANSFER_TIMED_OUT && activeSlots > kMinSlots) {
                        activeSlots = (activeSlots > 12) ? 12 : (activeSlots > 8) ? 8 : kMinSlots;
                    }
                    const auto now = std::chrono::steady_clock::now();
                    if (now - recoveryWindowStart > std::chrono::seconds(5)) {
                        recoveryWindowStart = now;
                        transientRecoveries = 0;
                    }
                    require(transientRecoveries++ < 3, "USB audio transfer failed");
                    recover(lock);
                    continue;
                }
                if (!state.playing) {
                    if (hadInFlight) {
                        lock.unlock();
                        const bool drained = settle();
                        lock.lock();
                        const auto settledError = reconcile();
                        require(drained, "USB transfer cancellation timed out");
                        require(settledError != LIBUSB_TRANSFER_NO_DEVICE, "USB device disconnected");
                        rewind();
                        if (feedbackSlot) feedbackSlot->submitted = false;
                        clock = PacketClock(chosen.format.sampleRate, interval);
                        marker = 0x05;
                    }
                    started = false;
                    hadInFlight = false;
                    priming = true;
                    primingSince = std::chrono::steady_clock::now();
                    if (state.playing) continue;
                    state.fenced = true;
                }
                if (state.playing) {
                    size_t inFlight = 0;
                    for (auto &slot : slots) if (slot->pending) ++inFlight;
                    if (hadInFlight && inFlight == 0) {
                        __android_log_print(ANDROID_LOG_WARN, "ReChordUsb",
                                            "hardware xHCI underrun (0 slots in flight) — recovering USB interface");
                        recover(lock);
                        continue;
                    }
                    if (!started) {
                        lastFeedback = std::chrono::steady_clock::now();
                        started = true;
                    }
                    if (state.draining) priming = false;
                    if (priming) {
                        const size_t queued = state.bytes.size();
                        if (queued == 0) {
                            primingSince = std::chrono::steady_clock::now();
                        } else if (queued >= primeTarget ||
                                   std::chrono::steady_clock::now() - primingSince >= std::chrono::milliseconds(350)) {
                            priming = false;
                        }
                    }
                    if (feedbackSlot) {
                        if (!feedbackSlot->pending) {
                            const size_t got = std::min(feedbackSlot->actual(), feedbackSlot->bytes.size());
                            if (feedbackSlot->submitted && got > 0 && feedbackSlot->success() &&
                                clock.feedback(feedbackSlot->bytes.data(), got, highSpeed, interval)) {
                                lastFeedback = std::chrono::steady_clock::now();
                            }
                            const size_t length = chosen.feedback.maxPacket;
                            feedbackSlot->submit(handle, chosen.feedback.address, &length, 1);
                        }
                        require(std::chrono::steady_clock::now() - lastFeedback < std::chrono::seconds(5),
                                "USB feedback stopped or invalid");
                    }
                    for (size_t s = 0; s < activeSlots; ++s) {
                        if (state.stopRequested.load(std::memory_order_acquire)) break;
                        auto &slot = slots[s];
                        if (slot->pending || slot->submitted) continue;
                        size_t lengths[32];
                        size_t total = 0;
                        auto nextClock = clock;
                        for (int i = 0; i < packets; ++i) {
                            lengths[i] = nextClock.next() * frame;
                            require(lengths[i] <= chosen.data.maxPacket, "USB feedback exceeded endpoint capacity");
                            total += lengths[i];
                        }
                        reserved = completions.firstUnresolved(reserved);
                        const size_t offset = (reserved - state.frames) * frame;
                        const size_t bytes = completions.unresolvedPrefix(reserved, total / frame) * frame;
                        const size_t available = priming ? 0 : state.bytes.peek(slot->bytes.data(), bytes, offset);
                        if (!priming && available < total) {
                            const auto now = std::chrono::steady_clock::now();
                            if (now - lastUnderrunLog >= std::chrono::seconds(1)) {
                                lastUnderrunLog = now;
                                __android_log_print(ANDROID_LOG_WARN, "ReChordUsb", "underrun: available=%zu total=%zu", available, total);
                            }
                        }
                        auto nextMarker = marker;
                        finishTransfer(slot->bytes.data(), total, available, chosen.format, nextMarker);
                        size_t remaining = available / frame;
                        uint64_t start = reserved;
                        for (int i = 0; i < packets; ++i) {
                            const size_t count = std::min(lengths[i] / frame, remaining);
                            slot->music[i] = {generation, start, count};
                            start += count;
                            remaining -= count;
                        }
                        try {
                            slot->submit(handle, chosen.data.address, lengths, packets);
                        } catch (const std::exception &) {
                            if (inFlight >= kMinSlots) {
                                activeSlots = inFlight;
                                __android_log_print(ANDROID_LOG_WARN, "ReChordUsb",
                                                    "xHCI ring capped at %zu slots (~%zums)", activeSlots, activeSlots * 4);
                                break;
                            }
                            throw;
                        }
                        marker = nextMarker;
                        clock = nextClock;
                        reserved += available / frame;
                        ++inFlight;
                        hadInFlight = true;
                    }
                }
                if (!activeControl && !state.controls.empty()) {
                    auto request = std::move(state.controls.front());
                    state.controls.pop_front();
                    lock.unlock();
                    startControl(std::move(request));
                    lock.lock();
                }
                state.changed.notify_all();
                const bool controlsReady = !activeControl && !state.controls.empty();
                lock.unlock();
                if (controlsReady) continue;
                timeval next{};
                const int hasDeadline = libusb_get_next_timeout(context, &next);
                check(hasDeadline);
                const int timeout = hasDeadline == 1
                    ? static_cast<int>(next.tv_sec * 1000 + (next.tv_usec + 999) / 1000) : -1;
                if (pollFdsDirty) {
                    pollFds.clear();
                    pollFds.push_back({state.wakeFd, POLLIN, 0});
                    const auto descriptors = libusb_get_pollfds(context);
                    require(descriptors != nullptr, "USB poll descriptors unavailable");
                    for (size_t i = 0; descriptors[i]; ++i) {
                        pollFds.push_back({descriptors[i]->fd, descriptors[i]->events, 0});
                    }
                    libusb_free_pollfds(descriptors);
                    pollFdsDirty = false;
                }
                const int ready = poll(pollFds.data(), pollFds.size(), timeout);
                const int pollError = ready < 0 ? errno : 0;
                require(ready >= 0 || pollError == EINTR, "USB poll failed");
                if (ready > 0 && (pollFds.front().revents & POLLIN)) {
                    uint64_t signal;
                    while (::read(state.wakeFd, &signal, sizeof(signal)) < 0 && errno == EINTR) {}
                }
            }
        };
        try {
            pump();
        } catch (...) {
            // Keep the last contiguous prefix available to handoff even when
            // the worker exits due to a poll, interface or submission fault.
            settle();
            std::lock_guard<std::mutex> lock(state.mutex);
            reconcile();
            throw;
        }
    }
};

class Output {
    State state;
    std::thread worker;
    size_t frameBytes = 0;
    size_t capacity = 0;

    void throwIfFailed() {
        require(!state.closed, "USB output closed");
        if (!state.error.empty()) throw std::runtime_error(state.error);
    }

    // About one second of audio, and never less than 768 KiB, in whole frames.
    static size_t ringCapacity(const Format &fmt) {
        const size_t fBytes = static_cast<size_t>(fmt.subslot) * fmt.channels;
        const size_t rawCap = std::max<size_t>(static_cast<size_t>(fmt.sampleRate) * fBytes, 768 * 1024);
        return (rawCap / fBytes) * fBytes;
    }

    // Sizes the queue for the format now configured and starts it from nothing.
    // The caller holds state.mutex.
    void resetStream(const Format &fmt) {
        frameBytes = static_cast<size_t>(fmt.subslot) * fmt.channels;
        capacity = ringCapacity(fmt);
        state.bytes.reset(capacity);
        state.playing = false;
        state.fenced = true;
        state.frames = 0;
        state.confirmed.store(0, std::memory_order_release);
        state.draining.store(false, std::memory_order_release);
        state.stopRequested.store(false, std::memory_order_release);
        state.flushed = state.flush;
    }

public:
    Format format;
    int chosen = -1;

    Output(int fd, std::vector<Candidate> candidates) {
        require(fd >= 0 && !candidates.empty() && candidates.size() <= 32, "Invalid USB device/configuration");
        std::promise<std::pair<int, Format>> opened;
        auto result = opened.get_future();
        worker = std::thread([this, fd, candidates = std::move(candidates), opened = std::move(opened)]() mutable {
            pthread_setname_np(pthread_self(), "ReChordUsbOut");
            if (setpriority(PRIO_PROCESS, 0, -19) != 0 && setpriority(PRIO_PROCESS, 0, -16) != 0) {
                __android_log_print(ANDROID_LOG_WARN, "ReChordUsb", "Could not raise USB worker priority: errno=%d", errno);
            }
            std::unique_ptr<Session> session;
            try {
                // Android owns the descriptor and keeps it open until this
                // worker has joined.
                session = std::make_unique<Session>(fd, candidates);
                const auto &fmt = session->chosen.format;
                {
                    std::lock_guard<std::mutex> lock(state.mutex);
                    resetStream(fmt);
                }
                opened.set_value({session->chosenIndex, fmt});
            } catch (...) {
                opened.set_exception(std::current_exception());
                return;
            }
            try {
                for (;;) {
                    session->run(state);
                    std::unique_ptr<RetuneRequest> request;
                    {
                        std::lock_guard<std::mutex> lock(state.mutex);
                        if (state.closed || !state.retune) break;
                        request = std::move(state.retune);
                    }
                    try {
                        session->retune(request->candidates);
                        const auto &fmt = session->chosen.format;
                        {
                            std::lock_guard<std::mutex> lock(state.mutex);
                            resetStream(fmt);
                            format = fmt;
                            chosen = session->chosenIndex;
                        }
                        request->reply.set_value({session->chosenIndex, fmt});
                    } catch (...) {
                        request->reply.set_exception(std::current_exception());
                        throw;
                    }
                }
            } catch (const std::exception &e) {
                std::lock_guard<std::mutex> lock(state.mutex);
                state.error = e.what();
                state.playing = false;
                state.faulted.store(true, std::memory_order_release);
            }
            session.reset();
            std::lock_guard<std::mutex> lock(state.mutex);
            for (auto &request : state.controls) {
                request->reply.set_exception(std::make_exception_ptr(std::runtime_error("USB output closed")));
            }
            state.controls.clear();
            if (state.retune) {
                state.retune->reply.set_exception(std::make_exception_ptr(std::runtime_error("USB output closed")));
                state.retune.reset();
            }
            state.changed.notify_all();
        });
        try {
            auto [index, chosenFormat] = result.get();
            chosen = index;
            format = chosenFormat;
        } catch (...) {
            worker.join();
            throw;
        }
    }

    ~Output() { close(); }

    // Nonblocking: takes what fits in the bounded queue (about 600 ms).
    int write(const uint8_t *data, size_t size) {
        require(size <= 256 * 1024 && size % frameBytes == 0, "Invalid USB frame buffer");
        std::lock_guard<std::mutex> lock(state.mutex);
        throwIfFailed();
        const size_t before = state.bytes.size();
        const size_t aligned = std::min(size, state.bytes.freeSpace()) / frameBytes * frameBytes;
        const size_t n = state.bytes.write(data, aligned);
        if (n > 0 && before < capacity / 2) state.wake();
        state.changed.notify_all();
        return static_cast<int>(n);
    }

    size_t capacityFrames() const { return capacity / frameBytes; }

    // Moves a stopped stream to another format while the DAC stays claimed. Any
    // failure ends the session, and the caller closes it.
    void retune(std::vector<Candidate> candidates) {
        require(!candidates.empty() && candidates.size() <= 32, "Invalid USB configuration");
        auto request = std::make_unique<RetuneRequest>();
        request->candidates = std::move(candidates);
        auto reply = request->reply.get_future();
        {
            std::lock_guard<std::mutex> lock(state.mutex);
            throwIfFailed();
            require(!state.playing && state.fenced && !state.retune, "USB output is not stopped");
            state.retune = std::move(request);
            state.wake();
            state.changed.notify_all();
        }
        require(reply.wait_for(std::chrono::milliseconds(2500)) == std::future_status::ready, "USB retune timed out");
        reply.get();
    }

    void setPlaying(bool playing) {
        std::lock_guard<std::mutex> lock(state.mutex);
        throwIfFailed();
        state.playing = playing;
        if (playing) state.fenced = false;
        state.wake();
        state.changed.notify_all();
    }

    void requestDrain() {
        require(!failed(), "USB output failed");
        state.draining.store(true, std::memory_order_release);
        state.wake();
    }

    void requestFence() {
        state.stopRequested.store(true, std::memory_order_release);
        state.wake();
    }

    bool fence() {
        std::unique_lock<std::mutex> lock(state.mutex);
        state.playing = false;
        state.wake();
        return state.changed.wait_for(lock, std::chrono::milliseconds(650), [this] {
            return state.fenced || !state.error.empty() || state.closed;
        }) && state.fenced;
    }

    // Cancels in-flight transfers, clears queued audio and resets the frame count.
    void flush() {
        std::unique_lock<std::mutex> lock(state.mutex);
        state.playing = false;
        state.flush++;
        state.wake();
        state.changed.notify_all();
        const bool done = state.changed.wait_for(lock, std::chrono::seconds(2), [this] {
            return state.flushed == state.flush || !state.error.empty() || state.closed;
        });
        throwIfFailed();
        require(done, "USB cancellation timed out");
    }

    // Completed USB frames since the last flush, excluding inserted silence.
    uint64_t frames() const { return state.confirmed.load(std::memory_order_acquire); }

    bool failed() const { return state.faulted.load(std::memory_order_acquire); }

    std::vector<uint8_t> control(bool input, int request, int value, int index, std::vector<uint8_t> data) {
        auto pending = std::make_unique<ControlRequest>();
        pending->input = input;
        pending->request = static_cast<uint8_t>(request);
        pending->value = static_cast<uint16_t>(value);
        pending->index = static_cast<uint16_t>(index);
        pending->data = std::move(data);
        pending->deadline = std::chrono::steady_clock::now() + std::chrono::seconds(1);
        auto reply = pending->reply.get_future();
        {
            std::lock_guard<std::mutex> lock(state.mutex);
            throwIfFailed();
            require(state.controls.size() < 8, "USB control requests busy");
            state.controls.push_back(std::move(pending));
            state.wake();
            state.changed.notify_all();
        }
        require(reply.wait_for(std::chrono::milliseconds(1500)) == std::future_status::ready, "USB control request timed out");
        return reply.get();
    }

    void close() {
        {
            std::lock_guard<std::mutex> lock(state.mutex);
            state.closed = true;
            state.wake();
            state.changed.notify_all();
        }
        if (worker.joinable()) worker.join();
    }
};

void report(JNIEnv *env, const std::exception &error) {
    env->ThrowNew(env->FindClass("java/lang/IllegalStateException"), error.what());
}

std::mutex handlesMutex;
std::unordered_map<jlong, std::shared_ptr<Output>> handles;
jlong nextHandle = 1;

std::shared_ptr<Output> get(jlong id) {
    std::lock_guard<std::mutex> lock(handlesMutex);
    auto it = handles.find(id);
    require(it != handles.end(), "USB output handle closed");
    return it->second;
}

std::vector<Candidate> decode(const jint *v, jsize length) {
    require(length > 0 && length % kCandidateInts == 0, "Invalid USB candidate list");
    std::vector<Candidate> result;
    for (jsize at = 0; at < length; at += kCandidateInts) {
        const jint *c = v + at;
        Candidate candidate;
        candidate.control = c[0];
        candidate.interface = c[1];
        candidate.alternate = c[2];
        candidate.uac2 = c[3] != 0;
        candidate.clock = c[4];
        candidate.data.address = static_cast<uint8_t>(c[5]);
        candidate.data.attributes = static_cast<uint8_t>(c[6]);
        candidate.data.maxPacket = static_cast<size_t>(c[7]);
        candidate.data.interval = c[8];
        candidate.data.rateControl = c[9] != 0;
        candidate.hasFeedback = c[10] >= 0;
        candidate.feedback.address = static_cast<uint8_t>(c[10]);
        candidate.feedback.maxPacket = static_cast<size_t>(c[11]);
        candidate.format.sampleRate = static_cast<uint32_t>(c[12]);
        candidate.format.channels = c[13];
        candidate.format.subslot = c[14];
        candidate.format.bits = c[15];
        require(c[16] >= 0 && c[16] <= 3, "Invalid USB encoding");
        candidate.format.encoding = static_cast<Encoding>(c[16]);
        require(candidate.format.channels >= 1 && candidate.format.channels <= 2 && candidate.format.subslot >= 2 &&
                    candidate.format.subslot <= 4 && candidate.format.sampleRate > 0,
                "Invalid USB format");
        result.push_back(candidate);
    }
    return result;
}
} // namespace

#define JNI_USB(name) Java_com_music_bitchord_playback_audio_bitperfect_usb_UsbDirectNative_##name

extern "C" {
JNIEXPORT jlong JNICALL JNI_USB(open)(JNIEnv *env, jobject, jint fd, jintArray candidates) {
    try {
        const jsize length = env->GetArrayLength(candidates);
        std::vector<jint> values(static_cast<size_t>(length));
        env->GetIntArrayRegion(candidates, 0, length, values.data());
        auto output = std::make_shared<Output>(fd, decode(values.data(), length));
        std::lock_guard<std::mutex> lock(handlesMutex);
        const jlong id = nextHandle++;
        handles.emplace(id, std::move(output));
        return id;
    } catch (const std::exception &e) {
        report(env, e);
        return 0;
    }
}
JNIEXPORT void JNICALL JNI_USB(retune)(JNIEnv *env, jobject, jlong handle, jintArray candidates) {
    try {
        const jsize length = env->GetArrayLength(candidates);
        std::vector<jint> values(static_cast<size_t>(length));
        env->GetIntArrayRegion(candidates, 0, length, values.data());
        get(handle)->retune(decode(values.data(), length));
    } catch (const std::exception &e) {
        report(env, e);
    }
}
JNIEXPORT jint JNICALL JNI_USB(chosen)(JNIEnv *env, jobject, jlong handle) {
    try { return get(handle)->chosen; } catch (const std::exception &e) { report(env, e); return -1; }
}
JNIEXPORT jint JNICALL JNI_USB(capacity)(JNIEnv *env, jobject, jlong handle) {
    try { return static_cast<jint>(get(handle)->capacityFrames()); } catch (const std::exception &e) { report(env, e); return 0; }
}
JNIEXPORT jint JNICALL JNI_USB(write)(JNIEnv *env, jobject, jlong handle, jobject buffer, jint offset, jint count) {
    try {
        auto *data = static_cast<uint8_t *>(env->GetDirectBufferAddress(buffer));
        const auto size = env->GetDirectBufferCapacity(buffer);
        require(data && offset >= 0 && count >= 0 && offset <= size && count <= size - offset, "Invalid PCM buffer");
        return get(handle)->write(data + offset, static_cast<size_t>(count));
    } catch (const std::exception &e) {
        report(env, e);
        return 0;
    }
}
JNIEXPORT void JNICALL JNI_USB(setPlaying)(JNIEnv *env, jobject, jlong handle, jboolean playing) {
    try { get(handle)->setPlaying(playing); } catch (const std::exception &e) { report(env, e); }
}
JNIEXPORT void JNICALL JNI_USB(flush)(JNIEnv *env, jobject, jlong handle) {
    try { get(handle)->flush(); } catch (const std::exception &e) { report(env, e); }
}
JNIEXPORT jlong JNICALL JNI_USB(frames)(JNIEnv *env, jobject, jlong handle) {
    try { return static_cast<jlong>(get(handle)->frames()); } catch (const std::exception &e) { report(env, e); return 0; }
}
JNIEXPORT jboolean JNICALL JNI_USB(failed)(JNIEnv *, jobject, jlong handle) {
    try { return get(handle)->failed(); } catch (const std::exception &) { return true; }
}
JNIEXPORT void JNICALL JNI_USB(requestDrain)(JNIEnv *env, jobject, jlong handle) {
    try { get(handle)->requestDrain(); } catch (const std::exception &e) { report(env, e); }
}
JNIEXPORT void JNICALL JNI_USB(requestFence)(JNIEnv *env, jobject, jlong handle) {
    try { get(handle)->requestFence(); } catch (const std::exception &e) { report(env, e); }
}
JNIEXPORT jboolean JNICALL JNI_USB(fence)(JNIEnv *, jobject, jlong handle) {
    try { return get(handle)->fence(); } catch (const std::exception &) { return false; }
}
JNIEXPORT jbyteArray JNICALL JNI_USB(control)(JNIEnv *env, jobject, jlong handle, jboolean input, jint request,
                                              jint value, jint index, jbyteArray data) {
    try {
        const jsize length = env->GetArrayLength(data);
        require(length >= 0 && length <= 1024, "Invalid USB control length");
        std::vector<uint8_t> bytes(static_cast<size_t>(length));
        env->GetByteArrayRegion(data, 0, length, reinterpret_cast<jbyte *>(bytes.data()));
        auto reply = get(handle)->control(input, request, value, index, std::move(bytes));
        auto result = env->NewByteArray(static_cast<jsize>(reply.size()));
        if (result) env->SetByteArrayRegion(result, 0, static_cast<jsize>(reply.size()),
                                            reinterpret_cast<const jbyte *>(reply.data()));
        return result;
    } catch (const std::exception &e) {
        report(env, e);
        return nullptr;
    }
}
JNIEXPORT jlong JNICALL JNI_USB(close)(JNIEnv *, jobject, jlong handle) {
    std::shared_ptr<Output> output;
    {
        std::lock_guard<std::mutex> lock(handlesMutex);
        auto it = handles.find(handle);
        if (it == handles.end()) return 0;
        output = std::move(it->second);
        handles.erase(it);
    }
    output->close();
    return static_cast<jlong>(output->frames());
}
}
