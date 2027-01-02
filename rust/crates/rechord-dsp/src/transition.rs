//! 4th-order Butterworth SVF transition low-pass/high-pass filter + tape feedback echo-out.
//!
//! Zero heap allocations on the audio thread (`process_float`, `process_pcm16`).
//! Echo ring buffers are allocated off-thread and adopted atomically by the audio thread.

use std::f64::consts::PI;

use crate::pcm::clamp_16_from_float;

pub const OPEN_HZ: f32 = 20_000.0;
pub const OFF_HZ: f32 = 20.0;
pub const MAX_HIGH_PASS_HZ: f32 = 2_000.0;
const MIN_HZ: f32 = 10.0;
const STAGES: usize = 2;
const BUTTERWORTH_Q: [f32; STAGES] = [0.54120, 1.30656];
const GLIDE_FRAMES: usize = 64;
const GLIDE_RATE: f32 = 0.05;
const SETTLED_HZ: f32 = 1.0;
const MAX_CUTOFF_FRACTION: f32 = 0.45;
const ECHO_FEEDBACK: f32 = 0.4;
const ECHO_WET: f32 = 0.5;
const ECHO_LOW_PASS_HZ: f32 = 3_500.0;
const ECHO_HIGH_PASS_HZ: f32 = 250.0;
pub const MAX_ECHO_SECONDS: f32 = 1.0;
const INV_16: f32 = 1.0 / 32_768.0;

pub struct TransitionFilterEngine {
    target_low_pass_hz: f32,
    target_high_pass_hz: f32,
    channel_count: usize,
    sample_rate: i32,

    current_low_pass_hz: f32,
    current_high_pass_hz: f32,

    low_state: Vec<f32>,
    high_state: Vec<f32>,

    low_a1: [f32; STAGES],
    low_a2: [f32; STAGES],
    low_a3: [f32; STAGES],
    high_a1: [f32; STAGES],
    high_a2: [f32; STAGES],
    high_a3: [f32; STAGES],
    high_k: [f32; STAGES],
    filter_state_dirty: bool,

    // Echo state (audio thread owned)
    echo_engaged: bool,
    echo_target_send: f32,
    echo_target_dry: f32,
    echo_seconds: f32,
    echo_generation: i64,
    echo_seen_generation: i64,

    echo_ring: Vec<f32>,
    echo_delay_frames: usize,
    echo_position: usize,
    echo_send: f32,
    echo_dry: f32,
    echo_low: Vec<f32>,
    echo_high: Vec<f32>,
    echo_low_coeff: f32,
    echo_high_coeff: f32,

    pub scratch: Vec<f32>,
}

impl Default for TransitionFilterEngine {
    fn default() -> Self {
        Self::new()
    }
}

impl TransitionFilterEngine {
    pub fn new() -> Self {
        Self {
            target_low_pass_hz: OPEN_HZ,
            target_high_pass_hz: OFF_HZ,
            channel_count: 0,
            sample_rate: 0,
            current_low_pass_hz: OPEN_HZ,
            current_high_pass_hz: OFF_HZ,
            low_state: Vec::new(),
            high_state: Vec::new(),
            low_a1: [0.0; STAGES],
            low_a2: [0.0; STAGES],
            low_a3: [0.0; STAGES],
            high_a1: [0.0; STAGES],
            high_a2: [0.0; STAGES],
            high_a3: [0.0; STAGES],
            high_k: [0.0; STAGES],
            filter_state_dirty: false,
            echo_engaged: false,
            echo_target_send: 0.0,
            echo_target_dry: 1.0,
            echo_seconds: 0.0,
            echo_generation: 0,
            echo_seen_generation: 0,
            echo_ring: Vec::new(),
            echo_delay_frames: 0,
            echo_position: 0,
            echo_send: 0.0,
            echo_dry: 1.0,
            echo_low: Vec::new(),
            echo_high: Vec::new(),
            echo_low_coeff: 0.0,
            echo_high_coeff: 0.0,
            scratch: Vec::new(),
        }
    }

