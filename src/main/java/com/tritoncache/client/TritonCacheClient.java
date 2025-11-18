package com.tritoncache.client;

import com.tritoncache.core.ConsistentHash;
import com.tritoncache.util.Protocol;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.*;
import java.net.Socket;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Client SDK for TritonCache.
 * Provides a simple interface for interacting with TritonCache servers.
 */
public class TritonCacheClient implements AutoCloseable {
    private static final Logger logger = LoggerFactory.getLogger(TritonCacheClient.class);

    private final List<ServerNode> servers;
    private final ConsistentHash<ServerNode> consistentHash;
    private final Map<ServerNode, ConnectionPool> connectionPools;
    private final int replicationFactor;

    private TritonCacheClient(Builder builder) {
        this.servers = new ArrayList<>(builder.servers);
        this.replicationFactor = builder.replicationFactor;
        this.consistentHash = new ConsistentHash<>(150); // 150 virtual nodes
        this.connectionPools = new ConcurrentHashMap<>();

        // Initialize consistent hash and connection pools
        for (ServerNode server : servers) {
            consistentHash.addNode(server);
            connectionPools.put(server, new ConnectionPool(server, builder.poolSize));
        }

        logger.info("TritonCache client initialized with {} servers", servers.size());
    }

    /**
     * Put a key-value pair without TTL.
     */
    public void put(String key, String value) throws IOException {
        put(key, value, 0);
    }

    /**
     * Put a key-value pair with TTL (in seconds).
     */
    public void put(String key, String value, long ttlSeconds) throws IOException {
        byte[] valueBytes = value.getBytes(StandardCharsets.UTF_8);
        ServerNode primary = consistentHash.getNode(key);

        if (primary == null) {
            throw new IOException("No available servers");
        }

        sendPutRequest(primary, key, valueBytes, ttlSeconds);

        // Replicate to additional nodes if replication factor > 1
        if (replicationFactor > 1) {
            List<ServerNode> replicas = consistentHash.getNodes(key, replicationFactor);
            for (int i = 1; i < replicas.size(); i++) {
                try {
                    sendPutRequest(replicas.get(i), key, valueBytes, ttlSeconds);
                } catch (IOException e) {
                    logger.warn("Failed to replicate to {}: {}", replicas.get(i), e.getMessage());
                }
            }
        }
    }

    /**
     * Get a value by key.
     */
    public String get(String key) throws IOException {
        List<ServerNode> nodes = consistentHash.getNodes(key, replicationFactor);

        for (ServerNode node : nodes) {
            try {
                byte[] value = sendGetRequest(node, key);
                if (value != null) {
                    return new String(value, StandardCharsets.UTF_8);
                }
            } catch (IOException e) {
                logger.warn("Failed to get from {}: {}", node, e.getMessage());
            }
        }

        return null;
    }

    /**
     * Delete a key.
     */
    public boolean delete(String key) throws IOException {
        List<ServerNode> nodes = consistentHash.getNodes(key, replicationFactor);
        boolean deleted = false;

        for (ServerNode node : nodes) {
            try {
                if (sendDeleteRequest(node, key)) {
                    deleted = true;
                }
            } catch (IOException e) {
                logger.warn("Failed to delete from {}: {}", node, e.getMessage());
            }
        }

        return deleted;
    }

    /**
     * Check if a key exists.
     */
    public boolean exists(String key) throws IOException {
        List<ServerNode> nodes = consistentHash.getNodes(key, replicationFactor);

        for (ServerNode node : nodes) {
            try {
                if (sendExistsRequest(node, key)) {
                    return true;
                }
            } catch (IOException e) {
                logger.warn("Failed to check existence on {}: {}", node, e.getMessage());
            }
        }

        return false;
    }

    /**
     * Get server statistics.
     */
    public String getStats(ServerNode server) throws IOException {
        byte[] stats = sendStatsRequest(server);
        return stats != null ? new String(stats, StandardCharsets.UTF_8) : null;
    }

    private void sendPutRequest(ServerNode server, String key, byte[] value, long ttl) throws IOException {
        Socket socket = connectionPools.get(server).acquire();
        try {
            OutputStream out = socket.getOutputStream();

            byte[] keyBytes = key.getBytes(StandardCharsets.UTF_8);
            ByteBuffer buffer = ByteBuffer.allocate(
                Protocol.OP_CODE_SIZE +
                Protocol.KEY_LENGTH_SIZE + keyBytes.length +
                Protocol.VALUE_LENGTH_SIZE + value.length +
                Protocol.TTL_SIZE
            );

            buffer.put(Protocol.OP_PUT);
            buffer.putShort((short) keyBytes.length);
            buffer.put(keyBytes);
            buffer.putInt(value.length);
            buffer.put(value);
            buffer.putInt((int) ttl);

            out.write(buffer.array());
            out.flush();

            // Read response
            InputStream in = socket.getInputStream();
            byte status = (byte) in.read();

            if (status != Protocol.STATUS_SUCCESS) {
                throw new IOException("PUT failed with status: " + Protocol.getStatusName(status));
            }
        } finally {
            connectionPools.get(server).release(socket);
        }
    }

