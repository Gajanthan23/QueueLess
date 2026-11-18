package com.queueless.server;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.channels.SelectionKey;
import java.nio.channels.Selector;
import java.nio.channels.ServerSocketChannel;
import java.nio.channels.SocketChannel;
import java.util.Iterator;
import java.util.Map;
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
 * <h2>Per-connection state</h2>
 * <p>Each accepted {@link SocketChannel} is paired with a {@link ClientHandler} stored in
 * {@link #handlers}. The handler owns the per-client accumulation buffer that handles TCP
 * stream fragmentation (a single read may deliver a partial JSON frame, or multiple
 * concatenated frames). See {@link ClientHandler} for details.</p>
 *
 * <h2>Thread model</h2>
 * <p>The selector loop runs on whatever thread calls {@link #start()}. That thread is
 * typically the application's main thread. The volatile {@link #running} flag allows
 * another thread (e.g. a shutdown hook) to call {@link #stop()} safely.</p>
 *
 * <h2>Integration points for other team members</h2>
 * <ul>
 *   <li><strong>Madhushan (Queue Management):</strong> {@link RequestHandler} has TODO stubs
 *       that must be replaced with real {@code QueueManager} calls once merged.</li>
 *   <li><strong>Dehami (Multicast):</strong> A hook comment inside
 *       {@link RequestHandler#handleCallNextToken} marks where to trigger the multicast
 *       announcer after {@code CALL_NEXT_TOKEN} is processed.</li>
 *   <li><strong>Umesha (UDP Discovery):</strong> A {@code UdpDiscoveryResponder} thread
 *       is started from {@link QueueLessServer#main} alongside this server. This class
 *       only manages TCP.</li>
 * </ul>
 *
 * @author Tharusha – Java NIO Central Server
 */
public class NioServer {

    private static final Logger LOGGER = Logger.getLogger(NioServer.class.getName());

    /** TCP port on which the central server listens. Agreed by the team: {@code 9090}. */
    public static final int DEFAULT_TCP_PORT = 9090;

    private final int port;

    /** The NIO selector that monitors all registered channels for I/O readiness. */
    private Selector selector;

    /** The server-side channel that accepts incoming TCP connections. */
    private ServerSocketChannel serverChannel;

    /**
     * Per-connection handlers, keyed by {@link SocketChannel}.
     * <p>{@link ConcurrentHashMap} is used because {@link #stop()} may be called from a
     * different thread (e.g. a JVM shutdown hook), and reading {@code handlers.size()} from
     * a monitoring thread must be safe. The selector loop itself is single-threaded.</p>
     */
    private final Map<SocketChannel, ClientHandler> handlers = new ConcurrentHashMap<>();

    /** Set to {@code false} by {@link #stop()} to break the selector loop gracefully. */
    private volatile boolean running = false;

    /**
     * Creates an {@code NioServer} bound to the default TCP port ({@value #DEFAULT_TCP_PORT}).
     */
    public NioServer() {
        this(DEFAULT_TCP_PORT);
    }

    /**
     * Creates an {@code NioServer} bound to a specific TCP port.
     *
     * @param port TCP port to listen on (1–65535)
     */
    public NioServer(int port) {
        if (port < 1 || port > 65535) {
            throw new IllegalArgumentException("TCP port must be in range 1–65535, got: " + port);
        }
        this.port = port;
    }

    /**
     * Opens the {@link ServerSocketChannel}, registers it with a new {@link Selector}, and
     * enters the blocking selector event loop.
     *
     * <p>This method blocks until {@link #stop()} is called from another thread or an
     * unrecoverable I/O error occurs.</p>
     *
     * @throws IOException if the server channel or selector cannot be opened
     */
    public void start() throws IOException {
        selector      = Selector.open();
        serverChannel = ServerSocketChannel.open();

        // Non-blocking is mandatory for NIO selectors
        serverChannel.configureBlocking(false);
        serverChannel.bind(new InetSocketAddress(port));

        // Register to receive OP_ACCEPT events
        serverChannel.register(selector, SelectionKey.OP_ACCEPT);

        running = true;
        LOGGER.info("[NIO Server] QueueLess NIO server started — listening on port " + port);

        runEventLoop();
    }

    /**
     * The main NIO selector event loop.
     *
     * <p>Calls {@link Selector#select()} (blocking) to wait for I/O events, then
     * iterates the selected-key set and dispatches each ready event to the appropriate
     * handler method. The loop exits when {@link #running} becomes {@code false}.</p>
     */
    private void runEventLoop() {
        while (running) {
            try {
                // Block until at least one channel is ready, or wakeup() is called
                int readyCount = selector.select();

                if (!running) {
                    break; // stop() called while blocked in select()
                }

                if (readyCount == 0) {
                    continue; // Spurious wakeup or wakeup() triggered by stop()
                }

                Iterator<SelectionKey> selectedKeys = selector.selectedKeys().iterator();
                while (selectedKeys.hasNext()) {
                    SelectionKey key = selectedKeys.next();
                    selectedKeys.remove(); // mandatory: prevent re-processing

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
                // If !running, the error is expected (selector closed by stop())
            }
        }

        LOGGER.info("[NIO Server] Event loop terminated.");
    }

    /**
     * Accepts a new incoming TCP connection and registers it with the selector for reading.
     *
     * <p>A {@link ClientHandler} is created for the new channel and stored in
     * {@link #handlers} so that subsequent {@code OP_READ} events can find it.</p>
     *
     * @param key the {@link SelectionKey} whose channel is ready to accept
     */
    private void handleAccept(SelectionKey key) {
        try {
            ServerSocketChannel server = (ServerSocketChannel) key.channel();
            SocketChannel client = server.accept();

            if (client == null) {
                return; // accept() returned null — spurious wakeup
            }

            client.configureBlocking(false);
            client.register(selector, SelectionKey.OP_READ);

            String remoteAddress = safeRemoteAddress(client);
            handlers.put(client, new ClientHandler(remoteAddress));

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
     * <p>If the channel has reached EOF (client disconnected) or an I/O error occurs,
     * the connection is closed and its resources are cleaned up.</p>
     *
     * @param key the {@link SelectionKey} whose channel is ready to read
     */
    private void handleRead(SelectionKey key) {
        SocketChannel client = (SocketChannel) key.channel();
        ClientHandler handler = handlers.get(client);

        if (handler == null) {
            // Should never happen, but be defensive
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
     *
     * @param key    the key to cancel
     * @param client the channel to close
     */
    private void closeChannel(SelectionKey key, SocketChannel client) {
        key.cancel();
        handlers.remove(client);
        try {
            client.close();
        } catch (IOException ignored) {
            // Best-effort close — nothing to propagate
        }
        LOGGER.info("[NIO] Connection closed. Remaining connections: " + handlers.size());
    }

    /**
     * Signals the event loop to stop, unblocks the selector, and closes server resources.
     *
     * <p>Safe to call from any thread.</p>
     */
    public void stop() {
        running = false;
        if (selector != null) {
            selector.wakeup(); // unblock select() so the loop can exit
        }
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

    /**
     * Returns {@code true} if the server is currently running (event loop active).
     *
     * @return {@code true} if running
     */
    public boolean isRunning() {
        return running;
    }

    /**
     * Returns the number of currently connected clients.
     *
     * @return active connection count
     */
    public int getConnectionCount() {
        return handlers.size();
    }

    /**
     * Returns the TCP port this server is (or will be) listening on.
     *
     * @return configured TCP port
     */
    public int getPort() {
        return port;
    }

    // ─────────────────────────────────────────────────────────────────────────────
    // Utility
    // ─────────────────────────────────────────────────────────────────────────────

    /**
     * Returns the remote address of {@code channel} as a string without throwing.
     *
     * @param channel the channel to query
     * @return remote address string, or {@code "unknown"} if unavailable
     */
    private static String safeRemoteAddress(SocketChannel channel) {
        try {
            return String.valueOf(channel.getRemoteAddress());
        } catch (IOException e) {
            return "unknown";
        }
    }
}

