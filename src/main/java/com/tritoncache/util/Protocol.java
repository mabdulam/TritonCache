package com.tritoncache.util;

/**
 * Protocol constants for TritonCache wire protocol.
 */
public class Protocol {

    // Operation codes
    public static final byte OP_GET = 0x01;
    public static final byte OP_PUT = 0x02;
    public static final byte OP_DELETE = 0x03;
    public static final byte OP_EXISTS = 0x04;
    public static final byte OP_STATS = 0x05;

    // Status codes
    public static final byte STATUS_SUCCESS = 0x00;
    public static final byte STATUS_NOT_FOUND = 0x01;
    public static final byte STATUS_ERROR = 0x02;
    public static final byte STATUS_INVALID_OP = 0x03;

    // Message format sizes
    public static final int OP_CODE_SIZE = 1;
    public static final int KEY_LENGTH_SIZE = 2;
    public static final int VALUE_LENGTH_SIZE = 4;
    public static final int TTL_SIZE = 4;
    public static final int STATUS_SIZE = 1;

    // Limits
    public static final int MAX_KEY_SIZE = 1024;           // 1 KB
    public static final int MAX_VALUE_SIZE = 10 * 1024 * 1024; // 10 MB

    private Protocol() {
        // Utility class
    }

    /**
     * Get operation name for logging.
     */
    public static String getOpName(byte opCode) {
        return switch (opCode) {
            case OP_GET -> "GET";
            case OP_PUT -> "PUT";
            case OP_DELETE -> "DELETE";
            case OP_EXISTS -> "EXISTS";
            case OP_STATS -> "STATS";
            default -> "UNKNOWN";
        };
    }

    /**
     * Get status name for logging.
     */
    public static String getStatusName(byte status) {
        return switch (status) {
            case STATUS_SUCCESS -> "SUCCESS";
            case STATUS_NOT_FOUND -> "NOT_FOUND";
            case STATUS_ERROR -> "ERROR";
            case STATUS_INVALID_OP -> "INVALID_OP";
            default -> "UNKNOWN";
        };
    }
}
