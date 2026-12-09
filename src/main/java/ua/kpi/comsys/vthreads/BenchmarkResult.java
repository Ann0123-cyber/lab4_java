package ua.kpi.comsys.vthreads;

/**
 * Metrics collected for one concurrency approach during the execution phase of the benchmark.
 *
 * @param approach             display name of the approach
 * @param requests             number of measured requests
 * @param totalMs              wall-clock duration of the execution phase
 * @param latency              client-side latency percentiles
 * @param peakPlatformThreads  peak number of live platform threads
 * @param heapBeforeMb         used heap right before the execution phase
 * @param heapAfterMb          used heap right after the execution phase
 * @param peakHeapMb           maximum used heap observed by the sampler
 * @param approved             number of approved requests
 * @param rejected             number of requests rejected because of a low score
 * @param blacklisted          number of requests rejected because of a blacklist stop factor
 * @param conservative         number of conservative rejections caused by agency failures or timeouts
 */
public record BenchmarkResult(String approach, int requests, long totalMs, LatencyStats latency,
                              int peakPlatformThreads, long heapBeforeMb, long heapAfterMb, long peakHeapMb,
                              long approved, long rejected, long blacklisted, long conservative) {

    private static final double MILLIS_PER_SECOND = 1_000.0;

    /**
     * Returns the number of requests processed per second.
     *
     * @return throughput in operations per second
     */
    public double throughput() {
        return requests / (Math.max(totalMs, 1) / MILLIS_PER_SECOND);
    }
}