    pub fn set_cutoffs(&mut self, low_pass_hz: f32, high_pass_hz: f32) {
        self.target_low_pass_hz = if low_pass_hz.is_finite() {
            low_pass_hz.clamp(MIN_HZ, OPEN_HZ)
        } else {
            OPEN_HZ
        };
        self.target_high_pass_hz = if high_pass_hz.is_finite() {
            high_pass_hz.clamp(OFF_HZ, MAX_HIGH_PASS_HZ)
        } else {
            OFF_HZ
        };
    }

    /// Updates echo parameters on the audio thread and adopts any pre-allocated ring buffer
    /// (returning any displaced old ring so callers can drop it off the hot path if desired).
    pub fn sync_echo(
        &mut self,
        engaged: bool,
        delay_seconds: f32,
        send: f32,
        dry: f32,
        generation: i64,
        pending_ring: Option<Vec<f32>>,
    ) -> Option<Vec<f32>> {
        self.echo_engaged = engaged;
        self.echo_seconds = if delay_seconds.is_finite() {
            delay_seconds.clamp(0.0, MAX_ECHO_SECONDS)
        } else {
            0.0
        };
        self.echo_target_send = if send.is_finite() {
            send.clamp(0.0, 1.0)
        } else {
            0.0
        };
        self.echo_target_dry = if dry.is_finite() {
            dry.clamp(0.0, 1.0)
        } else {
            1.0
        };
        self.echo_generation = generation;
        if let Some(new_ring) = pending_ring {
            let old = std::mem::replace(&mut self.echo_ring, new_ring);
            // Force start_echo() so echo_delay_frames is always recomputed against the new ring.
            self.echo_seen_generation = generation.wrapping_sub(1);
            if old.capacity() > 0 {
                return Some(old);
            }
        }
        None
    }

    pub fn is_filtering(&self) -> bool {
        self.target_low_pass_hz < OPEN_HZ
            || self.target_high_pass_hz > OFF_HZ
            || self.current_low_pass_hz < OPEN_HZ - SETTLED_HZ
            || self.current_high_pass_hz > OFF_HZ + SETTLED_HZ
    }

    pub fn is_echoing(&self) -> bool {
        self.echo_engaged
    }

    pub fn configure(&mut self, sample_rate: i32, channel_count: usize) {
        self.sample_rate = sample_rate;
        self.channel_count = channel_count;
        let required_state = channel_count.saturating_mul(STAGES).saturating_mul(2);
        if self.low_state.len() != required_state {
            self.low_state.resize(required_state, 0.0);
            self.high_state.resize(required_state, 0.0);
        }
        self.current_low_pass_hz = self.target_low_pass_hz;
        self.current_high_pass_hz = self.target_high_pass_hz;
        if self.echo_low.len() != channel_count {
            self.echo_low.resize(channel_count, 0.0);
            self.echo_high.resize(channel_count, 0.0);
        }
        self.echo_low_coeff = one_pole(ECHO_LOW_PASS_HZ, sample_rate);
        self.echo_high_coeff = one_pole(ECHO_HIGH_PASS_HZ, sample_rate);
        self.echo_seen_generation = self.echo_generation.wrapping_sub(1);
    }

    pub fn flush(&mut self) {
        self.low_state.fill(0.0);
        self.high_state.fill(0.0);
        self.current_low_pass_hz = self.target_low_pass_hz;
        self.current_high_pass_hz = self.target_high_pass_hz;
        self.echo_seen_generation = self.echo_generation.wrapping_sub(1);
    }

    pub fn reset(&mut self) {
        self.echo_engaged = false;
        self.echo_target_send = 0.0;
        self.echo_target_dry = 1.0;
        self.echo_ring = Vec::new();
        self.echo_seen_generation = self.echo_generation.wrapping_sub(1);
        self.target_low_pass_hz = OPEN_HZ;
        self.target_high_pass_hz = OFF_HZ;
        self.current_low_pass_hz = OPEN_HZ;
        self.current_high_pass_hz = OFF_HZ;
        self.low_state.clear();
        self.high_state.clear();
        self.filter_state_dirty = false;
        self.channel_count = 0;
        self.sample_rate = 0;
    }

