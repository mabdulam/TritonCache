package com.tritoncache.server;

import com.tritoncache.core.LRUCache;
import io.netty.bootstrap.ServerBootstrap;
import io.netty.channel.*;
import io.netty.channel.nio.NioEventLoopGroup;
import io.netty.channel.socket.SocketChannel;
import io.netty.channel.socket.nio.NioServerSocketChannel;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.Arrays;

/**
 * Main server class for TritonCache.
 * Starts a Netty server to handle cache requests.
 */
public class TritonCacheServer {
    private static final Logger logger = LoggerFactory.getLogger(TritonCacheServer.class);

    private final int port;
    private final LRUCache cache;
    private Channel serverChannel;
    private EventLoopGroup bossGroup;
    private EventLoopGroup workerGroup;

    public TritonCacheServer(int port, int cacheSize) {
        this.port = port;
        this.cache = new LRUCache(cacheSize);
    }

    /**
     * Start the server.
     */
    public void start() throws InterruptedException {
        bossGroup = new NioEventLoopGroup(1);
        workerGroup = new NioEventLoopGroup();

        try {
            ServerBootstrap bootstrap = new ServerBootstrap();
            bootstrap.group(bossGroup, workerGroup)
                    .channel(NioServerSocketChannel.class)
                    .childHandler(new ChannelInitializer<SocketChannel>() {
                        @Override
                        protected void initChannel(SocketChannel ch) {
                            ChannelPipeline pipeline = ch.pipeline();
                            pipeline.addLast(new CacheHandler(cache));
                        }
                    })
                    .option(ChannelOption.SO_BACKLOG, 128)
                    .childOption(ChannelOption.SO_KEEPALIVE, true)
                    .childOption(ChannelOption.TCP_NODELAY, true);

            // Bind and start to accept incoming connections
            ChannelFuture future = bootstrap.bind(port).sync();
            serverChannel = future.channel();

            logger.info("TritonCache server started on port {}", port);
            logger.info("Cache initialized with max size: {}", cache.getStats().maxSize);

            // Wait until the server socket is closed
            serverChannel.closeFuture().sync();
        } finally {
            shutdown();
        }
    }

    /**
     * Shutdown the server gracefully.
     */
    public void shutdown() {
        logger.info("Shutting down TritonCache server...");

        if (serverChannel != null) {
            serverChannel.close();
        }

        if (workerGroup != null) {
            workerGroup.shutdownGracefully();
        }

        if (bossGroup != null) {
            bossGroup.shutdownGracefully();
        }

        if (cache != null) {
            logger.info("Final cache stats: {}", cache.getStats());
            cache.shutdown();
        }

        logger.info("TritonCache server shutdown complete");
    }

    /**
     * Main entry point.
     */
    public static void main(String[] args) {
        int port = 8080;
        int cacheSize = 10000;

        // Parse command line arguments
        for (int i = 0; i < args.length; i++) {
            switch (args[i]) {
                case "--port", "-p" -> {
                    if (i + 1 < args.length) {
                        port = Integer.parseInt(args[++i]);
                    }
                }
                case "--cache-size", "-s" -> {
                    if (i + 1 < args.length) {
                        cacheSize = Integer.parseInt(args[++i]);
                    }
                }
                case "--help", "-h" -> {
                    printUsage();
                    System.exit(0);
                }
            }
        }

        logger.info("Starting TritonCache server...");
        logger.info("Port: {}", port);
        logger.info("Cache Size: {}", cacheSize);

        TritonCacheServer server = new TritonCacheServer(port, cacheSize);

        // Add shutdown hook
        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            logger.info("Received shutdown signal");
            server.shutdown();
        }));

        try {
            server.start();
        } catch (InterruptedException e) {
            logger.error("Server interrupted", e);
            Thread.currentThread().interrupt();
        } catch (Exception e) {
            logger.error("Server error", e);
            System.exit(1);
        }
    }

    private static void printUsage() {
        System.out.println("Usage: java -jar tritoncache-server.jar [options]");
        System.out.println();
        System.out.println("Options:");
        System.out.println("  --port, -p <port>         Server port (default: 8080)");
        System.out.println("  --cache-size, -s <size>   Max cache entries (default: 10000)");
        System.out.println("  --help, -h                Show this help message");
        System.out.println();
        System.out.println("Examples:");
        System.out.println("  java -jar tritoncache-server.jar --port 8080 --cache-size 50000");
        System.out.println("  java -jar tritoncache-server.jar -p 9000 -s 100000");
    }
}
