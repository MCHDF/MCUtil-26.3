package moe.mchdf.util.nbt;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInput;
import java.io.DataInputStream;
import java.io.DataOutput;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;

/**
 * Minimal, lossless reader/writer for gzip-compressed NBT (player .dat files, item bytes).
 * Compounds are {@code Map<String, Object>}, lists are {@link NbtList}, and the rest map to
 * Byte, Short, Integer, Long, Float, Double, byte[], String, int[] and long[].
 */
public final class Nbt {

    public record NbtList(byte elementType, List<Object> values) {
    }

    private static final byte END = 0, BYTE = 1, SHORT = 2, INT = 3, LONG = 4, FLOAT = 5, DOUBLE = 6,
            BYTE_ARRAY = 7, STRING = 8, LIST = 9, COMPOUND = 10, INT_ARRAY = 11, LONG_ARRAY = 12;

    private Nbt() {
    }

    public static Map<String, Object> readCompressed(byte[] data) throws IOException {
        return readCompressed(new ByteArrayInputStream(data));
    }

    public static Map<String, Object> readCompressed(InputStream in) throws IOException {
        DataInputStream data = new DataInputStream(new GZIPInputStream(in));
        byte type = data.readByte();
        if (type != COMPOUND) {
            throw new IOException("Root tag is not a compound: " + type);
        }
        data.readUTF(); // root name
        return readCompound(data);
    }

    public static byte[] writeCompressed(Map<String, Object> root) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        writeCompressed(root, bytes);
        return bytes.toByteArray();
    }

    public static void writeCompressed(Map<String, Object> root, OutputStream out) throws IOException {
        try (DataOutputStream data = new DataOutputStream(new GZIPOutputStream(out))) {
            data.writeByte(COMPOUND);
            data.writeUTF("");
            writeCompound(data, root);
        }
    }

    private static Map<String, Object> readCompound(DataInput in) throws IOException {
        Map<String, Object> map = new LinkedHashMap<>();
        while (true) {
            byte type = in.readByte();
            if (type == END) {
                return map;
            }
            String name = in.readUTF();
            map.put(name, readPayload(in, type));
        }
    }

    private static Object readPayload(DataInput in, byte type) throws IOException {
        switch (type) {
            case BYTE: return in.readByte();
            case SHORT: return in.readShort();
            case INT: return in.readInt();
            case LONG: return in.readLong();
            case FLOAT: return in.readFloat();
            case DOUBLE: return in.readDouble();
            case BYTE_ARRAY: {
                byte[] arr = new byte[in.readInt()];
                in.readFully(arr);
                return arr;
            }
            case STRING: return in.readUTF();
            case LIST: {
                byte elementType = in.readByte();
                int length = in.readInt();
                List<Object> values = new ArrayList<>(Math.max(length, 0));
                for (int i = 0; i < length; i++) {
                    values.add(readPayload(in, elementType));
                }
                return new NbtList(elementType, values);
            }
            case COMPOUND: return readCompound(in);
            case INT_ARRAY: {
                int[] arr = new int[in.readInt()];
                for (int i = 0; i < arr.length; i++) arr[i] = in.readInt();
                return arr;
            }
            case LONG_ARRAY: {
                long[] arr = new long[in.readInt()];
                for (int i = 0; i < arr.length; i++) arr[i] = in.readLong();
                return arr;
            }
            default: throw new IOException("Unknown NBT tag type: " + type);
        }
    }

    @SuppressWarnings("unchecked")
    private static void writeCompound(DataOutput out, Map<String, Object> map) throws IOException {
        for (Map.Entry<String, Object> entry : map.entrySet()) {
            byte type = typeOf(entry.getValue());
            out.writeByte(type);
            out.writeUTF(entry.getKey());
            writePayload(out, type, entry.getValue());
        }
        out.writeByte(END);
    }

    @SuppressWarnings("unchecked")
    private static void writePayload(DataOutput out, byte type, Object value) throws IOException {
        switch (type) {
            case BYTE -> out.writeByte((Byte) value);
            case SHORT -> out.writeShort((Short) value);
            case INT -> out.writeInt((Integer) value);
            case LONG -> out.writeLong((Long) value);
            case FLOAT -> out.writeFloat((Float) value);
            case DOUBLE -> out.writeDouble((Double) value);
            case BYTE_ARRAY -> {
                byte[] arr = (byte[]) value;
                out.writeInt(arr.length);
                out.write(arr);
            }
            case STRING -> out.writeUTF((String) value);
            case LIST -> {
                NbtList list = (NbtList) value;
                byte elementType = list.values().isEmpty() ? list.elementType() : typeOf(list.values().getFirst());
                out.writeByte(elementType);
                out.writeInt(list.values().size());
                for (Object element : list.values()) {
                    writePayload(out, elementType, element);
                }
            }
            case COMPOUND -> writeCompound(out, (Map<String, Object>) value);
            case INT_ARRAY -> {
                int[] arr = (int[]) value;
                out.writeInt(arr.length);
                for (int v : arr) out.writeInt(v);
            }
            case LONG_ARRAY -> {
                long[] arr = (long[]) value;
                out.writeInt(arr.length);
                for (long v : arr) out.writeLong(v);
            }
            default -> throw new IOException("Unknown NBT tag type: " + type);
        }
    }

    private static byte typeOf(Object value) throws IOException {
        if (value instanceof Byte) return BYTE;
        if (value instanceof Short) return SHORT;
        if (value instanceof Integer) return INT;
        if (value instanceof Long) return LONG;
        if (value instanceof Float) return FLOAT;
        if (value instanceof Double) return DOUBLE;
        if (value instanceof byte[]) return BYTE_ARRAY;
        if (value instanceof String) return STRING;
        if (value instanceof NbtList) return LIST;
        if (value instanceof Map) return COMPOUND;
        if (value instanceof int[]) return INT_ARRAY;
        if (value instanceof long[]) return LONG_ARRAY;
        throw new IOException("Unsupported NBT value: " + (value == null ? "null" : value.getClass()));
    }
}
