package io.github.gaiyinhuosite.bloom;

import java.util.Random;

/**
 * Discrete Zipf sampler. Rank {@code 0} is the heaviest item and rank {@code domain - 1} is the
 * lightest. {@code P(rank) ∝ 1 / (rank + 1)^skew}.
 */
final class ZipfSampler {

    private final double[] cumulative;

    ZipfSampler(int domain, double skew) {
        if (domain < 1) {
            throw new IllegalArgumentException("domain must be >= 1");
        }
        if (!(skew > 0.0d) || Double.isInfinite(skew)) {
            throw new IllegalArgumentException("skew must be finite and > 0");
        }
        double[] weight = new double[domain];
        double sum = 0.0d;
        for (int rank = 0; rank < domain; rank++) {
            double value = 1.0d / Math.pow(rank + 1.0d, skew);
            weight[rank] = value;
            sum += value;
        }
        cumulative = new double[domain];
        double running = 0.0d;
        for (int rank = 0; rank < domain; rank++) {
            running += weight[rank] / sum;
            cumulative[rank] = running;
        }
        cumulative[domain - 1] = 1.0d;
    }

    int sample(Random random) {
        double draw = random.nextDouble();
        int low = 0;
        int high = cumulative.length - 1;
        while (low < high) {
            int mid = (low + high) >>> 1;
            if (draw <= cumulative[mid]) {
                high = mid;
            } else {
                low = mid + 1;
            }
        }
        return low;
    }
}
