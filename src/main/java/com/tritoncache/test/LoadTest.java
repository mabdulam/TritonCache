package com.tritoncache.test;

import com.tritoncache.client.TritonCacheClient;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Load testing tool for TritonCache.
 */
public class LoadTest {
    private static final Logger logger = LoggerFactory.getLogger(LoadTest.class);

    public static void main(String[] args) throws Exception {
        String host = "localhost";
        int port = 8080;
        int operations = 10000;
        int threads = 10;

        // Parse arguments
        for (int i = 0; i < args.length; i++) {
            switch (args[i]) {
                case "--host" -> host = args[++i];
                case "--port" -> port = Integer.parseInt(args[++i]);
                case "--operations" -> operations = Integer.parseInt(args[++i]);
                case "--threads" -> threads = Integer.parseInt(args[++i]);
            }
        }

        logger.info("Starting load test...");
        logger.info("Host: {}:{}", host, port);
        logger.info("Operations: {}", operations);
        logger.info("Threads: {}", threads);

        // Create client
        TritonCacheClient client = TritonCacheClient.builder()
                .addServer(host, port)
                .build();

        // Run load test
        runLoadTest(client, operations, threads);

        client.close();
    }

    private static void runLoadTest(TritonCacheClient client, int totalOps, int threadCount) throws Exception {
        ExecutorService executor = Executors.newFixedThreadPool(threadCount);
        int opsPerThread = totalOps / threadCount;

        AtomicLong successCount = new AtomicLong(0);
        AtomicLong errorCount = new AtomicLong(0);
        List<Long> latencies = new CopyOnWriteArrayList<>();

        long startTime = System.currentTimeMillis();

        // Submit tasks
        List<Future<?>> futures = new ArrayList<>();
        for (int i = 0; i < threadCount; i++) {
            final int threadId = i;
            futures.add(executor.submit(() -> {
                for (int j = 0; j < opsPerThread; j++) {
                    String key = "key_" + threadId + "_" + j;
                    String value = "value_" + threadId + "_" + j;

                    long opStart = System.nanoTime();
                    try {
                        // PUT
                        client.put(key, value);

                        // GET
                        String retrieved = client.get(key);
                        if (retrieved == null || !retrieved.equals(value)) {
                            errorCount.incrementAndGet();
                        } else {
                            successCount.incrementAndGet();
                        }

                        long latency = (System.nanoTime() - opStart) / 1_000_000; // ms
                        latencies.add(latency);

                    } catch (Exception e) {
                        errorCount.incrementAndGet();
                        logger.error("Operation failed", e);
                    }
                }
            }));
        }

        // Wait for completion
        for (Future<?> future : futures) {
            future.get();
        }

        long endTime = System.currentTimeMillis();
        executor.shutdown();

        // Calculate statistics
        long duration = endTime - startTime;
        double throughput = (double) totalOps / (duration / 1000.0);

        List<Long> sortedLatencies = new ArrayList<>(latencies);
        sortedLatencies.sort(Long::compareTo);

        long p50 = sortedLatencies.get(sortedLatencies.size() / 2);
        long p95 = sortedLatencies.get((int) (sortedLatencies.size() * 0.95));
        long p99 = sortedLatencies.get((int) (sortedLatencies.size() * 0.99));

        // Print results
        System.out.println("\n=== Load Test Results ===\n");
        System.out.println("Total Operations:    " + totalOps);
        System.out.println("Successful:          " + successCount.get());
        System.out.println("Errors:              " + errorCount.get());
        System.out.println("Duration:            " + duration + " ms");
        System.out.println("Throughput:          " + String.format("%.2f", throughput) + " ops/sec");
        System.out.println("\n=== Latency Statistics ===\n");
        System.out.println("P50 Latency:         " + p50 + " ms");
        System.out.println("P95 Latency:         " + p95 + " ms");
        System.out.println("P99 Latency:         " + p99 + " ms");
        System.out.println("Error Rate:          " + String.format("%.2f", (double) errorCount.get() / totalOps * 100) + "%");
    }
}
