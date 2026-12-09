package ua.kpi.comsys.vthreads;

import java.lang.management.ManagementFactory;
import java.lang.management.ThreadMXBean;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.LongAdder;

/**
 * Load benchmark that compares the three scoring engines under the same concurrent load.
 *
 * <p>Options: {@code --requests=N} (default 10000), {@code --warmup=N} (default 1000),
 * {@code --pool-size=N} (default 200) and {@code --only=threadpool|cf|virtual}.
 */
public final class PerformanceBenchmarkMain {

    private static final int DEFAULT_REQUESTS = 10_000;
    private static final int DEFAULT_WARMUP = 1_000;
    private static final long GC_PAUSE_MS = 500;
    private static final long HEAP_SAMPLE_INTERVAL_MS = 50;
    private static final long BYTES_PER_MB = 1024 * 1024;
    private static final long TAX_ID_BOUND = 10_000_000_000L;
    private static final String TAX_ID_FORMAT = "%010d";
    private static final int AMOUNT_SCALE = 2;
    private static final int MIN_REQUESTS = 1;
    private static final int MIN_WARMUP = 0;
    private static final int MIN_POOL_SIZE = 1;
    private static final long MIN_AMOUNT_CENTS = CreditRequestValidator.MIN_AMOUNT.movePointRight(AMOUNT_SCALE)
            .longValueExact();
    private static final long MAX_AMOUNT_CENTS = CreditRequestValidator.MAX_AMOUNT.movePointRight(AMOUNT_SCALE)
            .longValueExact();

    private static final String THREAD_POOL = "threadpool";
    private static final String COMPLETABLE_FUTURE = "cf";
    private static final String VIRTUAL_THREADS = "virtual";
    private static final List<String> APPROACHES = List.of(THREAD_POOL, COMPLETABLE_FUTURE, VIRTUAL_THREADS);

    private static final String OPT_REQUESTS = "--requests";
    private static final String OPT_WARMUP = "--warmup";
    private static final String OPT_POOL_SIZE = "--pool-size";
    private static final String OPT_ONLY = "--only";
    private static final String USAGE = "Usage: PerformanceBenchmarkMain [--requests=N] [--warmup=N] "
            + "[--pool-size=N] [--only=threadpool|cf|virtual]";

    private static final String ROW_FORMAT =
            "%-24s | %9s | %8s | %5s | %5s | %5s | %12s | %11s | %10s | %13s | %8s | %8s | %11s | %12s%n";

    private static final ThreadMXBean THREADS = ManagementFactory.getThreadMXBean();

    /** Number of blacklisted responses produced by the agencies during the current phase. */
    private static final LongAdder BLACKLISTED_RESPONSES = new LongAdder();

    private PerformanceBenchmarkMain() {
    }

    /**
     * Runs the benchmark.
     *
     * @param args command-line options, see the class description
     */
    public static void main(String[] args) {
        Map<String, String> options;
        int requests;
        int warmup;
        int poolSize;
        List<String> approaches;
        try {
            options = parseOptions(args);
            requests = intAtLeast(options, OPT_REQUESTS, DEFAULT_REQUESTS, MIN_REQUESTS);
            warmup = intAtLeast(options, OPT_WARMUP, DEFAULT_WARMUP, MIN_WARMUP);
            poolSize = intAtLeast(options, OPT_POOL_SIZE,
                    ThreadPoolScoringEngine.DEFAULT_POOL_SIZE, MIN_POOL_SIZE);
            approaches = selectApproaches(options.get(OPT_ONLY));
        } catch (IllegalArgumentException e) {
            System.err.println("Error: " + e.getMessage());
            System.err.println(USAGE);
            System.exit(1);
            return;
        }

        printEnvironment(requests, warmup, poolSize);
        List<BenchmarkResult> results = new ArrayList<>();
        for (String approach : approaches) {
            System.out.printf("Running %s...%n", displayName(approach, poolSize));
            results.add(runApproach(approach, poolSize, requests, warmup));
        }
        printResults(results);
    }

    private static Map<String, String> parseOptions(String[] args) {
        Map<String, String> options = new LinkedHashMap<>();
        for (String arg : args) {
            int separator = arg.indexOf('=');
            if (separator < 0) {
                throw new IllegalArgumentException("option must have the form --name=value: " + arg);
            }
            String name = arg.substring(0, separator);
            if (!List.of(OPT_REQUESTS, OPT_WARMUP, OPT_POOL_SIZE, OPT_ONLY).contains(name)) {
                throw new IllegalArgumentException("unknown option: " + name);
            }
            options.put(name, arg.substring(separator + 1));
        }
        return options;
    }

