package su.solitude.moderation;

import java.util.Arrays;

/** Per-speaker analysis of mono 16 kHz PCM. Only the last 64 ms of audio and four seconds of features are kept. */
final class MusicDetector {
    private static final int SIZE = 1024;
    private static final int HOP = SIZE / 2;
    private static final int HISTORY = 128;
    private static final int FIRST = 5, LAST = 224; // approximately 80–3500 Hz
    private static final double[] WINDOW = new double[SIZE];
    private static final double[] COS = new double[HOP], SIN = new double[HOP];

    static {
        for (int i = 0; i < SIZE; i++) WINDOW[i] = 0.5 - 0.5 * Math.cos(2 * Math.PI * i / SIZE);
        for (int i = 0; i < HOP; i++) {
            COS[i] = Math.cos(2 * Math.PI * i / SIZE);
            SIN[i] = -Math.sin(2 * Math.PI * i / SIZE);
        }
    }

    private final short[] buffer = new short[SIZE];
    private final double[] real = new double[SIZE], imaginary = new double[SIZE];
    private final double[] previous = new double[LAST + 2];
    private final double[] frequencies = new double[LAST + 2];
    private int[] ages = new int[LAST + 2], nextAges = new int[LAST + 2];
    private final int[] pitches = new int[HISTORY], tones = new int[HISTORY];
    private final double[] onsets = new double[HISTORY];
    private int filled, cursor, count;
    private boolean previousMatch;

    boolean accept(short[] mono) {
        boolean detected = false;
        for (short sample : mono) {
            buffer[filled++] = sample;
            if (filled < SIZE) continue;
            analyze();
            System.arraycopy(buffer, HOP, buffer, 0, HOP);
            filled = HOP;
            cursor = (cursor + 1) % HISTORY;
            count = Math.min(HISTORY, count + 1);
            if (count == HISTORY && cursor % 16 == 0) {
                boolean match = music();
                detected |= previousMatch && match;
                previousMatch = match;
            }
        }
        return detected;
    }

    private void analyze() {
        spectrum();
        double energy = 0, rise = 0;
        for (int i = FIRST - 1; i <= LAST + 1; i++) {
            double magnitude = Math.sqrt(real[i] * real[i] + imaginary[i] * imaginary[i]);
            real[i] = magnitude;
            energy += magnitude * magnitude;
            rise += Math.max(0, magnitude - previous[i]);
            previous[i] = magnitude;
        }
        // A stable pitch must persist across several overlapping spectra. Sliding speech formants rarely do.
        Arrays.fill(nextAges, 0);
        boolean audible = energy > 48.0 * 48 * SIZE * SIZE * 3 / 16;
        double minimum = Math.sqrt(energy * 0.012);
        int stable = 0, pitch = 0;
        double strongest = 0;
        for (int i = FIRST; audible && i <= LAST; i++) {
            double peak = real[i];
            if (peak < minimum || peak <= real[i - 1] || peak <= real[i + 1]) continue;
            double bin = i + 0.5 * (real[i + 1] - real[i - 1]) / (2 * peak - real[i - 1] - real[i + 1]);
            int age = 1;
            for (int j = i - 1; j <= i + 1; j++) {
                if (Math.abs(frequencies[j] - bin) <= Math.max(0.35, bin * 0.012)) age = Math.max(age, ages[j] + 1);
            }
            nextAges[i] = age;
            frequencies[i] = bin;
            if (age < 4) continue;
            stable++;
            if (peak > strongest) {
                strongest = peak;
                pitch = (int) Math.round(69 + 12 * Math.log(bin * 16000 / SIZE / 440) / Math.log(2));
            }
        }
        int[] scratch = ages;
        ages = nextAges;
        nextAges = scratch;
        tones[cursor] = audible ? stable : -1;
        pitches[cursor] = pitch;
        onsets[cursor] = audible ? rise : 0;
    }

    private boolean music() {
        int audible = 0, stable = 0, chords = 0, distinct = 0, longest = 0;
        int[] notes = new int[128];
        double mean = 0;
        for (int i = 0; i < HISTORY; i++) {
            mean += onsets[i];
            if (tones[i] >= 0) audible++;
            if (tones[i] < 1) continue;
            stable++;
            if (tones[i] >= 2) chords++;
            int hits = ++notes[pitches[i]];
            if (hits == 3) distinct++;
            longest = Math.max(longest, hits);
        }
        if (audible < 90 || distinct < 3 || longest > stable * 0.88) return false;
        if (stable >= 75 || stable >= 52 && chords >= 22) return true;
        if (stable < 25) return false;

        // For less tonal music require a repeating beat, not merely a series of loud packets.
        mean /= HISTORY;
        for (int lag = 9; lag <= 31; lag++) {
            double cross = 0, left = 0, right = 0;
            for (int i = lag; i < HISTORY; i++) {
                double a = onsets[(cursor + i) % HISTORY] - mean;
                double b = onsets[(cursor + i - lag) % HISTORY] - mean;
                cross += a * b;
                left += a * a;
                right += b * b;
            }
            if (cross > 0.42 * Math.sqrt(left * right)) return true;
        }
        return false;
    }

    private void spectrum() {
        Arrays.fill(imaginary, 0);
        for (int i = 0; i < SIZE; i++) {
            int reversed = Integer.reverse(i) >>> (32 - Integer.numberOfTrailingZeros(SIZE));
            real[reversed] = buffer[i] * WINDOW[i];
        }
        for (int half = 1; half < SIZE; half *= 2) {
            int step = HOP / half;
            for (int start = 0; start < SIZE; start += 2 * half) {
                for (int i = start, k = 0; i < start + half; i++, k += step) {
                    int j = i + half;
                    double r = COS[k] * real[j] - SIN[k] * imaginary[j];
                    double im = SIN[k] * real[j] + COS[k] * imaginary[j];
                    real[j] = real[i] - r;
                    imaginary[j] = imaginary[i] - im;
                    real[i] += r;
                    imaginary[i] += im;
                }
            }
        }
    }
}
