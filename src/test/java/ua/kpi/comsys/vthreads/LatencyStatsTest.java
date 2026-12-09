package ua.kpi.comsys.vthreads;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.concurrent.TimeUnit;
import java.util.stream.LongStream;
import org.junit.jupiter.api.Test;

class LatencyStatsTest {

    @Test
    void computesNearestRankPercentilesOfOneToHundred() {
        long[] sorted = LongStream.rangeClosed(1, 100).toArray();

        assertEquals(50, LatencyStats.percentile(sorted, 50));
        assertEquals(95, LatencyStats.percentile(sorted, 95));
        assertEquals(99, LatencyStats.percentile(sorted, 99));
        assertEquals(100, LatencyStats.percentile(sorted, 100));
        assertEquals(1, LatencyStats.percentile(sorted, 1));
    }

    @Test
    void roundsRankUpForSmallSamples() {
        long[] sorted = {10, 20, 30, 40, 50, 60, 70, 80, 90, 100};

        assertEquals(50, LatencyStats.percentile(sorted, 50));
        assertEquals(100, LatencyStats.percentile(sorted, 95));
        assertEquals(100, LatencyStats.percentile(sorted, 99));
        assertEquals(10, LatencyStats.percentile(new long[] {10}, 99));
    }

    @Test
    void sortsCopyOfNanosAndConvertsToMillis() {
        long[] nanos = LongStream.rangeClosed(1, 100)
                .map(ms -> TimeUnit.MILLISECONDS.toNanos(101 - ms))
                .toArray();
        long[] original = nanos.clone();

        LatencyStats stats = LatencyStats.fromNanos(nanos);

        assertEquals(new LatencyStats(50, 95, 99), stats);
        assertArrayEquals(original, nanos);
    }

    @Test
    void rejectsEmptySampleAndInvalidPercentile() {
        assertThrows(IllegalArgumentException.class, () -> LatencyStats.fromNanos(new long[0]));
        assertThrows(IllegalArgumentException.class, () -> LatencyStats.percentile(new long[] {1}, 0));
        assertThrows(IllegalArgumentException.class, () -> LatencyStats.percentile(new long[] {1}, 101));
    }

    @Test
    void computesThroughput() {
        BenchmarkResult result = new BenchmarkResult("test", 10_000, 2_000, new LatencyStats(1, 2, 3),
                10, 5, 20, 30, 1, 2, 3, 4);

        assertEquals(5_000.0, result.throughput(), 1e-9);
    }
}