    private static int intAtLeast(Map<String, String> options, String name, int defaultValue, int minimum) {
        String value = options.get(name);
        if (value == null) {
            return defaultValue;
        }
        try {
            int parsed = Integer.parseInt(value);
            if (parsed < minimum) {
                throw new IllegalArgumentException(name + " must be at least " + minimum + ": " + value);
            }
            return parsed;
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException(name + " must be an integer: " + value, e);
        }
    }

    private static List<String> selectApproaches(String only) {
        if (only == null) {
            return APPROACHES;
        }
        String approach = only.toLowerCase(Locale.ROOT);
        if (!APPROACHES.contains(approach)) {
            throw new IllegalArgumentException("--only must be one of " + APPROACHES + ": " + only);
        }
        return List.of(approach);
    }

    private static FinancialScoringEngine createEngine(String approach, int poolSize) {
        List<CreditAgency> agencies = SimulatedCreditAgency.defaultAgencies().stream()
                .map(PerformanceBenchmarkMain::countingBlacklist)
                .toList();
        return switch (approach) {
            case THREAD_POOL -> new ThreadPoolScoringEngine(agencies, poolSize);
            case COMPLETABLE_FUTURE -> new CompletableFutureScoringEngine(agencies, poolSize);
            case VIRTUAL_THREADS -> new VirtualThreadScoringEngine(agencies);
            default -> throw new IllegalArgumentException("unknown approach: " + approach);
        };
    }

    private static String displayName(String approach, int poolSize) {
        return switch (approach) {
            case THREAD_POOL -> "ThreadPool (" + poolSize + ")";
            case COMPLETABLE_FUTURE -> "CompletableFuture (" + poolSize + ")";
            case VIRTUAL_THREADS -> "VirtualThreads";
            default -> throw new IllegalArgumentException("unknown approach: " + approach);
        };
    }

    /**
     * Wraps an agency so that blacklisted responses can be told apart from conservative rejections.
     * The split is approximate: a blacklisted response in a request that was also rejected
     * conservatively is counted as a blacklist rejection.
     */
    private static CreditAgency countingBlacklist(CreditAgency delegate) {
        return new CreditAgency() {
            @Override
            public String name() {
                return delegate.name();
            }

            @Override
            public RiskScore assess(CreditRequest request) {
                RiskScore score = delegate.assess(request);
                if (score.isBlacklisted()) {
                    BLACKLISTED_RESPONSES.increment();
                }
                return score;
            }
        };
    }