    /// Processes interleaved Float32 samples in-place. Preserves headroom.
    /// Returns `(wrote_samples, is_filtering, is_echoing)`.
    pub fn process_float(&mut self, samples: &mut [f32], frame_count: usize) -> (bool, bool, bool) {
        if frame_count == 0 || self.channel_count < 1 || self.sample_rate <= 0 {
            return (false, self.is_filtering(), self.echo_engaged);
        }
        let Some(total) = frame_count.checked_mul(self.channel_count) else {
            return (false, self.is_filtering(), self.echo_engaged);
        };
        if total > samples.len() {
            return (false, self.is_filtering(), self.echo_engaged);
        }
        let filtered = self.filter_float(samples, frame_count);
        let echoed = if self.echo_engaged {
            self.echo_float(samples, frame_count);
            true
        } else {
            false
        };
        (filtered || echoed, self.is_filtering(), self.echo_engaged)
    }

    /// Processes 16-bit native-endian PCM frames into `output` (filter only, matching Media3 path).
    pub fn process_pcm16(&mut self, input: &[u8], output: &mut [u8], frame_count: usize) {
        if frame_count == 0 || self.channel_count < 1 || self.sample_rate <= 0 {
            return;
        }
        let Some(bytes_per_frame) = self.channel_count.checked_mul(2) else {
            return;
        };
        let Some(byte_len) = frame_count.checked_mul(bytes_per_frame) else {
            return;
        };
        if byte_len > input.len() || byte_len > output.len() {
            return;
        }

        if self.echo_engaged {
            const SCRATCH_SAMPLES: usize = 512;
            let ch_count = self.channel_count;
            if ch_count <= SCRATCH_SAMPLES {
                let max_chunk_frames = (SCRATCH_SAMPLES / ch_count).max(1);
                let mut scratch = [0.0_f32; SCRATCH_SAMPLES];
                let mut frame_offset = 0usize;
                while frame_offset < frame_count {
                    let chunk = (frame_count - frame_offset).min(max_chunk_frames);
                    let sample_len = chunk * ch_count;
                    let base_byte = frame_offset * bytes_per_frame;
                    for (i, slot) in scratch.iter_mut().take(sample_len).enumerate() {
                        let off = base_byte + i * 2;
                        *slot = i16::from_ne_bytes([input[off], input[off + 1]]) as f32 * INV_16;
                    }
                    let slice = &mut scratch[..sample_len];
                    self.filter_float(slice, chunk);
                    self.echo_float(slice, chunk);
                    for (i, &sample) in slice.iter().enumerate() {
                        let off = base_byte + i * 2;
                        let out = clamp_16_from_float(sample).to_ne_bytes();
                        output[off] = out[0];
                        output[off + 1] = out[1];
                    }
                    frame_offset += chunk;
                }
                return;
            }
        }

        let target_low = self.target_low_pass_hz;
        let target_high = self.target_high_pass_hz;
        let parked = target_low >= OPEN_HZ
            && target_high <= OFF_HZ
            && self.current_low_pass_hz >= OPEN_HZ - SETTLED_HZ
            && self.current_high_pass_hz <= OFF_HZ + SETTLED_HZ;
        if parked {
            self.clear_state_if_needed();
            output[..byte_len].copy_from_slice(&input[..byte_len]);
            return;
        }
        self.filter_state_dirty = true;

        let ch_count = self.channel_count;
        let mut remaining = frame_count;
        let mut frame_idx = 0usize;
        while remaining > 0 {
            let sub_block = remaining.min(GLIDE_FRAMES);
            self.current_low_pass_hz = glide_hz(self.current_low_pass_hz, target_low);
            self.current_high_pass_hz = glide_hz(self.current_high_pass_hz, target_high);
            let low_on = self.current_low_pass_hz < OPEN_HZ - SETTLED_HZ;
            let high_on = self.current_high_pass_hz > OFF_HZ + SETTLED_HZ;
            if low_on {
                self.update_low_coefficients();
            }
            if high_on {
                self.update_high_coefficients();
            }

            for _ in 0..sub_block {
                let base = frame_idx * bytes_per_frame;
                for channel in 0..ch_count {
                    let off = base + channel * 2;
                    let mut sample =
                        i16::from_ne_bytes([input[off], input[off + 1]]) as f32 * INV_16;
                    if low_on {
                        sample = self.low_pass(channel, sample);
                    }
                    if high_on {
                        sample = self.high_pass(channel, sample);
                    }
                    let out = clamp_16_from_float(sample).to_ne_bytes();
                    output[off] = out[0];
                    output[off + 1] = out[1];
                }
                frame_idx += 1;
            }
            remaining -= sub_block;
        }
    }

