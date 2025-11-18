package com.tritoncache.client;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.net.Socket;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

/**
 * Simple connection pool for managing TCP connections to cache servers.
 */
public class ConnectionPool {
    private static final Logger logger = LoggerFactory.getLogger(ConnectionPool.class);

    private final TritonCacheClient.ServerNode server;
    private final BlockingQueue<Socket> pool;
    private final int maxSize;
    private int currentSize = 0;

    public ConnectionPool(TritonCacheClient.ServerNode server, int maxSize) {
        this.server = server;
        this.maxSize = maxSize;
        this.pool = new LinkedBlockingQueue<>(maxSize);
    }

    /**
     * Acquire a connection from the pool.
     */
    public Socket acquire() throws IOException {
        try {
            Socket socket = pool.poll(5, TimeUnit.SECONDS);

            if (socket == null) {
                // No available connection, create new if under limit
                synchronized (this) {
                    if (currentSize < maxSize) {
                        socket = createConnection();
                        currentSize++;
                    } else {
                        throw new IOException("Connection pool exhausted for " + server);
                    }
                }
            }

            // Validate connection
            if (socket.isClosed() || !socket.isConnected()) {
                logger.warn("Stale connection detected, creating new one");
                socket = createConnection();
            }

            return socket;

        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException("Interrupted while acquiring connection", e);
        }
    }

    /**
     * Release a connection back to the pool.
     */
    public void release(Socket socket) {
        if (socket != null && !socket.isClosed()) {
            if (!pool.offer(socket)) {
                try {
                    socket.close();
                    synchronized (this) {
                        currentSize--;
                    }
                } catch (IOException e) {
                    logger.warn("Failed to close socket", e);
                }
            }
        }
    }

    /**
     * Create a new connection to the server.
     */
    private Socket createConnection() throws IOException {
        Socket socket = new Socket(server.host, server.port);
        socket.setKeepAlive(true);
        socket.setTcpNoDelay(true);
        socket.setSoTimeout(5000); // 5 second timeout
        logger.debug("Created new connection to {}", server);
        return socket;
    }

    /**
     * Close all connections in the pool.
     */
    public void close() {
        logger.info("Closing connection pool for {}", server);

        Socket socket;
        while ((socket = pool.poll()) != null) {
            try {
                socket.close();
            } catch (IOException e) {
                logger.warn("Error closing socket", e);
            }
        }

        synchronized (this) {
            currentSize = 0;
        }
    }
}
