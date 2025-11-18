# TritonCache - Distributed In-Memory Cache

## Overview
TritonCache is a high-performance distributed cache system built with Java and Netty, featuring consistent hashing for data distribution, LRU eviction policy, TTL support, and comprehensive resilience features.

## Features

- ✅ **Consistent Hashing** - Minimal data movement during cluster changes
- ✅ **LRU Eviction** - Least Recently Used cache eviction policy
- ✅ **TTL Support** - Time-to-Live for cache entries
- ✅ **Netty-Based** - High-performance async network I/O
- ✅ **Client SDK** - Easy-to-use Java client library
- ✅ **Replication** - Data redundancy and fault tolerance
- ✅ **Failover** - Automatic failover to replica nodes
- ✅ **Test Harness** - Comprehensive testing and debugging tools

## Architecture

```
┌─────────────┐
│   Clients   │
└──────┬──────┘
       │
       ▼
┌─────────────────────────────┐
│  TritonCache Client SDK     │
│  - Connection Pool          │
│  - Consistent Hash Ring     │
│  - Failover Logic           │
└──────┬──────────────────────┘
       │
       ▼
┌─────────────────────────────┐
│  TritonCache Server Cluster │
│                             │
│  ┌─────┐  ┌─────┐  ┌─────┐ │
│  │Node1│──│Node2│──│Node3│ │
│  └─────┘  └─────┘  └─────┘ │
│     │        │        │     │
│  ┌──┴────────┴────────┴──┐  │
│  │  Consistent Hash Ring │  │
│  └───────────────────────┘  │
└─────────────────────────────┘
```

## Quick Start

### Prerequisites
- JDK 17 or later
- Maven 3.8+
- (Optional) Docker for containerized deployment

### Build

```bash
mvn clean install
```

### Run Server

```bash
# Start a single node
java -jar target/tritoncache-server.jar --port 8080

# Start a cluster (3 nodes)
java -jar target/tritoncache-server.jar --port 8080 --cluster localhost:8081,localhost:8082
java -jar target/tritoncache-server.jar --port 8081 --cluster localhost:8080,localhost:8082
java -jar target/tritoncache-server.jar --port 8082 --cluster localhost:8080,localhost:8081
```

### Use Client SDK

```java
import com.tritoncache.client.TritonCacheClient;

// Create client
TritonCacheClient client = TritonCacheClient.builder()
    .addServer("localhost", 8080)
    .addServer("localhost", 8081)
    .addServer("localhost", 8082)
    .build();

// Put value
client.put("key1", "value1");

// Put with TTL (30 seconds)
client.put("key2", "value2", 30);

// Get value
String value = client.get("key1");

// Delete value
client.delete("key1");

// Close client
client.close();
```

## Protocol

TritonCache uses a simple binary protocol over TCP:

```
Request Format:
+--------+--------+----------+----------+-----+-------+
| OpCode | KeyLen |  Key     | ValueLen | Val |  TTL  |
| 1 byte | 2 bytes| Variable | 4 bytes  | Var | 4 byte|
+--------+--------+----------+----------+-----+-------+

Response Format:
+--------+----------+-------+
| Status | ValueLen | Value |
| 1 byte | 4 bytes  |  Var  |
+--------+----------+-------+

OpCodes:
- 0x01: GET
- 0x02: PUT
- 0x03: DELETE
- 0x04: EXISTS
- 0x05: STATS

Status Codes:
- 0x00: SUCCESS
- 0x01: NOT_FOUND
- 0x02: ERROR
```

## Configuration

### Server Configuration (tritoncache.properties)

```properties
# Server settings
server.port=8080
server.host=0.0.0.0

# Cache settings
cache.max.size=10000
cache.eviction.policy=LRU
cache.ttl.check.interval=1000

# Replication
replication.factor=2
replication.sync=false

# Consistent hashing
consistent.hash.vnodes=150
```

## API Documentation

### Server Operations

#### PUT
Store a key-value pair with optional TTL.

**Request:**
```
OpCode: PUT (0x02)
Key: "user:123"
Value: "John Doe"
TTL: 3600 (optional, in seconds)
```

**Response:**
```
Status: SUCCESS (0x00)
```

#### GET
Retrieve a value by key.

**Request:**
```
OpCode: GET (0x01)
Key: "user:123"
```

**Response:**
```
Status: SUCCESS (0x00)
Value: "John Doe"
```

#### DELETE
Remove a key-value pair.

**Request:**
```
OpCode: DELETE (0x03)
Key: "user:123"
```

**Response:**
```
Status: SUCCESS (0x00)
```

## Performance

### Benchmarks

- **Throughput**: 100,000+ ops/second (single node)
- **Latency**:
  - P50: <1ms
  - P95: <3ms
  - P99: <5ms
- **Memory Efficiency**: ~100 bytes overhead per entry

### Scalability

- **Cluster Size**: Tested with up to 10 nodes
- **Data Distribution**: Uniform ±5% variance
- **Rebalancing**: <1% data movement per node change

## Project Structure

```
TritonCache/
├── src/
│   ├── main/
│   │   ├── java/com/tritoncache/
│   │   │   ├── server/          # Server implementation
│   │   │   │   ├── TritonCacheServer.java
│   │   │   │   ├── CacheHandler.java
│   │   │   │   └── NettyServer.java
│   │   │   ├── core/            # Core cache logic
│   │   │   │   ├── ConsistentHash.java
│   │   │   │   ├── LRUCache.java
│   │   │   │   ├── CacheEntry.java
│   │   │   │   └── Replicator.java
│   │   │   ├── client/          # Client SDK
│   │   │   │   ├── TritonCacheClient.java
│   │   │   │   └── ConnectionPool.java
│   │   │   └── util/            # Utilities
│   │   │       ├── Serializer.java
│   │   │       └── Protocol.java
│   │   └── resources/
│   │       └── tritoncache.properties
│   └── test/
│       └── java/com/tritoncache/
│           ├── ConsistentHashTest.java
│           ├── LRUCacheTest.java
│           ├── IntegrationTest.java
│           └── LoadTest.java
├── docs/
│   ├── DESIGN.md
│   └── API.md
├── scripts/
│   ├── start-cluster.sh
│   └── benchmark.sh
├── pom.xml
└── README.md
```

## Design Documentation

See [DESIGN.md](docs/DESIGN.md) for detailed architecture and design decisions.

## Testing

### Run Unit Tests
```bash
mvn test
```

### Run Integration Tests
```bash
mvn verify -P integration-tests
```

### Run Load Tests
```bash
mvn exec:java -Dexec.mainClass="com.tritoncache.test.LoadTest"
```

### Use Test Harness
```bash
java -cp target/tritoncache.jar com.tritoncache.test.TestHarness \
    --servers localhost:8080,localhost:8081,localhost:8082 \
    --operations 100000 \
    --threads 10
```

## License
MIT

## Contributors
TritonCache Team