    fn filter_float(&mut self, samples: &mut [f32], frame_count: usize) -> bool {
        let target_low = self.target_low_pass_hz;
        let target_high = self.target_high_pass_hz;
        let parked = target_low >= OPEN_HZ
            && target_high <= OFF_HZ
            && self.current_low_pass_hz >= OPEN_HZ - SETTLED_HZ
            && self.current_high_pass_hz <= OFF_HZ + SETTLED_HZ;
        if parked {
            self.clear_state_if_needed();
            return false;
        }
        self.filter_state_dirty = true;

        let ch_count = self.channel_count;
        let mut remaining = frame_count;
        let mut frame_offset = 0;
        while remaining > 0 {
            let sub_block = remaining.min(GLIDE_FRAMES);
            self.current_low_pass_hz = glide_hz(self.current_low_pass_hz, target_low);
            self.current_high_pass_hz = glide_hz(self.current_high_pass_hz, target_high);
            let low_on = self.current_low_pass_hz < OPEN_HZ - SETTLED_HZ;
            let high_on = self.current_high_pass_hz > OFF_HZ + SETTLED_HZ;
            if low_on {
                self.update_low_coefficients();
            }
            if high_on {
                self.update_high_coefficients();
            }

            for f in 0..sub_block {
                let base = (frame_offset + f) * ch_count;
                for channel in 0..ch_count {
                    let mut sample = samples[base + channel];
                    if low_on {
                        sample = self.low_pass(channel, sample);
                    }
                    if high_on {
                        sample = self.high_pass(channel, sample);
                    }
                    samples[base + channel] = sample;
                }
            }
            frame_offset += sub_block;
            remaining -= sub_block;
        }
        true
    }

    fn echo_float(&mut self, samples: &mut [f32], frame_count: usize) {
        if self.echo_seen_generation != self.echo_generation {
            self.start_echo();
        }
        let channels = self.channel_count;
        let delay = self.echo_delay_frames;
        let target_send = self.echo_target_send;
        let target_dry = self.echo_target_dry;
        let send_step = (target_send - self.echo_send) / frame_count as f32;
        let dry_step = (target_dry - self.echo_dry) / frame_count as f32;
        let mut send = self.echo_send;
        let mut dry = self.echo_dry;

        if delay == 0 {
            for f in 0..frame_count {
                dry += dry_step;
                let base = f * channels;
                for c in 0..channels {
                    samples[base + c] *= dry;
                }
            }
            self.echo_send = target_send;
            self.echo_dry = target_dry;
            return;
        }

        let low_coeff = self.echo_low_coeff;
        let high_coeff = self.echo_high_coeff;
        let mut position = self.echo_position;
        for f in 0..frame_count {
            send += send_step;
            dry += dry_step;
            let base = f * channels;
            let ring_base = position * channels;
            for c in 0..channels {
                let input = samples[base + c];
                let delayed = self.echo_ring[ring_base + c];
                let darker = self.echo_low[c] + low_coeff * (delayed - self.echo_low[c]);
                self.echo_low[c] = darker;
                let rumble = self.echo_high[c] + high_coeff * (darker - self.echo_high[c]);
                self.echo_high[c] = rumble;
                self.echo_ring[ring_base + c] = input * send + (darker - rumble) * ECHO_FEEDBACK;
                samples[base + c] = input * dry + delayed * ECHO_WET;
            }
            position += 1;
            if position == delay {
                position = 0;
            }
        }
        self.echo_position = position;
        self.echo_send = target_send;
        self.echo_dry = target_dry;
    }

