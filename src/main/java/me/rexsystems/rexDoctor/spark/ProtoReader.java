package me.rexsystems.rexDoctor.spark;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.List;

/**
 * Reads the protobuf wire format, just enough of it for spark's files.
 */
final class ProtoReader {

    private static final int VARINT = 0;
    private static final int FIXED64 = 1;
    private static final int BYTES = 2;
    private static final int FIXED32 = 5;

    private final ByteBuffer data;
    private int wireType;

    ProtoReader(byte[] bytes) {
        this(ByteBuffer.wrap(bytes));
    }

    private ProtoReader(ByteBuffer data) {
        this.data = data.order(ByteOrder.LITTLE_ENDIAN);
    }

    /**
     * Moves to the next field.
     *
     * @return its number, or 0 at the end of the message
     */
    int next() throws IOException {
        if (!data.hasRemaining()) {
            return 0;
        }
        long tag = varint();
        wireType = (int) (tag & 7);
        int field = (int) (tag >>> 3);
        if (field == 0) {
            throw new IOException("This is not a spark profile");
        }
        return field;
    }

    ProtoReader message() throws IOException {
        return new ProtoReader(slice());
    }

    String string() throws IOException {
        return StandardCharsets.UTF_8.decode(slice()).toString();
    }

    long number() throws IOException {
        expect(VARINT);
        return varint();
    }

    double decimal() throws IOException {
        expect(FIXED64);
        need(8);
        return data.getDouble();
    }

    /**
     * Repeated numbers are usually packed into one field, but single values are allowed too.
     */
    void decimals(List<Double> into) throws IOException {
        if (wireType == FIXED64) {
            into.add(decimal());
            return;
        }
        ByteBuffer packed = slice().order(ByteOrder.LITTLE_ENDIAN);
        while (packed.remaining() >= 8) {
            into.add(packed.getDouble());
        }
    }

    void numbers(List<Integer> into) throws IOException {
        if (wireType == VARINT) {
            into.add((int) varint());
            return;
        }
        ProtoReader packed = new ProtoReader(slice());
        while (packed.data.hasRemaining()) {
            into.add((int) packed.varint());
        }
    }

    String[] mapEntry() throws IOException {
        ProtoReader entry = message();
        String[] pair = {"", ""};
        for (int field = entry.next(); field != 0; field = entry.next()) {
            if (field == 1 || field == 2) {
                pair[field - 1] = entry.string();
            } else {
                entry.skip();
            }
        }
        return pair;
    }

    void skip() throws IOException {
        switch (wireType) {
            case VARINT -> varint();
            case FIXED64 -> advance(8);
            case BYTES -> slice();
            case FIXED32 -> advance(4);
            default -> throw new IOException("This is not a spark profile");
        }
    }

    private ByteBuffer slice() throws IOException {
        expect(BYTES);
        long length = varint();
        if (length < 0 || length > data.remaining()) {
            throw new IOException("The spark profile is cut off");
        }
        ByteBuffer slice = data.slice(data.position(), (int) length);
        data.position(data.position() + (int) length);
        return slice;
    }

    private void advance(int bytes) throws IOException {
        need(bytes);
        data.position(data.position() + bytes);
    }

    private void need(int bytes) throws IOException {
        if (data.remaining() < bytes) {
            throw new IOException("The spark profile is cut off");
        }
    }

    private void expect(int type) throws IOException {
        if (wireType != type) {
            throw new IOException("This is not a spark profile");
        }
    }

    private long varint() throws IOException {
        long value = 0;
        for (int shift = 0; shift < 64; shift += 7) {
            need(1);
            byte part = data.get();
            value |= (long) (part & 0x7F) << shift;
            if (part >= 0) {
                return value;
            }
        }
        throw new IOException("This is not a spark profile");
    }

}
