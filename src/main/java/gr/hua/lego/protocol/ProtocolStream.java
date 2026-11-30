package gr.hua.lego.protocol;

import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.EOFException;
import java.io.IOException;
import java.nio.charset.StandardCharsets;

/**
 * Low-level socket stream helpers.
 * Reads single-byte UTF-8 lines up to '\n' so no stream pre-buffering
 * eats binary payload bytes.
 */
public final class ProtocolStream {

    private ProtocolStream() {}

    /**
     * Reads a UTF-8 text line terminated by '\n' (handling optional '\r')
     * without buffering beyond the newline character.
     */
    public static String readLine(DataInputStream in) throws IOException {
        ByteArrayOutputStream buffer = new ByteArrayOutputStream();
        int b;
        while ((b = in.read()) != -1) {
            if (b == '\n') {
                break;
            }
            if (b != '\r') {
                buffer.write(b);
            }
        }
        if (b == -1 && buffer.size() == 0) {
            throw new EOFException("Connection closed by peer");
        }
        return buffer.toString(StandardCharsets.UTF_8);
    }

    /**
     * Writes a UTF-8 string line terminated by '\n'.
     */
    public static void writeLine(DataOutputStream out, String line) throws IOException {
        byte[] bytes = (line + "\n").getBytes(StandardCharsets.UTF_8);
        out.write(bytes);
        out.flush();
    }

    /**
     * Reads exact byte payload from the stream.
     */
    public static byte[] readPayload(DataInputStream in, int length) throws IOException {
        byte[] payload = new byte[length];
        in.readFully(payload);
        return payload;
    }

    /**
     * Writes raw binary payload.
     */
    public static void writePayload(DataOutputStream out, byte[] payload) throws IOException {
        out.write(payload);
        out.flush();
    }
}
