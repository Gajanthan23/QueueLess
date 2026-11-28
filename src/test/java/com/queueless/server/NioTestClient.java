package com.queueless.server;

import com.queueless.common.MessageProtocol;
import com.queueless.common.MessageProtocol.FrameReader;
import com.queueless.common.MessageProtocol.Request;
import com.queueless.common.MessageProtocol.RequestType;
import com.queueless.common.MessageProtocol.Response;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;

/**
 * Lightweight synchronous TCP client used exclusively in NIO server integration tests.
 *
 * <p>Wraps a plain blocking {@link Socket} (intentionally <em>not</em> NIO) so that test
 * code can send framed JSON requests and read framed JSON responses in a straightforward
 * sequential style, without dealing with channels or selectors in the test layer.</p>
 *
 * <p>This class lives in the test source tree and is never packaged into the production JAR.</p>
 *
 * @author Tharusha – Java NIO Central Server (test support)
 */
public class NioTestClient implements AutoCloseable {

    private final Socket socket;
    private final OutputStream out;
    private final FrameReader frameReader;

    /**
     * Opens a blocking TCP connection to the given host and port.
     *
     * @param host server host
     * @param port server port
     * @throws IOException if the connection fails
     */
    public NioTestClient(String host, int port) throws IOException {
        socket = new Socket();
        socket.connect(new InetSocketAddress(host, port), 3_000);
        socket.setSoTimeout(3_000);
        out = socket.getOutputStream();
        InputStream in = socket.getInputStream();
        frameReader = new FrameReader(in);
    }

    /**
     * Sends {@code request} as a newline-delimited JSON frame and returns the parsed response.
     *
     * @param request the request to send
     * @return the server's response
     * @throws IOException if a network or framing error occurs
     */
    public Response sendRequest(Request request) throws IOException {
        String json = MessageProtocol.serializeRequest(request);
        String framed = json + "\n";
        out.write(framed.getBytes(StandardCharsets.UTF_8));
        out.flush();

        String rawResponse = frameReader.readFrame();
        if (rawResponse == null) {
            throw new IOException("Server closed connection before responding");
        }
        return MessageProtocol.deserializeResponse(rawResponse);
    }

    /**
     * Sends a {@link RequestType#PING} request and returns the response.
     *
     * @return the PONG response
     * @throws IOException if a network error occurs
     */
    public Response ping() throws IOException {
        return sendRequest(new Request(RequestType.PING, null));
    }

    /**
     * Sends raw bytes directly to the server without any framing (for error-path tests).
     *
     * @param raw bytes to send
     * @throws IOException if the write fails
     */
    public void sendRaw(byte[] raw) throws IOException {
        out.write(raw);
        out.flush();
    }

    /**
     * Reads and returns the next framed response from the server.
     *
     * @return the raw (unframed) response JSON string
     * @throws IOException if a framing or I/O error occurs
     */
    public String readRawFrame() throws IOException {
        return frameReader.readFrame();
    }

    @Override
    public void close() {
        try {
            socket.close();
        } catch (IOException ignored) {
        }
    }
}