    private static BenchmarkResult runApproach(String approach, int poolSize, int requests, int warmup) {
        FinancialScoringEngine engine = createEngine(approach, poolSize);
        try {
            collectGarbage();
            THREADS.resetPeakThreadCount();
            if (warmup > 0) {
                runLoad(engine, generateRequests(warmup), new ScoringVerdict[warmup]);
            }

            List<CreditRequest> workload = generateRequests(requests);
            collectGarbage();
            THREADS.resetPeakThreadCount();
            BLACKLISTED_RESPONSES.reset();
            long heapBeforeMb = usedHeapMb();
            AtomicLong peakHeapMb = new AtomicLong(heapBeforeMb);
            AtomicBoolean sampling = new AtomicBoolean(true);
            Thread sampler = startHeapSampler(peakHeapMb, sampling);

            ScoringVerdict[] verdicts = new ScoringVerdict[requests];
            long start = System.nanoTime();
            long[] latencies = runLoad(engine, workload, verdicts);
            long totalMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start);

            sampling.set(false);
            sampler.join();
            int peakThreads = THREADS.getPeakThreadCount();
            long heapAfterMb = usedHeapMb();
            peakHeapMb.accumulateAndGet(heapAfterMb, Math::max);

            long approved = 0;
            long rejected = 0;
            long zeroScore = 0;
            for (ScoringVerdict verdict : verdicts) {
                if (verdict.approved()) {
                    approved++;
                } else if (verdict.finalScore() == ScoringPolicy.REJECTED_SCORE) {
                    zeroScore++;
                } else {
                    rejected++;
                }
            }
            long blacklisted = Math.min(BLACKLISTED_RESPONSES.sum(), zeroScore);
            return new BenchmarkResult(displayName(approach, poolSize), requests, totalMs,
                    LatencyStats.fromNanos(latencies), peakThreads, heapBeforeMb, heapAfterMb, peakHeapMb.get(),
                    approved, rejected, blacklisted, zeroScore - blacklisted);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Benchmark was interrupted", e);
        } finally {
            if (engine instanceof AutoCloseable closeable) {
                closeQuietly(closeable);
            }
        }
    }

    /**
     * Submits all requests at once from a shared virtual-thread client and waits for every verdict.
     *
     * @return client-side latency of each request in nanoseconds
     */
    private static long[] runLoad(FinancialScoringEngine engine, List<CreditRequest> workload,
                                  ScoringVerdict[] verdicts) throws InterruptedException {
        long[] latencies = new long[workload.size()];
        List<Future<?>> tasks = new ArrayList<>(workload.size());
        try (ExecutorService clients = Executors.newVirtualThreadPerTaskExecutor()) {
            for (int i = 0; i < workload.size(); i++) {
                int index = i;
                tasks.add(clients.submit(() -> {
                    long start = System.nanoTime();
                    verdicts[index] = engine.evaluateRequest(workload.get(index));
                    latencies[index] = System.nanoTime() - start;
                }));
            }
        }
        for (Future<?> task : tasks) {
            try {
                task.get();
            } catch (ExecutionException e) {
                throw new IllegalStateException("Request failed during the benchmark", e.getCause());
            }
        }
        return latencies;
    }

    private static List<CreditRequest> generateRequests(int count) {
        ThreadLocalRandom random = ThreadLocalRandom.current();
        List<CreditRequest> requests = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            String taxId = String.format(Locale.ROOT, TAX_ID_FORMAT, random.nextLong(TAX_ID_BOUND));
            long amountCents = random.nextLong(MIN_AMOUNT_CENTS, MAX_AMOUNT_CENTS + 1);
            BigDecimal amount = BigDecimal.valueOf(amountCents, AMOUNT_SCALE);
            int term = random.nextInt(CreditRequestValidator.MIN_TERM_MONTHS,
                    CreditRequestValidator.MAX_TERM_MONTHS + 1);
            requests.add(new CreditRequest(taxId, amount, term));
        }
        return requests;
    }

    private static Thread startHeapSampler(AtomicLong peakHeapMb, AtomicBoolean sampling) {
        return Thread.ofPlatform().daemon().name("heap-sampler").start(() -> {
            while (sampling.get()) {
                peakHeapMb.accumulateAndGet(usedHeapMb(), Math::max);
                try {
                    Thread.sleep(HEAP_SAMPLE_INTERVAL_MS);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    return;
                }
            }
        });
    }

    private static long usedHeapMb() {
        Runtime runtime = Runtime.getRuntime();
        return (runtime.totalMemory() - runtime.freeMemory()) / BYTES_PER_MB;
    }

    private static void collectGarbage() throws InterruptedException {
        System.gc();
        Thread.sleep(GC_PAUSE_MS);
    }

    private static void closeQuietly(AutoCloseable closeable) {
        try {
            closeable.close();
        } catch (Exception e) {
            System.err.println("Failed to close engine: " + e);
        }
    }

    private static void printEnvironment(int requests, int warmup, int poolSize) {
        Runtime runtime = Runtime.getRuntime();
        System.out.printf("Java %s (%s), %s %s, %d logical CPUs, max heap %d MB%n",
                System.getProperty("java.version"), System.getProperty("java.vm.name"),
                System.getProperty("os.name"), System.getProperty("os.arch"),
                runtime.availableProcessors(), runtime.maxMemory() / BYTES_PER_MB);
        System.out.printf("Requests: %d, warm-up: %d, platform pool size: %d%n%n", requests, warmup, poolSize);
    }

    private static void printResults(List<BenchmarkResult> results) {
        System.out.println();
        System.out.printf(ROW_FORMAT, "Approach", "Total, ms", "ops/sec", "p50", "p95", "p99", "Peak threads",
                "Heap before", "Heap, MB", "Peak heap, MB", "Approved", "Rejected", "Blacklisted", "Conservative");
        for (BenchmarkResult result : results) {
            LatencyStats latency = result.latency();
            System.out.printf(ROW_FORMAT, result.approach(), result.totalMs(),
                    String.format(Locale.ROOT, "%.2f", result.throughput()),
                    latency.p50Ms(), latency.p95Ms(), latency.p99Ms(), result.peakPlatformThreads(),
                    result.heapBeforeMb(), result.heapAfterMb(), result.peakHeapMb(),
                    result.approved(), result.rejected(), result.blacklisted(), result.conservative());
        }
        System.out.println();
        System.out.println("Latencies are client-side, in milliseconds. Peak threads counts live platform threads,"
                + " including the shared client carriers, the heap sampler and JVM service threads.");
    }
}
