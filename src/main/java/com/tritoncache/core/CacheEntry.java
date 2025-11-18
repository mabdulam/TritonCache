package com.tritoncache.core;

/**
 * Represents a cache entry with value and metadata.
 */
public class CacheEntry {
    private final String key;
    private final byte[] value;
    private final long createdAt;
    private long lastAccessedAt;
    private final long ttl; // Time-to-live in milliseconds, 0 means no expiration

    public CacheEntry(String key, byte[] value, long ttl) {
        this.key = key;
        this.value = value;
        this.createdAt = System.currentTimeMillis();
        this.lastAccessedAt = this.createdAt;
        this.ttl = ttl;
    }

    public String getKey() {
        return key;
    }

    public byte[] getValue() {
        this.lastAccessedAt = System.currentTimeMillis();
        return value;
    }

    public long getCreatedAt() {
        return createdAt;
    }

    public long getLastAccessedAt() {
        return lastAccessedAt;
    }

    public long getTtl() {
        return ttl;
    }

    /**
     * Check if this entry has expired.
     */
    public boolean isExpired() {
        if (ttl == 0) {
            return false; // No expiration
        }
        return System.currentTimeMillis() - createdAt > ttl;
    }

    /**
     * Get size of this entry in bytes (approximate).
     */
    public long getSize() {
        return key.length() + value.length + 32; // 32 bytes for overhead
    }

    @Override
    public String toString() {
        return String.format("CacheEntry{key='%s', size=%d, ttl=%d, expired=%b}",
                key, value.length, ttl, isExpired());
    }
}
