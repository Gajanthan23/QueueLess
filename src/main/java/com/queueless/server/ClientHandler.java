package com.queueless.server;

import com.queueless.common.MessageProtocol;
import com.queueless.common.MessageProtocol.ProtocolException;
import com.queueless.common.MessageProtocol.Request;
import com.queueless.common.MessageProtocol.Response;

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
 * accumulates raw bytes in an internal {@link StringBuilder} and extracts complete
 * newline-delimited ({@code '\n'}) frames as defined by {@link MessageProtocol#MESSAGE_DELIMITER}.</p>
 *
 * <p>Once a complete frame is detected, {@link #processFrame(SocketChannel, String)} dispatches
 * the JSON string to {@link RequestHandler}, which routes it to the queue management layer.
 * The resulting {@link Response} is serialised and written back to the same channel.</p>
 *
 * <p><strong>Thread safety:</strong> Each {@code ClientHandler} instance is owned exclusively
 * by the single NIO selector thread and is never shared between threads, so no synchronisation
 * is required at this level.</p>
 *
 * @author Tharusha – Java NIO Central Server
 */
public class ClientHandler {

    private static final Logger LOGGER = Logger.getLogger(ClientHandler.class.getName());

    /** Maximum number of bytes allowed in the per-client accumulation buffer (64 KiB). */
    private static final int MAX_BUFFER_BYTES = 65_536;

    /**
     * Raw byte buffer allocated once per connection and reused across reads.
     * Sized to hold the largest single NIO read that can reasonably arrive.
     */
    private final ByteBuffer readBuffer = ByteBuffer.allocate(8_192);

    /**
     * Accumulation buffer that holds partial frame bytes between successive
     * {@link SocketChannel#read} calls until a {@code '\n'} delimiter is found.
     */
    private final StringBuilder accumulator = new StringBuilder(512);

    /** Remote address string, used only for logging. */
    private final String remoteAddress;

    /**
     * Constructs a {@code ClientHandler} for the given remote address.
     *
     * @param remoteAddress human-readable remote address string (for logging only)
     */
    public ClientHandler(String remoteAddress) {
        this.remoteAddress = remoteAddress;
    }

    /**
     * Reads all currently available bytes from {@code channel}, accumulates them into
     * the internal buffer, and processes every complete newline-delimited frame found.
     *
     * @param channel the readable {@link SocketChannel} from which bytes are read
     * @return {@code false} if the remote end has closed the connection (EOF); {@code true} otherwise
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

        // Flip the buffer so we can drain it into the accumulator
        readBuffer.flip();
        byte[] raw = new byte[readBuffer.limit()];
        readBuffer.get(raw);
        String chunk = new String(raw, StandardCharsets.UTF_8);
        accumulator.append(chunk);

        // Guard against runaway / malicious clients
        if (accumulator.length() > MAX_BUFFER_BYTES) {
            LOGGER.warning("[NIO] Buffer overflow from " + remoteAddress + " — closing connection");
            return false;
        }

        // Extract and dispatch every complete frame
        int newlineIdx;
        while ((newlineIdx = accumulator.indexOf("\n")) >= 0) {
            String frame = accumulator.substring(0, newlineIdx).trim();
            accumulator.delete(0, newlineIdx + 1);

            if (!frame.isEmpty()) {
                processFrame(channel, frame);
            }
        }

        return true;
    }

    /**
     * Deserialises a single JSON frame, dispatches it to {@link RequestHandler}, and
     * writes the resulting response back to the client channel.
     *
     * <p>If the frame contains malformed JSON or fails protocol validation a
     * {@link MessageProtocol.ResponseStatus#ERROR ERROR} response is returned to the client
     * rather than crashing the selector loop.</p>
     *
     * @param channel the channel to write the response to
     * @param json    a single complete, trimmed JSON request string (without the trailing {@code '\n'})
     * @throws IOException if writing the response to the channel fails
     */
    private void processFrame(SocketChannel channel, String json) throws IOException {
        LOGGER.fine("[NIO] Frame received from " + remoteAddress + ": " + json);

        Response response;
        try {
            Request request = MessageProtocol.deserializeRequest(json);
            MessageProtocol.validateRequestPayload(request);
            response = RequestHandler.handle(request);
        } catch (ProtocolException e) {
            LOGGER.warning("[NIO] Protocol error from " + remoteAddress + ": " + e.getMessage());
            // We don't have a real requestId here — use "unknown" as the correlation ID
            response = Response.error("unknown", "Protocol error: " + e.getMessage());
        } catch (Exception e) {
            LOGGER.log(Level.SEVERE, "[NIO] Unexpected error processing frame from " + remoteAddress, e);
            response = Response.error("unknown", "Internal server error");
        }

        writeResponse(channel, response);
    }

    /**
     * Serialises {@code response} as a newline-delimited UTF-8 JSON frame and writes
     * the entire byte sequence to {@code channel}.
     *
     * @param channel  the channel to write to
     * @param response the response to serialise and send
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

