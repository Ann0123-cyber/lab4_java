package ua.kpi.comsys.vthreads;

import java.util.Arrays;
import java.util.concurrent.TimeUnit;

/**
 * Latency percentiles of a benchmark run, in milliseconds.
 *
 * @param p50Ms median latency
 * @param p95Ms 95th percentile latency
 * @param p99Ms 99th percentile latency
 */
public record LatencyStats(long p50Ms, long p95Ms, long p99Ms) {

    private static final int P50 = 50;
    private static final int P95 = 95;
    private static final int P99 = 99;
    private static final int PERCENT = 100;

    /**
     * Computes the percentiles of the given latencies.
     *
     * @param latenciesNanos latencies in nanoseconds; the array is not modified
     * @return the percentiles converted to milliseconds
     * @throws IllegalArgumentException if the array is empty
     */
    public static LatencyStats fromNanos(long[] latenciesNanos) {
        if (latenciesNanos.length == 0) {
            throw new IllegalArgumentException("latencies cannot be empty");
        }
        long[] sorted = latenciesNanos.clone();
        Arrays.sort(sorted);
        return new LatencyStats(
                TimeUnit.NANOSECONDS.toMillis(percentile(sorted, P50)),
                TimeUnit.NANOSECONDS.toMillis(percentile(sorted, P95)),
                TimeUnit.NANOSECONDS.toMillis(percentile(sorted, P99)));
    }

    /**
     * Returns the percentile of a sorted array using the nearest-rank method:
     * the element at index {@code ceil(p / 100 * n) - 1}.
     *
     * @param sorted     values sorted in ascending order, not empty
     * @param percentile percentile in the range 1-100
     * @return the percentile value
     */
    public static long percentile(long[] sorted, int percentile) {
        if (percentile < 1 || percentile > PERCENT) {
            throw new IllegalArgumentException("percentile must be between 1 and 100");
        }
        long rank = ((long) percentile * sorted.length + PERCENT - 1) / PERCENT;
        return sorted[(int) rank - 1];
    }
}
