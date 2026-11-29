package com.queueless.server;

import com.queueless.common.MessageProtocol;
import com.queueless.common.MessageProtocol.ProtocolException;
import com.queueless.common.MessageProtocol.Request;
import com.queueless.common.MessageProtocol.Response;
import com.queueless.queue.QueueRequestHandler;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.SocketChannel;
import java.nio.charset.StandardCharsets;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Manages the per-connection read buffer and frame reassembly for a single TCP client
 * connected through the Java NIO {@link NioServer}.
 *
 * <p>Because TCP is a byte stream, a single {@link SocketChannel#read(ByteBuffer)} call
 * may deliver a partial JSON frame, multiple frames, or anything in between. This class
 * accumulates raw bytes per connection and extracts complete newline-delimited ({@code '\n'})
 * UTF-8 frames as defined by {@link MessageProtocol#MESSAGE_DELIMITER}.</p>
 *
 * <p>Once a complete frame is detected, {@link #processFrame(SocketChannel, String)} dispatches
 * the JSON string to {@link RequestHandler} (backed by the server's shared
 * {@link QueueRequestHandler}). The resulting {@link Response} is serialized and written
 * back to the same channel.</p>
 *
 * <p><strong>Thread safety:</strong> Each {@code ClientHandler} instance is owned exclusively
 * by the single NIO selector thread and is never shared between threads.</p>
 *
 * @author Tharusha – Java NIO Central Server
 */
public class ClientHandler {

    private static final Logger LOGGER = Logger.getLogger(ClientHandler.class.getName());

    /** Maximum number of bytes allowed in a single accumulated frame (64 KiB). */
    private static final int MAX_BUFFER_BYTES = MessageProtocol.MAX_FRAME_SIZE_BYTES;

    /**
     * Raw byte buffer allocated once per connection and reused across reads.
     */
    private final ByteBuffer readBuffer = ByteBuffer.allocate(8_192);

    /**
     * Accumulation buffer that holds raw frame bytes between successive
     * {@link SocketChannel#read} calls until a {@code '\n'} delimiter is found.
     * Accumulating raw bytes ensures multi-byte UTF-8 characters split across
     * TCP packets are never corrupted before frame decoding.
     */
    private final ByteArrayOutputStream frameAccumulator = new ByteArrayOutputStream(512);

    /** Remote address string, used only for logging. */
    private final String remoteAddress;

    /** Optional server-bound queue request handler; falls back to {@link RequestHandler} shared handler if null. */
    private final QueueRequestHandler queueRequestHandler;

    /**
     * Constructs a {@code ClientHandler} for the given remote address using the default shared
     * {@link RequestHandler}.
     *
     * @param remoteAddress human-readable remote address string (for logging only)
     */
    public ClientHandler(String remoteAddress) {
        this(remoteAddress, null);
    }

    /**
     * Constructs a {@code ClientHandler} bound to a specific shared {@link QueueRequestHandler}.
     *
     * @param remoteAddress       human-readable remote address string (for logging only)
     * @param queueRequestHandler shared queue request handler for the owning {@link NioServer}
     */
    public ClientHandler(String remoteAddress, QueueRequestHandler queueRequestHandler) {
        this.remoteAddress = remoteAddress;
        this.queueRequestHandler = queueRequestHandler;
    }

    /**
     * Reads all currently available bytes from {@code channel}, accumulates them into
     * the internal byte buffer, and processes every complete newline-delimited frame found.
     *
     * @param channel the readable {@link SocketChannel} from which bytes are read
     * @return {@code false} if the remote end has closed the connection (EOF) or exceeded the
     *         maximum frame size; {@code true} otherwise
     * @throws IOException if an I/O error occurs during {@link SocketChannel#read}
     */
    public boolean handleRead(SocketChannel channel) throws IOException {
        readBuffer.clear();
        int bytesRead = channel.read(readBuffer);

        if (bytesRead == -1) {
            // Clean EOF — client has closed the connection
            LOGGER.info("[NIO] Client disconnected (EOF): " + remoteAddress);
            return false;
        }

        if (bytesRead == 0) {
            return true; // Nothing arrived yet — spurious wakeup
        }

        readBuffer.flip();
        while (readBuffer.hasRemaining()) {
            byte b = readBuffer.get();
            if (b == (byte) MessageProtocol.MESSAGE_DELIMITER) {
                byte[] frameBytes = frameAccumulator.toByteArray();
                frameAccumulator.reset();

                String frame = new String(frameBytes, StandardCharsets.UTF_8).trim();
                if (!frame.isEmpty()) {
                    processFrame(channel, frame);
                }
            } else {
                frameAccumulator.write(b);
                if (frameAccumulator.size() > MAX_BUFFER_BYTES) {
                    LOGGER.warning("[NIO] Frame buffer overflow from " + remoteAddress + " — closing connection");
                    frameAccumulator.reset();
                    return false;
                }
            }
        }

        return true;
    }

    /**
     * Deserializes a single JSON frame, dispatches it to {@link RequestHandler}, and
     * writes the resulting response back to the client channel.
     *
     * <p>Payload validation is performed inside {@link RequestHandler} / {@link QueueRequestHandler}
     * after envelope deserialization so that any validation error response preserves the client's
     * original {@code requestId}. If the JSON envelope itself is malformed and cannot be parsed,
     * an {@code ERROR} response with {@code requestId: "unknown"} is returned without crashing
     * the selector loop.</p>
     *
     * @param channel the channel to write the response to
     * @param json    a single complete, trimmed JSON request string (without the trailing {@code '\n'})
     * @throws IOException if writing the response to the channel fails
     */
    private void processFrame(SocketChannel channel, String json) throws IOException {
        LOGGER.fine("[NIO] Frame received from " + remoteAddress + ": " + json);

        Response response;
        Request request = null;
        try {
            request = MessageProtocol.deserializeRequest(json);
            response = RequestHandler.handle(request, queueRequestHandler);
        } catch (ProtocolException e) {
            LOGGER.warning("[NIO] Protocol error from " + remoteAddress + ": " + e.getMessage());
            String correlationId = request != null ? request.getRequestId() : "unknown";
            response = Response.error(correlationId, "Protocol error: " + e.getMessage());
        } catch (Exception e) {
            LOGGER.log(Level.SEVERE, "[NIO] Unexpected error processing frame from " + remoteAddress, e);
            String correlationId = request != null ? request.getRequestId() : "unknown";
            response = Response.error(correlationId, "Internal server error");
        }

        writeResponse(channel, response);
    }

    /**
     * Serializes {@code response} as a newline-delimited UTF-8 JSON frame and writes
     * the entire byte sequence to {@code channel}.
     *
     * @param channel  the channel to write to
     * @param response the response to serialize and send
     * @throws IOException if the write fails
     */
    private void writeResponse(SocketChannel channel, Response response) throws IOException {
        String framedJson = MessageProtocol.serializeFramedResponse(response);
        ByteBuffer outBuffer = ByteBuffer.wrap(framedJson.getBytes(StandardCharsets.UTF_8));

        // NIO write loop — a single write() may not send all bytes at once
        while (outBuffer.hasRemaining()) {
            channel.write(outBuffer);
        }

        LOGGER.fine("[NIO] Response sent to " + remoteAddress + ": " + framedJson.trim());
    }

    /**
     * Returns the remote address string associated with this handler (for logging/diagnostics).
     *
     * @return remote address string
     */
    public String getRemoteAddress() {
        return remoteAddress;
    }
}