    private byte[] sendGetRequest(ServerNode server, String key) throws IOException {
        Socket socket = connectionPools.get(server).acquire();
        try {
            OutputStream out = socket.getOutputStream();

            byte[] keyBytes = key.getBytes(StandardCharsets.UTF_8);
            ByteBuffer buffer = ByteBuffer.allocate(
                Protocol.OP_CODE_SIZE +
                Protocol.KEY_LENGTH_SIZE + keyBytes.length
            );

            buffer.put(Protocol.OP_GET);
            buffer.putShort((short) keyBytes.length);
            buffer.put(keyBytes);

            out.write(buffer.array());
            out.flush();

            // Read response
            InputStream in = socket.getInputStream();
            byte status = (byte) in.read();

            if (status == Protocol.STATUS_NOT_FOUND) {
                return null;
            }

            if (status != Protocol.STATUS_SUCCESS) {
                throw new IOException("GET failed with status: " + Protocol.getStatusName(status));
            }

            // Read value length
            byte[] lengthBytes = new byte[4];
            if (in.read(lengthBytes) != 4) {
                throw new IOException("Failed to read value length");
            }

            int valueLength = ByteBuffer.wrap(lengthBytes).getInt();
            if (valueLength == 0) {
                return new byte[0];
            }

            // Read value
            byte[] value = new byte[valueLength];
            int totalRead = 0;
            while (totalRead < valueLength) {
                int read = in.read(value, totalRead, valueLength - totalRead);
                if (read == -1) {
                    throw new IOException("Unexpected end of stream");
                }
                totalRead += read;
            }

            return value;
        } finally {
            connectionPools.get(server).release(socket);
        }
    }

    private boolean sendDeleteRequest(ServerNode server, String key) throws IOException {
        Socket socket = connectionPools.get(server).acquire();
        try {
            OutputStream out = socket.getOutputStream();

            byte[] keyBytes = key.getBytes(StandardCharsets.UTF_8);
            ByteBuffer buffer = ByteBuffer.allocate(
                Protocol.OP_CODE_SIZE +
                Protocol.KEY_LENGTH_SIZE + keyBytes.length
            );

            buffer.put(Protocol.OP_DELETE);
            buffer.putShort((short) keyBytes.length);
            buffer.put(keyBytes);

            out.write(buffer.array());
            out.flush();

            // Read response
            InputStream in = socket.getInputStream();
            byte status = (byte) in.read();

            return status == Protocol.STATUS_SUCCESS;
        } finally {
            connectionPools.get(server).release(socket);
        }
    }

    private boolean sendExistsRequest(ServerNode server, String key) throws IOException {
        Socket socket = connectionPools.get(server).acquire();
        try {
            OutputStream out = socket.getOutputStream();

            byte[] keyBytes = key.getBytes(StandardCharsets.UTF_8);
            ByteBuffer buffer = ByteBuffer.allocate(
                Protocol.OP_CODE_SIZE +
                Protocol.KEY_LENGTH_SIZE + keyBytes.length
            );

            buffer.put(Protocol.OP_EXISTS);
            buffer.putShort((short) keyBytes.length);
            buffer.put(keyBytes);

            out.write(buffer.array());
            out.flush();

            // Read response
            InputStream in = socket.getInputStream();
            byte status = (byte) in.read();

            return status == Protocol.STATUS_SUCCESS;
        } finally {
            connectionPools.get(server).release(socket);
        }
    }

    private byte[] sendStatsRequest(ServerNode server) throws IOException {
        Socket socket = connectionPools.get(server).acquire();
        try {
            OutputStream out = socket.getOutputStream();
            out.write(Protocol.OP_STATS);
            out.flush();

            // Read response (same as GET)
            InputStream in = socket.getInputStream();
            byte status = (byte) in.read();

            if (status != Protocol.STATUS_SUCCESS) {
                throw new IOException("STATS failed");
            }

            byte[] lengthBytes = new byte[4];
            if (in.read(lengthBytes) != 4) {
                throw new IOException("Failed to read stats length");
            }

            int length = ByteBuffer.wrap(lengthBytes).getInt();
            byte[] stats = new byte[length];
            in.read(stats);

            return stats;
        } finally {
            connectionPools.get(server).release(socket);
        }
    }

    @Override
    public void close() {
        logger.info("Closing TritonCache client...");
        for (ConnectionPool pool : connectionPools.values()) {
            pool.close();
        }
    }

    /**
     * Builder for TritonCacheClient.
     */
    public static Builder builder() {
        return new Builder();
    }

    public static class Builder {
        private final List<ServerNode> servers = new ArrayList<>();
        private int replicationFactor = 1;
        private int poolSize = 5;

        public Builder addServer(String host, int port) {
            servers.add(new ServerNode(host, port));
            return this;
        }

        public Builder replicationFactor(int factor) {
            this.replicationFactor = factor;
            return this;
        }

        public Builder poolSize(int size) {
            this.poolSize = size;
            return this;
        }

        public TritonCacheClient build() {
            if (servers.isEmpty()) {
                throw new IllegalStateException("At least one server must be specified");
            }
            return new TritonCacheClient(this);
        }
    }

    /**
     * Represents a server node.
     */
    public static class ServerNode {
        public final String host;
        public final int port;

        public ServerNode(String host, int port) {
            this.host = host;
            this.port = port;
        }

        @Override
        public String toString() {
            return host + ":" + port;
        }

        @Override
        public boolean equals(Object o) {
            if (this == o) return true;
            if (!(o instanceof ServerNode that)) return false;
            return port == that.port && host.equals(that.host);
        }

        @Override
        public int hashCode() {
            return 31 * host.hashCode() + port;
        }
    }
}
