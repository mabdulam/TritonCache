package com.tritoncache.core;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.ReadWriteLock;
import java.util.concurrent.locks.ReentrantReadWriteLock;

/**
 * Thread-safe LRU Cache with TTL support.
 * Uses a LinkedHashMap for LRU ordering and periodic TTL cleanup.
 */
public class LRUCache {
    private static final Logger logger = LoggerFactory.getLogger(LRUCache.class);

    private final int maxSize;
    private final Map<String, CacheEntry> cache;
    private final ReadWriteLock lock = new ReentrantReadWriteLock();
    private final ScheduledExecutorService cleanupExecutor;

    // Statistics
    private long hits = 0;
    private long misses = 0;
    private long evictions = 0;
    private long expirations = 0;

    public LRUCache(int maxSize) {
        this.maxSize = maxSize;

        // LinkedHashMap with access-order (true) for LRU
        this.cache = new LinkedHashMap<String, CacheEntry>(maxSize, 0.75f, true) {
            @Override
            protected boolean removeEldestEntry(Map.Entry<String, CacheEntry> eldest) {
                boolean shouldRemove = size() > LRUCache.this.maxSize;
                if (shouldRemove) {
                    logger.debug("Evicting entry: {}", eldest.getKey());
                    evictions++;
                }
                return shouldRemove;
            }
        };

        // Start TTL cleanup thread
        this.cleanupExecutor = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "TTL-Cleanup");
            t.setDaemon(true);
            return t;
        });

        // Run cleanup every second
        cleanupExecutor.scheduleAtFixedRate(this::cleanupExpired, 1, 1, TimeUnit.SECONDS);

        logger.info("LRU Cache initialized with max size: {}", maxSize);
    }

    /**
     * Put a value in the cache with optional TTL.
     */
    public void put(String key, byte[] value, long ttlSeconds) {
        lock.writeLock().lock();
        try {
            long ttlMillis = ttlSeconds > 0 ? ttlSeconds * 1000 : 0;
            CacheEntry entry = new CacheEntry(key, value, ttlMillis);
            cache.put(key, entry);
            logger.debug("Put: key={}, size={}, ttl={}", key, value.length, ttlSeconds);
        } finally {
            lock.writeLock().unlock();
        }
    }

    /**
     * Get a value from the cache.
     */
    public byte[] get(String key) {
        lock.readLock().lock();
        try {
            CacheEntry entry = cache.get(key);
            if (entry == null) {
                misses++;
                logger.debug("Miss: key={}", key);
                return null;
            }

            if (entry.isExpired()) {
                logger.debug("Expired: key={}", key);
                // Remove expired entry
                lock.readLock().unlock();
                lock.writeLock().lock();
                try {
                    cache.remove(key);
                    expirations++;
                    misses++;
                    return null;
                } finally {
                    lock.readLock().lock();
                    lock.writeLock().unlock();
                }
            }

            hits++;
            logger.debug("Hit: key={}", key);
            return entry.getValue();
        } finally {
            lock.readLock().unlock();
        }
    }

    /**
     * Remove a value from the cache.
     */
    public boolean remove(String key) {
        lock.writeLock().lock();
        try {
            boolean removed = cache.remove(key) != null;
            if (removed) {
                logger.debug("Removed: key={}", key);
            }
            return removed;
        } finally {
            lock.writeLock().unlock();
        }
    }

    /**
     * Check if a key exists in the cache.
     */
    public boolean exists(String key) {
        lock.readLock().lock();
        try {
            CacheEntry entry = cache.get(key);
            if (entry == null) {
                return false;
            }
            return !entry.isExpired();
        } finally {
            lock.readLock().unlock();
        }
    }

    /**
     * Get the current size of the cache.
     */
    public int size() {
        lock.readLock().lock();
        try {
            return cache.size();
        } finally {
            lock.readLock().unlock();
        }
    }

    /**
     * Clear all entries from the cache.
     */
    public void clear() {
        lock.writeLock().lock();
        try {
            cache.clear();
            logger.info("Cache cleared");
        } finally {
            lock.writeLock().unlock();
        }
    }

    /**
     * Get cache statistics.
     */
    public CacheStats getStats() {
        lock.readLock().lock();
        try {
            return new CacheStats(
                cache.size(),
                maxSize,
                hits,
                misses,
                evictions,
                expirations,
                getHitRate()
            );
        } finally {
            lock.readLock().unlock();
        }
    }

    /**
     * Calculate hit rate.
     */
    private double getHitRate() {
        long total = hits + misses;
        return total == 0 ? 0.0 : (double) hits / total;
    }

    /**
     * Cleanup expired entries.
     */
    private void cleanupExpired() {
        lock.writeLock().lock();
        try {
            cache.entrySet().removeIf(entry -> {
                if (entry.getValue().isExpired()) {
                    logger.debug("Cleaning up expired entry: {}", entry.getKey());
                    expirations++;
                    return true;
                }
                return false;
            });
        } finally {
            lock.writeLock().unlock();
        }
    }

    /**
     * Shutdown the cache and cleanup resources.
     */
    public void shutdown() {
        cleanupExecutor.shutdown();
        try {
            if (!cleanupExecutor.awaitTermination(5, TimeUnit.SECONDS)) {
                cleanupExecutor.shutdownNow();
            }
        } catch (InterruptedException e) {
            cleanupExecutor.shutdownNow();
            Thread.currentThread().interrupt();
        }
        logger.info("Cache shutdown complete");
    }

    /**
     * Cache statistics holder.
     */
    public static class CacheStats {
        public final int currentSize;
        public final int maxSize;
        public final long hits;
        public final long misses;
        public final long evictions;
        public final long expirations;
        public final double hitRate;

        public CacheStats(int currentSize, int maxSize, long hits, long misses,
                         long evictions, long expirations, double hitRate) {
            this.currentSize = currentSize;
            this.maxSize = maxSize;
            this.hits = hits;
            this.misses = misses;
            this.evictions = evictions;
            this.expirations = expirations;
            this.hitRate = hitRate;
        }

        @Override
        public String toString() {
            return String.format(
                "CacheStats{size=%d/%d, hits=%d, misses=%d, evictions=%d, expirations=%d, hitRate=%.2f%%}",
                currentSize, maxSize, hits, misses, evictions, expirations, hitRate * 100
            );
        }
    }
}
