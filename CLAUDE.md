# CLAUDE.md

This file provides guidance to Claude Code (claude.ai/code) when working with code in this repository.

## Project Overview

SwiftMQ Client Jakarta is a Jakarta JMS 1.1 compliant messaging client library with three main components:
- JNDI client for accessing SwiftMQ's Federated JNDI
- Jakarta JMS client for connecting to SwiftMQ Router
- CLI administration client for command-line router management

Java 11 target. Maven-based build. Published to Maven Central.

## Rules
- Never use the `synchronized` keyword (methods or blocks). Use `java.util.concurrent.locks` (`ReentrantLock`, `ReentrantReadWriteLock`). Do not call foreign code (listeners, logging, other components) while holding a lock unless it must be held.
- Commit messages start with the Jira key, e.g. `SWIF-377: ...`. The base branch is `develop`.
- Never commit build outputs (`target/`). Run `mvn clean` after builds.
- Add a committed regression test for every fix wherever the module has a test setup.

## Development Commands

### Build
```bash
mvn clean install
```
Generates JAR files in `target/`:
- `swiftmq-client-jakarta-13.2.3.jar` - Main library
- `swiftmq-client-jakarta_fat.jar` - Shaded JAR with dependencies

### Release Profile
```bash
mvn clean install -Prelease
```
Activates source, javadoc, and GPG signing plugins for Maven Central publication.

### Version Management
Current version defined in `pom.xml` line 10. Update before releases.

## Architecture

### Component Structure

**Three Core Components:**

1. **JNDI Client** (`com.swiftmq.jndi.*`)
   - Network JNDI: `com.swiftmq.jndi.v400.ContextImpl` (protocol v400)
   - Entry point: `InitialContextFactoryImpl`

2. **JMS Client** (`com.swiftmq.jms.*`)
   - Implementation: `com.swiftmq.jms.v750.*` (ConnectionImpl, SessionImpl, etc.)
   - Protocol: `com.swiftmq.jms.smqp.v750.*` (87 protocol message types)
   - Network: `com.swiftmq.net.client.*` (BlockingConnection, IntraVMConnection)

3. **CLI Admin** (`com.swiftmq.admin.cli.*`)
   - Main class: `CLI.java` (39KB orchestrator)
   - Management protocol: `com.swiftmq.mgmt.protocol.v750.*`
   - JLine 3.10.0 for terminal interaction

### Protocol Layering (JMS)

```
jakarta.jms (API)
    ↓
com.swiftmq.jms.v750 (JMS implementation)
    ↓
com.swiftmq.jms.smqp.v750 (SMQP protocol messages)
    ↓
com.swiftmq.net.client (TCP/IntraVM transport)
    ↓
Network Socket
```

### Request-Reply Pattern

Core communication pattern used throughout:
- `com.swiftmq.tools.requestreply` - Base infrastructure
- `Request`/`Reply` abstractions with correlation IDs
- `RequestRegistry` manages pending requests with timeouts
- Used by ConnectionImpl, SessionImpl, CLI management

### Key Design Patterns

**Factory Pattern:**
- `SMQPFactory` for protocol messages (Dumpable factory)
- `ConnectionFactoryImpl` with multiple reconnectors for failover
- Version-specific factories for protocol evolution

**Reconnection/Failover:**
- `Reconnector` interface (BlockingReconnector, IntraVMReconnector)
- `RecreatableConnection` and `Recreatable` for session state recovery
- Transparent reconnection with automatic consumer/producer recreation
- Multiple server endpoints configurable in connection factory

**Visitor Pattern:**
- `SMQPVisitor` and `SessionVisitorAdapter`
- Used for protocol message dispatching

### Important Package Details

**`com.swiftmq.tools.*`** - Foundational utilities (99 files):
- `collection/` - ConcurrentList, ConcurrentOrderedSet, RingBuffer
- `concurrent/` - Threading utilities, locks
- `queue/` - SingleProcessorQueue (ordered message delivery)
- `requestreply/` - Request-reply RPC infrastructure (18 files)
- `timer/` - TimerRegistry and scheduling
- `dump/` - Custom serialization (Dumpable, Dumpalizer)
- `util/` - DataStreamInputStream/DataStreamOutputStream
- `prop/` - SystemProperties, StructuredProperties

