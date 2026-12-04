package com.lang.source;

import static com.lang.source.SourceErrorCode.*;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.channels.Channels;
import java.nio.channels.ReadableByteChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;

import com.lang.codepoint.Codepoint;
import com.lang.codepoint.CodepointStream;
import com.lang.unit.CompilationUnit;
import com.lang.util.Diagnostic;

public class Source extends CodepointStream {

    private static final int BUFFER_SIZE = 8192;

    private final ReadableByteChannel channel;
    private final long length;
    private final ByteBuffer buffer;
    private final CompilationUnit unit;

    private long currentByteOffset = 0;
    private boolean eofReached = false;

    private Source(InputStream inputStream, long length, CompilationUnit unit) {
        super(10);
        this.channel = Channels.newChannel(inputStream);
        this.length = length;
        this.unit = unit;
        this.buffer = ByteBuffer.allocate(BUFFER_SIZE);
        buffer.flip();
    }

    public static Source fromString(String code, CompilationUnit unit) {
        byte[] bytes = code.getBytes(StandardCharsets.UTF_8);
        return new Source(new ByteArrayInputStream(bytes), bytes.length, unit);
    }

    public static Source fromBytes(byte[] bytes, CompilationUnit unit) { return new Source(new ByteArrayInputStream(bytes), bytes.length, unit); }

    public static Source fromStream(InputStream inputStream, long length, CompilationUnit unit) { return new Source(inputStream, length, unit); }

    public static Source fromFile(Path path, CompilationUnit unit) throws IOException {
        return new Source(Files.newInputStream(path, StandardOpenOption.READ), Files.size(path), unit);
    }

    private int read() {
        if (!ensureBytesAvailable(1)) {
            return -1;
        }
        currentByteOffset++;
        return Byte.toUnsignedInt(buffer.get());
    }

    private int read(byte[] out) {
        if (out == null) {
            throw new NullPointerException("out");
        }
        if (out.length == 0) {
            return 0;
        }

        ensureBytesAvailable(out.length);
        int bytesRead = Math.min(out.length, buffer.remaining());
        if (bytesRead == 0) {
            return -1;
        }

        buffer.get(out, 0, bytesRead);
        currentByteOffset += bytesRead;
        return bytesRead;
    }

    private void unread(int count) {
        if (count < 0 || count > buffer.position()) {
            throw new IllegalArgumentException("count exceeds bytes read from the buffer");
        }

        buffer.position(buffer.position() - count);
        currentByteOffset -= count;
    }

    private void err(SourceErrorCode code, long byteOffset, Object... args) {
        if (unit == null) return;
        unit.addDiagnostic(TAG, Diagnostic.error(null,
                code.format(args) + " [byte " + byteOffset + "]"));
    }

    private void warn(SourceErrorCode code, long byteOffset, Object... args) {
        if (unit == null) return;
        unit.addDiagnostic(TAG, Diagnostic.warning(null,
                code.format(args) + " [byte " + byteOffset + "]"));
    }

    private void fillBuffer() {
        try {
            buffer.compact();
            int maxRead = buffer.remaining();
            if (length >= 0) {
                long remaining = length - currentByteOffset;
                if (remaining <= 0) {
                    buffer.flip();
                    eofReached = true;
                    return;
                }
                if (remaining < maxRead) { maxRead = (int) remaining; }
            }
            buffer.limit(buffer.position() + maxRead);
            int read = channel.read(buffer);
            buffer.flip();
            if (read == -1) { eofReached = true; }
        } catch (IOException e) {
            buffer.limit(0);
            eofReached = true;
        }
    }

    private boolean ensureBytesAvailable(int needed) {
        if (buffer.remaining() >= needed) { return true; }
        if (length >= 0 && currentByteOffset + needed > length) { return false; }
        while (!eofReached && buffer.remaining() < needed) {
            int previousRemaining = buffer.remaining();
            fillBuffer();
            if (buffer.remaining() <= previousRemaining) {
                break;
            }
        }
        return buffer.remaining() >= needed;
    }

    @Override
    protected int fetchNext() {
        while (true) {
            if (length >= 0 && currentByteOffset >= length) { return Codepoint.EOF; }

            long byteOffset = currentByteOffset;
            int firstByte = read();
            if (firstByte == -1) { return Codepoint.EOF; }
            int width = Codepoint.width((byte) firstByte);

            if (width == 0) {
                err(INVALID_LEADING_BYTE, byteOffset);
                continue;
            }

            byte[] continuation = new byte[width - 1];
            int continuationRead = read(continuation);
            if (continuationRead != continuation.length) {
                err(TRUNCATED_SEQUENCE, byteOffset);
                return Codepoint.EOF;
            }

            int codepoint = firstByte;
            boolean invalid = false;

            if (width > 1) {
                int mask = Codepoint.mask(width);
                codepoint = (firstByte & mask) << (6 * (width - 1));

                for (int i = 0; i < continuation.length; i++) {
                    byte b = continuation[i];
                    if (!Codepoint.isContinuation(b)) {
                        invalid = true;
                        break;
                    }
                    codepoint |= (b & 0x3F) << (6 * (width - 2 - i));
                }
            }

            if (invalid) {
                err(INVALID_CONTINUATION, byteOffset);
                unread(continuation.length);
                continue;
            }

            int minValue = Codepoint.minValue(width);

            if (codepoint < minValue) {
                err(OVERLONG_ENCODING, byteOffset);
                continue;
            }

            if (Codepoint.isSurrogate(codepoint)) {
                err(SURROGATE_CODEPOINT, byteOffset, codepoint);
                continue;
            }

            if (!Codepoint.isValid(codepoint)) {
                err(OUT_OF_RANGE_CODEPOINT, byteOffset, codepoint);
                continue;
            }

            if (codepoint == 0xFEFF && byteOffset == 0) {
                warn(BOM_PRESENT, byteOffset);
                continue;
            }

            if (codepoint == Codepoint.EMPTY) {
                warn(NULL_BYTE, byteOffset);
            } else if (codepoint < 0x20 && !Codepoint.isWhitespace(codepoint)) {
                warn(CONTROL_CHARACTER, byteOffset, codepoint);
            } else if (codepoint == 0xFFFD) { warn(REPLACEMENT_CHARACTER, byteOffset); }

            return codepoint;
        }
    }

    @Override
    public void close() throws IOException { channel.close(); }
}