    fn start_echo(&mut self) {
        self.echo_seen_generation = self.echo_generation;
        let channels = self.channel_count.max(1);
        let max_frames = self.echo_ring.len() / channels;
        let requested = (self.echo_seconds * self.sample_rate as f32).max(0.0) as usize;
        self.echo_delay_frames = requested.min(max_frames);
        self.echo_ring[..self.echo_delay_frames * channels].fill(0.0);
        self.echo_low.fill(0.0);
        self.echo_high.fill(0.0);
        self.echo_position = 0;
        self.echo_send = 0.0;
        self.echo_dry = 1.0;
    }

    fn clear_state_if_needed(&mut self) {
        if !self.filter_state_dirty {
            return;
        }
        self.low_state.fill(0.0);
        self.high_state.fill(0.0);
        self.filter_state_dirty = false;
    }

    fn usable_cutoff(&self, hz: f32) -> f32 {
        hz.clamp(MIN_HZ, self.sample_rate as f32 * MAX_CUTOFF_FRACTION)
    }

    fn update_low_coefficients(&mut self) {
        if self.sample_rate <= 0 {
            return;
        }
        let g = (PI * self.usable_cutoff(self.current_low_pass_hz) as f64 / self.sample_rate as f64)
            .tan() as f32;
        for stage in 0..STAGES {
            let k = 1.0 / BUTTERWORTH_Q[stage];
            let a1 = 1.0 / (1.0 + g * (g + k));
            self.low_a1[stage] = a1;
            self.low_a2[stage] = g * a1;
            self.low_a3[stage] = g * (g * a1);
        }
    }

    fn update_high_coefficients(&mut self) {
        if self.sample_rate <= 0 {
            return;
        }
        let g = (PI * self.usable_cutoff(self.current_high_pass_hz) as f64
            / self.sample_rate as f64)
            .tan() as f32;
        for stage in 0..STAGES {
            let k = 1.0 / BUTTERWORTH_Q[stage];
            let a1 = 1.0 / (1.0 + g * (g + k));
            self.high_a1[stage] = a1;
            self.high_a2[stage] = g * a1;
            self.high_a3[stage] = g * (g * a1);
            self.high_k[stage] = k;
        }
    }

    #[inline]
    fn low_pass(&mut self, channel: usize, input: f32) -> f32 {
        let mut value = input;
        for stage in 0..STAGES {
            let i = (channel * STAGES + stage) * 2;
            let ic1 = self.low_state[i];
            let ic2 = self.low_state[i + 1];
            let v3 = value - ic2;
            let v1 = self.low_a1[stage] * ic1 + self.low_a2[stage] * v3;
            let v2 = ic2 + self.low_a2[stage] * ic1 + self.low_a3[stage] * v3;
            self.low_state[i] = 2.0 * v1 - ic1;
            self.low_state[i + 1] = 2.0 * v2 - ic2;
            value = v2;
        }
        value
    }

    #[inline]
    fn high_pass(&mut self, channel: usize, input: f32) -> f32 {
        let mut value = input;
        for stage in 0..STAGES {
            let i = (channel * STAGES + stage) * 2;
            let ic1 = self.high_state[i];
            let ic2 = self.high_state[i + 1];
            let v3 = value - ic2;
            let v1 = self.high_a1[stage] * ic1 + self.high_a2[stage] * v3;
            let v2 = ic2 + self.high_a2[stage] * ic1 + self.high_a3[stage] * v3;
            self.high_state[i] = 2.0 * v1 - ic1;
            self.high_state[i + 1] = 2.0 * v2 - ic2;
            value -= self.high_k[stage] * v1 + v2;
        }
        value
    }
}

#[inline]
fn glide_hz(current: f32, target: f32) -> f32 {
    let from = current.max(MIN_HZ).ln();
    let to = target.max(MIN_HZ).ln();
    (from + (to - from) * GLIDE_RATE).exp()
}