**`com.swiftmq.net.*`** - Network layer (25 files):
- `client/BlockingConnection` - TCP socket-based connection
- `client/IntraVMConnection` - Embedded router connections
- `client/Reconnector` - Connection recovery logic
- `SocketFactory*` - Plain and JSSE/SSL socket support

**`com.swiftmq.swiftlet.*`** - Server-side plugin framework:
- Defines Swiftlet base class (router plugins)
- Management, queue, auth, threadpool abstractions
- Used by router, but interfaces present in client for protocol compatibility

**`com.swiftmq.jms.springsupport.*`** - Spring integration (8 files):
- `PooledSession`, `PooledProducer`, `PooledConsumer`
- `SingleSharedConnectionFactory` - Spring-friendly connection factory
- Resource pooling for Spring container lifecycle

**`com.swiftmq.ms.artemis.*`** - Message Selector:
- Apache Artemis-based selector parsing and evaluation
- Supports strict and hyphenated selector dialects

### Versioning

Protocol versions are suffixed in package names:
- JNDI: v400
- JMS: v750 (current), older versions v400-v600 supported
- Management: v750

System property `swiftmq.smqp.version` controls protocol version negotiation.

### Threading Model

- `SingleProcessorQueue` ensures ordered message delivery per consumer
- `PoolManager` (`com.swiftmq.client.thread`) manages thread dispatch
- Heavy use of concurrent collections (ConcurrentHashMap, ConcurrentList)
- Lock-free collections preferred for performance

### XA Support

Full XA (distributed transactions) implementation:
- `XAResourceExtended`, `XidImpl` in `com.swiftmq.jms.v750`
- XA protocol v750 for two-phase commit
- Transaction coordination with ConnectionImpl as registry

## Git Flow Workflow

This project uses **git flow**:
- `develop` - Main development branch (default for PRs)
- `master` - Official releases only
- Create feature branches with `git flow feature start <name>`
- Never commit directly to develop or master

## License Header

All new files require Apache 2.0 license header at the top.

## Key Dependencies

- `jakarta.jms-api:3.1.0` - JMS specification
- `org.dom4j:2.1.3` - XML processing
- `org.jline:3.10.0` - CLI terminal support
- `org.magicwerk:brownies-collections:0.9.13` - Advanced collections

## Common Development Patterns

### Adding New Protocol Messages

1. Create Request/Reply pair in `com.swiftmq.jms.smqp.v750` (or appropriate protocol package)
2. Extend `Request`/`Reply` base classes from `com.swiftmq.tools.requestreply`
3. Implement `Dumpable` interface (accept/writeContent)
4. Register in `SMQPFactory` for serialization
5. Add visitor method in `SMQPVisitor` if needed
6. Implement handler in appropriate service (ConnectionImpl, SessionImpl, etc.)

### Handling Connection Failures

Connection failure recovery is automatic via `Reconnector`:
- Implement `Recreatable` interface for stateful objects (sessions, consumers)
- Override `recreate()` to restore state after reconnection
- Use `ReconnectListener` for application-level notifications
- `ConnectionFactoryImpl` accepts multiple server URLs for failover

### Protocol Serialization

Use `DataStreamOutputStream`/`DataStreamInputStream`:
```java
// Writing
public void writeContent(DataOutput out) throws IOException {
    out.writeInt(value);
    out.writeUTF(string);
}

// Reading
public void readContent(DataInput in) throws IOException {
    value = in.readInt();
    string = in.readUTF();
}
```

### Async Request Processing

```java
// In ConnectionImpl or SessionImpl (extends RequestServiceRegistry)
Request request = new SomeRequest(...);
request.setReplyHandler(new ReplyHandler() {
    public void handleReply(Reply reply) {
        // Process reply
    }
    public void handleException(Exception exception) {
        // Handle error
    }
});
requestRegistry.enqueue(request); // Non-blocking send
```

## Testing

No unit tests in this repository. Testing performed via:
- Integration tests in separate test repositories
- Consumer application testing
- Manual CLI testing

When adding new features, coordinate with maintainers for integration test coverage.
