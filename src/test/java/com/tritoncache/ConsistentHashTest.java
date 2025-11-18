package com.tritoncache;

import com.tritoncache.core.ConsistentHash;
import org.junit.jupiter.api.*;
import static org.assertj.core.api.Assertions.*;

import java.util.*;

/**
 * Unit tests for Consistent Hashing.
 */
public class ConsistentHashTest {

    private ConsistentHash<String> hash;

    @BeforeEach
    void setUp() {
        hash = new ConsistentHash<>(150); // 150 virtual nodes
    }

    @Test
    @DisplayName("Add and get node")
    void testAddAndGetNode() {
        hash.addNode("server1");
        hash.addNode("server2");
        hash.addNode("server3");

        String node = hash.getNode("test_key");
        assertThat(node).isIn("server1", "server2", "server3");
    }

    @Test
    @DisplayName("Same key always maps to same node")
    void testConsistency() {
        hash.addNode("server1");
        hash.addNode("server2");
        hash.addNode("server3");

        String node1 = hash.getNode("test_key");
        String node2 = hash.getNode("test_key");

        assertThat(node1).isEqualTo(node2);
    }

    @Test
    @DisplayName("Distribution is roughly uniform")
    void testDistribution() {
        hash.addNode("server1");
        hash.addNode("server2");
        hash.addNode("server3");

        // Generate 10000 keys
        List<String> keys = new ArrayList<>();
        for (int i = 0; i < 10000; i++) {
            keys.add("key_" + i);
        }

        Map<String, Integer> distribution = hash.getDistribution(keys);

        // Each server should get roughly 33% (within 10% variance)
        for (Integer count : distribution.values()) {
            double percentage = (double) count / keys.size();
            assertThat(percentage).isBetween(0.23, 0.43);
        }
    }

    @Test
    @DisplayName("Removing node causes minimal redistribution")
    void testMinimalRedistribution() {
        hash.addNode("server1");
        hash.addNode("server2");
        hash.addNode("server3");

        // Map keys before removal
        Map<String, String> beforeMap = new HashMap<>();
        for (int i = 0; i < 1000; i++) {
            String key = "key_" + i;
            beforeMap.put(key, hash.getNode(key));
        }

        // Remove one server
        hash.removeNode("server2");

        // Map keys after removal
        int moved = 0;
        for (int i = 0; i < 1000; i++) {
            String key = "key_" + i;
            String before = beforeMap.get(key);
            String after = hash.getNode(key);

            if (!before.equals(after)) {
                moved++;
            }
        }

        // Only keys that were on server2 should move (roughly 33%)
        // Plus some minor variance
        double movedPercentage = (double) moved / 1000;
        assertThat(movedPercentage).isBetween(0.25, 0.45);
    }

    @Test
    @DisplayName("Get replica nodes")
    void testReplicaNodes() {
        hash.addNode("server1");
        hash.addNode("server2");
        hash.addNode("server3");

        List<String> nodes = hash.getNodes("test_key", 2);

        assertThat(nodes).hasSize(2);
        assertThat(nodes.get(0)).isNotEqualTo(nodes.get(1));
    }
}
