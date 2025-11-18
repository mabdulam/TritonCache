package com.tritoncache.core;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.*;
import java.util.concurrent.ConcurrentSkipListMap;

/**
 * Consistent hashing implementation with virtual nodes.
 * Thread-safe using ConcurrentSkipListMap.
 */
public class ConsistentHash<T> {
    private static final Logger logger = LoggerFactory.getLogger(ConsistentHash.class);

    private final int virtualNodes;
    private final ConcurrentSkipListMap<Long, T> ring = new ConcurrentSkipListMap<>();
    private final Map<T, Set<Long>> nodeToHashes = new HashMap<>();

    public ConsistentHash(int virtualNodes) {
        this.virtualNodes = virtualNodes;
        logger.info("Consistent hash initialized with {} virtual nodes per physical node", virtualNodes);
    }

    /**
     * Add a node to the hash ring.
     */
    public synchronized void addNode(T node) {
        Set<Long> hashes = new HashSet<>();

        for (int i = 0; i < virtualNodes; i++) {
            String virtualNodeKey = node.toString() + "#" + i;
            long hash = hash(virtualNodeKey);
            ring.put(hash, node);
            hashes.add(hash);
        }

        nodeToHashes.put(node, hashes);
        logger.info("Added node: {} with {} virtual nodes", node, virtualNodes);
    }

    /**
     * Remove a node from the hash ring.
     */
    public synchronized void removeNode(T node) {
        Set<Long> hashes = nodeToHashes.remove(node);
        if (hashes != null) {
            for (Long hash : hashes) {
                ring.remove(hash);
            }
            logger.info("Removed node: {} ({} virtual nodes)", node, hashes.size());
        }
    }

    /**
     * Get the node responsible for a given key.
     */
    public T getNode(String key) {
        if (ring.isEmpty()) {
            return null;
        }

        long hash = hash(key);

        // Find the first node clockwise from the hash
        Map.Entry<Long, T> entry = ring.ceilingEntry(hash);

        // Wrap around if necessary
        if (entry == null) {
            entry = ring.firstEntry();
        }

        return entry.getValue();
    }

    /**
     * Get N replica nodes for a key (including primary).
     */
    public List<T> getNodes(String key, int count) {
        if (ring.isEmpty()) {
            return Collections.emptyList();
        }

        long hash = hash(key);
        List<T> nodes = new ArrayList<>();
        Set<T> seen = new HashSet<>();

        // Start from the key's position
        Map.Entry<Long, T> entry = ring.ceilingEntry(hash);
        if (entry == null) {
            entry = ring.firstEntry();
        }

        // Collect unique nodes
        Long currentHash = entry.getKey();
        while (nodes.size() < count && seen.size() < nodeToHashes.size()) {
            T node = ring.get(currentHash);
            if (!seen.contains(node)) {
                nodes.add(node);
                seen.add(node);
            }

            // Move to next position
            entry = ring.higherEntry(currentHash);
            if (entry == null) {
                entry = ring.firstEntry();
            }
            currentHash = entry.getKey();

            // Prevent infinite loop
            if (currentHash.equals(hash) && nodes.size() > 0) {
                break;
            }
        }

        return nodes;
    }

    /**
     * Get all nodes in the ring.
     */
    public synchronized Set<T> getAllNodes() {
        return new HashSet<>(nodeToHashes.keySet());
    }

    /**
     * Get the number of physical nodes.
     */
    public synchronized int getNodeCount() {
        return nodeToHashes.size();
    }

    /**
     * Get distribution statistics for keys.
     */
    public synchronized Map<T, Integer> getDistribution(Collection<String> keys) {
        Map<T, Integer> distribution = new HashMap<>();

        for (T node : nodeToHashes.keySet()) {
            distribution.put(node, 0);
        }

        for (String key : keys) {
            T node = getNode(key);
            if (node != null) {
                distribution.put(node, distribution.get(node) + 1);
            }
        }

        return distribution;
    }

    /**
     * Hash function using MD5.
     */
    private long hash(String key) {
        try {
            MessageDigest md = MessageDigest.getInstance("MD5");
            byte[] digest = md.digest(key.getBytes(StandardCharsets.UTF_8));

            // Use first 8 bytes for long hash
            long hash = 0;
            for (int i = 0; i < 8; i++) {
                hash = (hash << 8) | (digest[i] & 0xFF);
            }

            return hash;
        } catch (NoSuchAlgorithmException e) {
            throw new RuntimeException("MD5 algorithm not found", e);
        }
    }

    /**
     * Clear the hash ring.
     */
    public synchronized void clear() {
        ring.clear();
        nodeToHashes.clear();
        logger.info("Consistent hash ring cleared");
    }

    @Override
    public synchronized String toString() {
        return String.format("ConsistentHash{nodes=%d, virtualNodes=%d, totalVNodes=%d}",
                nodeToHashes.size(), virtualNodes, ring.size());
    }
}