#[inline]
fn one_pole(hz: f32, sample_rate: i32) -> f32 {
    if sample_rate <= 0 {
        0.0
    } else {
        (1.0 - (-2.0 * PI * hz as f64 / sample_rate as f64).exp()) as f32
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn parked_transition_filter_is_bit_exact_bypass() {
        let mut engine = TransitionFilterEngine::new();
        engine.configure(48_000, 2);
        let orig = vec![0.123_f32, -0.456, 0.789, -0.101];
        let mut buf = orig.clone();
        let (wrote, filtering, echoing) = engine.process_float(&mut buf, 2);
        assert!(!wrote && !filtering && !echoing);
        assert_eq!(buf, orig);
    }

    #[test]
    fn echo_repeats_and_decays_after_dry_cuts_out() {
        let mut engine = TransitionFilterEngine::new();
        engine.configure(48_000, 1);
        let delay_sec = 0.1_f32;
        let delay_frames = 4_800usize;
        engine.sync_echo(true, delay_sec, 1.0, 1.0, 1, Some(vec![0.0_f32; delay_frames]));

        // Feed a burst for 4800 frames
        let mut burst: Vec<f32> = (0..delay_frames)
            .map(|i| (2.0 * std::f32::consts::PI * 1000.0 * i as f32 / 48_000.0).sin() * 0.5)
            .collect();
        engine.process_float(&mut burst, delay_frames);

        // Cut dry and send to 0; echo should ring out and decay across subsequent blocks
        engine.sync_echo(true, delay_sec, 0.0, 0.0, 1, None);
        let mut tail1 = vec![0.0_f32; delay_frames];
        engine.process_float(&mut tail1, delay_frames);
        let mut tail2 = vec![0.0_f32; delay_frames];
        engine.process_float(&mut tail2, delay_frames);

        let rms1 = (tail1.iter().map(|s| s * s).sum::<f32>() / delay_frames as f32).sqrt();
        let rms2 = (tail2.iter().map(|s| s * s).sum::<f32>() / delay_frames as f32).sqrt();
        assert!(rms1 > 0.05, "expected audible first echo repeat, got {rms1}");
        assert!(rms2 < rms1 * 0.6, "expected echo to decay: rms1={rms1}, rms2={rms2}");
    }

    #[test]
    fn pcm16_echo_produces_wet_tail() {
        let mut engine = TransitionFilterEngine::new();
        engine.configure(48_000, 1);
        let delay_sec = 0.1_f32;
        let delay_frames = 4_800usize;
        engine.sync_echo(true, delay_sec, 1.0, 1.0, 1, Some(vec![0.0_f32; delay_frames]));

        let mut input = Vec::with_capacity(delay_frames * 2);
        for i in 0..delay_frames {
            let s = (2.0 * std::f32::consts::PI * 1000.0 * i as f32 / 48_000.0).sin() * 0.5;
            input.extend_from_slice(&clamp_16_from_float(s).to_ne_bytes());
        }
        let mut out_burst = vec![0u8; delay_frames * 2];
        engine.process_pcm16(&input, &mut out_burst, delay_frames);

        // Dry cut + send 0 with filters parked: PCM16 must still emit the decaying echo tail.
        engine.sync_echo(true, delay_sec, 0.0, 0.0, 1, None);
        let silence = vec![0u8; delay_frames * 2];
        let mut tail1 = vec![0u8; delay_frames * 2];
        engine.process_pcm16(&silence, &mut tail1, delay_frames);
        let mut tail2 = vec![0u8; delay_frames * 2];
        engine.process_pcm16(&silence, &mut tail2, delay_frames);

        let rms = |bytes: &[u8]| -> f32 {
            let sum_sq: f32 = bytes
                .as_chunks::<2>()
                .0
                .iter()
                .map(|c| {
                    let s = i16::from_ne_bytes([c[0], c[1]]) as f32 * INV_16;
                    s * s
                })
                .sum();
            (sum_sq / delay_frames as f32).sqrt()
        };
        let rms1 = rms(&tail1);
        let rms2 = rms(&tail2);
        assert!(rms1 > 0.05, "expected audible PCM16 echo repeat, got {rms1}");
        assert!(rms2 < rms1 * 0.6, "expected PCM16 echo to decay: rms1={rms1}, rms2={rms2}");
    }
}
