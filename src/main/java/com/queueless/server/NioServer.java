package com.queueless.server;

import com.queueless.queue.QueueManager;
import com.queueless.queue.QueueRequestHandler;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.channels.SelectionKey;
import java.nio.channels.Selector;
import java.nio.channels.ServerSocketChannel;
import java.nio.channels.SocketChannel;
import java.util.Iterator;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Java NIO central TCP server for the QueueLess system.
 *
 * <h2>Architecture</h2>
 * <p>A single OS thread runs a {@link Selector}-based event loop that multiplexes I/O across
 * <em>all</em> connected clients without blocking. This is the Java NIO demonstration
 * required by the assignment:</p>
 *
 * <pre>{@code
 *  ServerSocketChannel (OP_ACCEPT, port 9090)
 *          │
 *          ▼
 *      Selector  ◄── all channels register here
 *          │
 *          ├── OP_ACCEPT  → accept new SocketChannel, register OP_READ, create ClientHandler
 *          └── OP_READ    → delegate to ClientHandler.handleRead()
 * }</pre>
 *
 * <h2>Queue Manager Lifecycle</h2>
 * <p>Each {@code NioServer} instance owns a single shared {@link QueueManager} and
 * {@link QueueRequestHandler} for the entire lifetime of the server. All connected
 * customer and staff clients interact with this shared queue state.</p>
 *
 * @author Tharusha – Java NIO Central Server
 */
public class NioServer {

    private static final Logger LOGGER = Logger.getLogger(NioServer.class.getName());

    /** TCP port on which the central server listens. Agreed by the team: {@code 9090}. */
    public static final int DEFAULT_TCP_PORT = 9090;

    private final int port;
    private final QueueManager queueManager;
    private final QueueRequestHandler queueRequestHandler;

    /** The NIO selector that monitors all registered channels for I/O readiness. */
    private Selector selector;

    /** The server-side channel that accepts incoming TCP connections. */
    private ServerSocketChannel serverChannel;

    /**
     * Per-connection handlers, keyed by {@link SocketChannel}.
     */
    private final Map<SocketChannel, ClientHandler> handlers = new ConcurrentHashMap<>();

    /** Set to {@code false} by {@link #stop()} to break the selector loop gracefully. */
    private volatile boolean running = false;

    /**
     * Creates an {@code NioServer} bound to the default TCP port ({@value #DEFAULT_TCP_PORT})
     * with a default shared {@link QueueManager}.
     */
    public NioServer() {
        this(DEFAULT_TCP_PORT);
    }

    /**
     * Creates an {@code NioServer} bound to a specific TCP port with a default shared
     * {@link QueueManager}.
     *
     * @param port TCP port to listen on (1–65535)
     */
    public NioServer(int port) {
        this(port, RequestHandler.createDefaultQueueManager());
    }

    /**
     * Creates an {@code NioServer} bound to a specific TCP port and backed by the provided
     * shared {@link QueueManager}.
     *
     * @param port         TCP port to listen on (1–65535)
     * @param queueManager shared queue manager for the lifetime of this server
     */
    public NioServer(int port, QueueManager queueManager) {
        if (port < 1 || port > 65535) {
            throw new IllegalArgumentException("TCP port must be in range 1–65535, got: " + port);
        }
        this.port = port;
        this.queueManager = Objects.requireNonNull(queueManager, "queueManager cannot be null");
        this.queueRequestHandler = new QueueRequestHandler(queueManager);
        RequestHandler.configure(queueManager);
    }

    /**
     * Opens the {@link Selector} and binds the non-blocking {@link ServerSocketChannel}
     * to the configured TCP port without entering the event loop yet.
     *
     * <p>Calling {@link #bind()} before {@link #start()} allows {@link QueueLessServer}
     * to inspect {@link #getBoundPort()} and pass the actual bound TCP port to
     * {@link com.queueless.network.discovery.DiscoveryServer}.</p>
     *
     * @return the actual bound local TCP port
     * @throws IOException if the selector or server channel cannot be opened or bound
     */
    public synchronized int bind() throws IOException {
        if (serverChannel != null && serverChannel.isOpen() && serverChannel.socket().isBound()) {
            return serverChannel.socket().getLocalPort();
        }
        selector      = Selector.open();
        serverChannel = ServerSocketChannel.open();

        // Non-blocking is mandatory for NIO selectors
        serverChannel.configureBlocking(false);
        serverChannel.bind(new InetSocketAddress(port));

        // Register to receive OP_ACCEPT events
        serverChannel.register(selector, SelectionKey.OP_ACCEPT);
        return serverChannel.socket().getLocalPort();
    }

    /**
     * Opens the {@link ServerSocketChannel} (if not already bound via {@link #bind()}),
     * registers it with the {@link Selector}, and enters the blocking selector event loop.
     *
     * <p>This method blocks until {@link #stop()} is called from another thread or an
     * unrecoverable I/O error occurs.</p>
     *
     * @throws IOException if the server channel or selector cannot be opened
     */
    public void start() throws IOException {
        int actualBoundPort = bind();
        running = true;
        LOGGER.info("[NIO Server] QueueLess NIO server started — listening on port " + actualBoundPort);

        runEventLoop();
    }

