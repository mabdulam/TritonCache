package com.tritoncache;

import com.tritoncache.core.LRUCache;
import org.junit.jupiter.api.*;
import static org.assertj.core.api.Assertions.*;

/**
 * Unit tests for LRU Cache.
 */
public class LRUCacheTest {

    private LRUCache cache;

    @BeforeEach
    void setUp() {
        cache = new LRUCache(3); // Small cache for testing
    }

    @AfterEach
    void tearDown() {
        cache.shutdown();
    }

    @Test
    @DisplayName("Put and get value")
    void testPutAndGet() {
        cache.put("key1", "value1".getBytes(), 0);
        byte[] value = cache.get("key1");

        assertThat(value).isNotNull();
        assertThat(new String(value)).isEqualTo("value1");
    }

    @Test
    @DisplayName("Get non-existent key returns null")
    void testGetNonExistent() {
        byte[] value = cache.get("nonexistent");
        assertThat(value).isNull();
    }

    @Test
    @DisplayName("LRU eviction works")
    void testLRUEviction() {
        cache.put("key1", "value1".getBytes(), 0);
        cache.put("key2", "value2".getBytes(), 0);
        cache.put("key3", "value3".getBytes(), 0);

        // This should evict key1 (least recently used)
        cache.put("key4", "value4".getBytes(), 0);

        assertThat(cache.get("key1")).isNull();
        assertThat(cache.get("key2")).isNotNull();
        assertThat(cache.get("key3")).isNotNull();
        assertThat(cache.get("key4")).isNotNull();
    }

    @Test
    @DisplayName("TTL expiration works")
    void testTTLExpiration() throws InterruptedException {
        // Put with 1 second TTL
        cache.put("key1", "value1".getBytes(), 1);

        // Should be available immediately
        assertThat(cache.get("key1")).isNotNull();

        // Wait for expiration
        Thread.sleep(1500);

        // Should be expired
        assertThat(cache.get("key1")).isNull();
    }

    @Test
    @DisplayName("Remove key works")
    void testRemove() {
        cache.put("key1", "value1".getBytes(), 0);
        assertThat(cache.exists("key1")).isTrue();

        cache.remove("key1");
        assertThat(cache.exists("key1")).isFalse();
    }

    @Test
    @DisplayName("Cache stats are correct")
    void testStats() {
        cache.put("key1", "value1".getBytes(), 0);
        cache.get("key1"); // Hit
        cache.get("key2"); // Miss

        LRUCache.CacheStats stats = cache.getStats();

        assertThat(stats.currentSize).isEqualTo(1);
        assertThat(stats.hits).isEqualTo(1);
        assertThat(stats.misses).isEqualTo(1);
        assertThat(stats.hitRate).isEqualTo(0.5);
    }
}
