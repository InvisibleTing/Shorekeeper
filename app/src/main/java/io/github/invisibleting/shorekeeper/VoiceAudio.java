package io.github.invisibleting.shorekeeper;

import java.util.Arrays;

/** Arreglos al sonido de las voces sin internet: quita el silencio de los bordes y acelera sin cambiar el tono. */
public final class VoiceAudio {
    private VoiceAudio() { }

    /** Quita el silencio del principio y del final. Si todo es silencio, devuelve un arreglo vacío. */
    public static float[] trim(float[] x, int rate) {
        int n = Math.max(1, rate / 100);                 // tramas de 10 ms
        int frames = x.length / n;
        if (frames < 3) return x;
        double[] e = new double[frames];
        double max = 0;
        for (int i = 0; i < frames; i++) {
            double s = 0;
            for (int j = i * n; j < (i + 1) * n; j++) s += x[j] * (double) x[j];
            e[i] = Math.sqrt(s / n);
            max = Math.max(max, e[i]);
        }
        if (max < 0.004) return new float[0];
        double limit = Math.max(0.0015, max * 0.012);
        int a = 0, b = frames - 1;
        while (a < b && e[a] < limit) a++;
        while (b > a && e[b] < limit) b--;
        int from = Math.max(0, (a - 4) * n);             // margen para no comerse consonantes suaves
        int to = Math.min(x.length, (b + 1 + 8) * n);
        float[] out = Arrays.copyOfRange(x, from, to);
        int fade = Math.min(rate / 200, out.length / 2);
        for (int i = 0; i < fade; i++) {
            float g = i / (float) fade;
            out[i] *= g;
            out[out.length - 1 - i] *= g;
        }
        return out;
    }

    /** Cambia la velocidad sin cambiar el tono (WSOLA). speed: 1.5 = un 50 % más rápido. */
    public static float[] stretch(float[] x, int rate, float speed) {
        if (Math.abs(speed - 1f) < 0.01f) return x;
        int hop = Math.max(8, rate * 14 / 1000);         // 14 ms de salto, ventana de 28 ms
        int size = hop * 2;
        int seek = rate * 9 / 1000;
        if (x.length < size * 2 + seek) return x;
        float[] win = new float[size];
        for (int i = 0; i < size; i++) win[i] = (float) (0.5 - 0.5 * Math.cos(2 * Math.PI * i / size));
        int outLen = (int) (x.length / speed);
        float[] out = new float[outLen + size];
        for (int i = 0; i < size; i++) out[i] += x[i] * (i < hop ? 1f : win[i]);
        int prev = 0;
        for (int k = 1; k * hop < outLen; k++) {
            int target = prev + hop;                      // continuación natural del trozo anterior
            int center = Math.round(k * hop * speed);
            int last = x.length - size;
            if (target > last) target = last;
            int lo = Math.max(0, Math.min(center - seek, last));
            int hi = Math.max(lo, Math.min(center + seek, last));
            int best = search(x, target, lo, hi, 6, 3, size);
            best = search(x, target, Math.max(lo, best - 6), Math.min(hi, best + 6), 1, 2, size);
            int o = k * hop;
            for (int i = 0; i < size && o + i < out.length; i++) out[o + i] += x[best + i] * win[i];
            prev = best;
        }
        return Arrays.copyOf(out, outLen);
    }

    /** Posición entre lo y hi que mejor encaja con el trozo que empieza en target. */
    private static int search(float[] x, int target, int lo, int hi, int step, int skip, int size) {
        int best = lo;
        double score = -Double.MAX_VALUE;
        for (int p = lo; p <= hi; p += step) {
            double c = 0, e = 1e-9;
            for (int i = 0; i < size; i += skip) {
                c += x[target + i] * (double) x[p + i];
                e += x[p + i] * (double) x[p + i];
            }
            double s = c / Math.sqrt(e);
            if (s > score) { score = s; best = p; }
        }
        return best;
    }
}
