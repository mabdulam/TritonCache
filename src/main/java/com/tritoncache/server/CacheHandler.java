package com.tritoncache.server;

import com.tritoncache.core.LRUCache;
import com.tritoncache.util.Protocol;
import io.netty.buffer.ByteBuf;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelInboundHandlerAdapter;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.nio.charset.StandardCharsets;

/**
 * Netty handler for processing cache requests.
 */
public class CacheHandler extends ChannelInboundHandlerAdapter {
    private static final Logger logger = LoggerFactory.getLogger(CacheHandler.class);

    private final LRUCache cache;

    public CacheHandler(LRUCache cache) {
        this.cache = cache;
    }

    @Override
    public void channelRead(ChannelHandlerContext ctx, Object msg) {
        ByteBuf request = (ByteBuf) msg;

        try {
            if (request.readableBytes() < Protocol.OP_CODE_SIZE) {
                sendErrorResponse(ctx, "Invalid request: too short");
                return;
            }

            byte opCode = request.readByte();
            logger.debug("Received operation: {}", Protocol.getOpName(opCode));

            switch (opCode) {
                case Protocol.OP_GET -> handleGet(ctx, request);
                case Protocol.OP_PUT -> handlePut(ctx, request);
                case Protocol.OP_DELETE -> handleDelete(ctx, request);
                case Protocol.OP_EXISTS -> handleExists(ctx, request);
                case Protocol.OP_STATS -> handleStats(ctx, request);
                default -> {
                    logger.warn("Invalid operation code: {}", opCode);
                    sendStatusResponse(ctx, Protocol.STATUS_INVALID_OP, null);
                }
            }
        } catch (Exception e) {
            logger.error("Error processing request", e);
            sendErrorResponse(ctx, "Internal server error: " + e.getMessage());
        } finally {
            request.release();
        }
    }

    private void handleGet(ChannelHandlerContext ctx, ByteBuf request) {
        String key = readKey(request);
        if (key == null) {
            sendErrorResponse(ctx, "Invalid key");
            return;
        }

        byte[] value = cache.get(key);
        if (value == null) {
            logger.debug("GET: key={} - NOT_FOUND", key);
            sendStatusResponse(ctx, Protocol.STATUS_NOT_FOUND, null);
        } else {
            logger.debug("GET: key={} - SUCCESS (size={})", key, value.length);
            sendStatusResponse(ctx, Protocol.STATUS_SUCCESS, value);
        }
    }

    private void handlePut(ChannelHandlerContext ctx, ByteBuf request) {
        String key = readKey(request);
        if (key == null) {
            sendErrorResponse(ctx, "Invalid key");
            return;
        }

        if (request.readableBytes() < Protocol.VALUE_LENGTH_SIZE) {
            sendErrorResponse(ctx, "Invalid value length");
            return;
        }

        int valueLength = request.readInt();
        if (valueLength < 0 || valueLength > Protocol.MAX_VALUE_SIZE) {
            sendErrorResponse(ctx, "Invalid value length: " + valueLength);
            return;
        }

        if (request.readableBytes() < valueLength) {
            sendErrorResponse(ctx, "Incomplete value");
            return;
        }

        byte[] value = new byte[valueLength];
        request.readBytes(value);

        // Read TTL if available
        long ttl = 0;
        if (request.readableBytes() >= Protocol.TTL_SIZE) {
            ttl = request.readInt();
        }

        cache.put(key, value, ttl);
        logger.debug("PUT: key={}, size={}, ttl={} - SUCCESS", key, value.length, ttl);
        sendStatusResponse(ctx, Protocol.STATUS_SUCCESS, null);
    }

    private void handleDelete(ChannelHandlerContext ctx, ByteBuf request) {
        String key = readKey(request);
        if (key == null) {
            sendErrorResponse(ctx, "Invalid key");
            return;
        }

        boolean removed = cache.remove(key);
        if (removed) {
            logger.debug("DELETE: key={} - SUCCESS", key);
            sendStatusResponse(ctx, Protocol.STATUS_SUCCESS, null);
        } else {
            logger.debug("DELETE: key={} - NOT_FOUND", key);
            sendStatusResponse(ctx, Protocol.STATUS_NOT_FOUND, null);
        }
    }

    private void handleExists(ChannelHandlerContext ctx, ByteBuf request) {
        String key = readKey(request);
        if (key == null) {
            sendErrorResponse(ctx, "Invalid key");
            return;
        }

        boolean exists = cache.exists(key);
        logger.debug("EXISTS: key={} - {}", key, exists);
        sendStatusResponse(ctx, exists ? Protocol.STATUS_SUCCESS : Protocol.STATUS_NOT_FOUND, null);
    }

    private void handleStats(ChannelHandlerContext ctx, ByteBuf request) {
        LRUCache.CacheStats stats = cache.getStats();
        String statsJson = String.format(
            "{\"size\":%d,\"maxSize\":%d,\"hits\":%d,\"misses\":%d,\"evictions\":%d,\"expirations\":%d,\"hitRate\":%.4f}",
            stats.currentSize, stats.maxSize, stats.hits, stats.misses,
            stats.evictions, stats.expirations, stats.hitRate
        );

        logger.debug("STATS - {}", statsJson);
        sendStatusResponse(ctx, Protocol.STATUS_SUCCESS, statsJson.getBytes(StandardCharsets.UTF_8));
    }

    private String readKey(ByteBuf request) {
        if (request.readableBytes() < Protocol.KEY_LENGTH_SIZE) {
            return null;
        }

        short keyLength = request.readShort();
        if (keyLength <= 0 || keyLength > Protocol.MAX_KEY_SIZE) {
            logger.warn("Invalid key length: {}", keyLength);
            return null;
        }

        if (request.readableBytes() < keyLength) {
            logger.warn("Incomplete key");
            return null;
        }

        byte[] keyBytes = new byte[keyLength];
        request.readBytes(keyBytes);
        return new String(keyBytes, StandardCharsets.UTF_8);
    }

    private void sendStatusResponse(ChannelHandlerContext ctx, byte status, byte[] value) {
        int responseSize = Protocol.STATUS_SIZE + Protocol.VALUE_LENGTH_SIZE +
                          (value != null ? value.length : 0);

        ByteBuf response = ctx.alloc().buffer(responseSize);
        response.writeByte(status);

        if (value != null) {
            response.writeInt(value.length);
            response.writeBytes(value);
        } else {
            response.writeInt(0);
        }

        ctx.writeAndFlush(response);
    }

    private void sendErrorResponse(ChannelHandlerContext ctx, String error) {
        logger.error("Error: {}", error);
        byte[] errorBytes = error.getBytes(StandardCharsets.UTF_8);
        sendStatusResponse(ctx, Protocol.STATUS_ERROR, errorBytes);
    }

    @Override
    public void exceptionCaught(ChannelHandlerContext ctx, Throwable cause) {
        logger.error("Exception in channel", cause);
        ctx.close();
    }

    @Override
    public void channelActive(ChannelHandlerContext ctx) {
        logger.info("Client connected: {}", ctx.channel().remoteAddress());
    }

    @Override
    public void channelInactive(ChannelHandlerContext ctx) {
        logger.info("Client disconnected: {}", ctx.channel().remoteAddress());
    }
}