    /**
     * The main NIO selector event loop.
     */
    private void runEventLoop() {
        while (running) {
            try {
                int readyCount = selector.select();

                if (!running) {
                    break;
                }

                if (readyCount == 0) {
                    continue;
                }

                Iterator<SelectionKey> selectedKeys = selector.selectedKeys().iterator();
                while (selectedKeys.hasNext()) {
                    SelectionKey key = selectedKeys.next();
                    selectedKeys.remove();

                    if (!key.isValid()) {
                        continue;
                    }

                    if (key.isAcceptable()) {
                        handleAccept(key);
                    } else if (key.isReadable()) {
                        handleRead(key);
                    }
                }

            } catch (IOException e) {
                if (running) {
                    LOGGER.log(Level.SEVERE, "[NIO Server] Selector error", e);
                }
            }
        }

        LOGGER.info("[NIO Server] Event loop terminated.");
    }

    /**
     * Accepts a new incoming TCP connection and registers it with the selector for reading.
     *
     * @param key the {@link SelectionKey} whose channel is ready to accept
     */
    private void handleAccept(SelectionKey key) {
        try {
            ServerSocketChannel server = (ServerSocketChannel) key.channel();
            SocketChannel client = server.accept();

            if (client == null) {
                return;
            }

            client.configureBlocking(false);
            client.register(selector, SelectionKey.OP_READ);

            String remoteAddress = safeRemoteAddress(client);
            handlers.put(client, new ClientHandler(remoteAddress, queueRequestHandler));

            LOGGER.info("[NIO] Client connected: " + remoteAddress
                    + " | total connections: " + handlers.size());

        } catch (IOException e) {
            LOGGER.log(Level.WARNING, "[NIO] Failed to accept connection", e);
        }
    }

    /**
     * Reads available bytes from a connected client channel and delegates frame processing
     * to its {@link ClientHandler}.
     *
     * @param key the {@link SelectionKey} whose channel is ready to read
     */
    private void handleRead(SelectionKey key) {
        SocketChannel client = (SocketChannel) key.channel();
        ClientHandler handler = handlers.get(client);

        if (handler == null) {
            LOGGER.warning("[NIO] No handler found for channel — closing");
            closeChannel(key, client);
            return;
        }

        try {
            boolean keepAlive = handler.handleRead(client);
            if (!keepAlive) {
                closeChannel(key, client);
            }
        } catch (IOException e) {
            LOGGER.warning("[NIO] I/O error reading from " + handler.getRemoteAddress()
                    + ": " + e.getMessage());
            closeChannel(key, client);
        }
    }

    /**
     * Cancels the {@link SelectionKey}, closes the {@link SocketChannel}, and removes
     * the associated {@link ClientHandler} from the registry.
     */
    private void closeChannel(SelectionKey key, SocketChannel client) {
        key.cancel();
        handlers.remove(client);
        try {
            client.close();
        } catch (IOException ignored) {
            // Best-effort close
        }
        LOGGER.info("[NIO] Connection closed. Remaining connections: " + handlers.size());
    }

    /**
     * Signals the event loop to stop, unblocks the selector, and closes server resources.
     */
    public void stop() {
        running = false;
        if (selector != null) {
            selector.wakeup();
        }
        for (SocketChannel clientChannel : handlers.keySet()) {
            try {
                clientChannel.close();
            } catch (IOException ignored) {
            }
        }
        handlers.clear();
        try {
            if (serverChannel != null && serverChannel.isOpen()) {
                serverChannel.close();
            }
        } catch (IOException e) {
            LOGGER.log(Level.WARNING, "[NIO Server] Error closing server channel", e);
        }
        try {
            if (selector != null && selector.isOpen()) {
                selector.close();
            }
        } catch (IOException e) {
            LOGGER.log(Level.WARNING, "[NIO Server] Error closing selector", e);
        }
        LOGGER.info("[NIO Server] Server stopped.");
    }

    public boolean isRunning() {
        return running;
    }

    public int getConnectionCount() {
        return handlers.size();
    }

    public int getPort() {
        return port;
    }

    /**
     * Returns the actual TCP port bound by the underlying {@link ServerSocketChannel},
     * or the configured port if the channel has not been bound yet.
     *
     * @return actual bound TCP port
     */
    public int getBoundPort() {
        if (serverChannel != null && serverChannel.isOpen() && serverChannel.socket().isBound()) {
            return serverChannel.socket().getLocalPort();
        }
        return port;
    }

    /**
     * Returns the shared {@link QueueManager} instance backing this NIO server.
     *
     * @return shared queue manager
     */
    public QueueManager getQueueManager() {
        return queueManager;
    }

    /**
     * Returns the shared {@link QueueRequestHandler} instance backing this NIO server.
     *
     * @return shared queue request handler
     */
    public QueueRequestHandler getQueueRequestHandler() {
        return queueRequestHandler;
    }

    private static String safeRemoteAddress(SocketChannel channel) {
        try {
            return String.valueOf(channel.getRemoteAddress());
        } catch (IOException e) {
            return "unknown";
        }
    }
}
