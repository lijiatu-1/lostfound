package com.example.lostfound.util;

import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Set;
import java.util.zip.CRC32;

/**
 * Removes non-rendering metadata without re-compressing image pixels. Bound the
 * input size before calling. Uploads also check pixels/decode before and after
 * processing; historical reads sanitize without rewriting or decoding pixels.
 * This is not a redactor for information visible in the image itself.
 */
public final class ImagePrivacy {
    private static final Set<String> PNG_CRITICAL = Set.of("IHDR", "PLTE", "IDAT", "IEND");
    private static final Set<Integer> JPEG_CODING = Set.of(
            192, 193, 194, 195, 196, 197, 198, 199, 201, 202, 203, 204, 205, 206, 207,
            218, 219, 220, 221, 222, 223);
    private ImagePrivacy() { }

    public static byte[] sanitize(byte[] source, String contentType) {
        return switch (contentType) {
            case "image/jpeg" -> jpeg(source);
            case "image/png" -> png(source);
            case "image/gif" -> gif(source);
            default -> throw invalid();
        };
    }

    private static byte[] jpeg(byte[] source) {
        require(source, 0, 2);
        if (u8(source[0]) != 255 || u8(source[1]) != 216) throw invalid();
        var output = new ByteArrayOutputStream(source.length);
        output.writeBytes(new byte[]{(byte) 255, (byte) 216});
        int position = 2;
        boolean orientationWritten = false;
        while (position < source.length) {
            int start = position;
            if (u8(source[position++]) != 255) throw invalid();
            while (position < source.length && u8(source[position]) == 255) position++;
            require(source, position, 1);
            int marker = u8(source[position++]);
            if (marker == 217) {
                output.write(255);
                output.write(217);
                return output.toByteArray(); // Never keep bytes after EOI.
            }
            if (marker == 0 || marker == 216 || marker == 1 || (marker >= 208 && marker <= 215)) {
                throw invalid();
            }
            require(source, position, 2);
            int length = (u8(source[position]) << 8) | u8(source[position + 1]);
            if (length < 2) throw invalid();
            require(source, position, length);
            int data = position + 2;
            int dataLength = length - 2;
            int end = position + length;
            if (marker == 225 && dataLength >= 6 && matches(source, data, "Exif\0\0")) {
                int orientation = orientation(source, data + 6, dataLength - 6);
                if (!orientationWritten && orientation > 0) {
                    var minimal = new ByteArrayOutputStream();
                    minimal.writeBytes("Exif\0\0".getBytes(StandardCharsets.US_ASCII));
                    minimal.writeBytes(orientationTiff(orientation));
                    jpegSegment(output, 225, minimal.toByteArray());
                    orientationWritten = true;
                }
            } else if (marker == 224 && dataLength >= 14 && matches(source, data, "JFIF\0")) {
                // JFIF color interpretation, but no density, embedded thumbnail or extension.
                jpegSegment(output, 224, new byte[]{'J', 'F', 'I', 'F', 0, 1, 2, 0, 0, 1, 0, 1, 0, 0});
            } else if (marker == 238 && dataLength == 12 && matches(source, data, "Adobe")
                    && u8(source[data + 11]) <= 2) {
                // Preserve the CMYK/YCCK transform only, not application-specific flags.
                jpegSegment(output, 238, new byte[]{'A', 'd', 'o', 'b', 'e', 0, 100, 0, 0, 0, 0, source[data + 11]});
            } else if (JPEG_CODING.contains(marker)) {
                output.write(source, start, end - start);
            } else if ((marker < 224 || marker > 239) && marker != 254) {
                throw invalid();
            }
            position = end;
            if (marker == 218) {
                // Entropy-coded scan: FF00 is data; restart markers stay in the scan.
                int scan = position;
                while (position < source.length) {
                    if (u8(source[position]) != 255) { position++; continue; }
                    int next = position + 1;
                    while (next < source.length && u8(source[next]) == 255) next++;
                    require(source, next, 1);
                    int code = u8(source[next]);
                    if (code == 0 || (code >= 208 && code <= 215)) { position = next + 1; continue; }
                    break;
                }
                output.write(source, scan, position - scan);
            }
        }
        throw invalid();
    }

    private static void jpegSegment(ByteArrayOutputStream output, int marker, byte[] data) {
        output.write(255);
        output.write(marker);
        output.write((data.length + 2) >>> 8);
        output.write((data.length + 2) & 255);
        output.writeBytes(data);
    }

    private static byte[] png(byte[] source) {
        byte[] signature = {(byte) 137, 80, 78, 71, 13, 10, 26, 10};
        require(source, 0, 8);
        if (!Arrays.equals(Arrays.copyOf(source, 8), signature)) throw invalid();
        var output = new ByteArrayOutputStream(source.length);
        output.writeBytes(signature);
        int position = 8;
        boolean orientationWritten = false;
        while (position < source.length) {
            require(source, position, 12);
            long length = Integer.toUnsignedLong(ByteBuffer.wrap(source, position, 4).getInt());
            if (length > source.length - position - 12L) throw invalid();
            int size = (int) length;
            String type = new String(source, position + 4, 4, StandardCharsets.US_ASCII);
            CRC32 crc = new CRC32();
            crc.update(source, position + 4, size + 4);
            long expected = Integer.toUnsignedLong(ByteBuffer.wrap(source, position + size + 8, 4).getInt());
            if (crc.getValue() != expected) throw invalid();
            boolean keep = PNG_CRITICAL.contains(type) || switch (type) {
                case "tRNS" -> size >= 1 && size <= 256;
                case "gAMA" -> size == 4;
                case "cHRM" -> size == 32;
                case "sRGB" -> size == 1;
                case "acTL" -> size == 8;
                case "fcTL" -> size == 26;
                case "fdAT" -> size >= 4;
                default -> false;
            };
            if (type.equals("eXIf") && !orientationWritten) {
                int orientation = orientation(source, position + 8, size);
                if (orientation > 0) {
                    pngChunk(output, "eXIf", orientationTiff(orientation));
                    orientationWritten = true;
                }
            } else if (keep) {
                output.write(source, position, size + 12);
            } else if ((source[position + 4] & 32) == 0) {
                // Unknown critical extensions must not silently change rendering.
                throw invalid();
            }
            position += size + 12;
            if (type.equals("IEND")) {
                if (size != 0) throw invalid();
                return output.toByteArray();
            }
        }
        throw invalid();
    }

    private static void pngChunk(ByteArrayOutputStream output, String type, byte[] data) {
        byte[] typeBytes = type.getBytes(StandardCharsets.US_ASCII);
        output.writeBytes(ByteBuffer.allocate(4).putInt(data.length).array());
        output.writeBytes(typeBytes);
        output.writeBytes(data);
        CRC32 crc = new CRC32();
        crc.update(typeBytes);
        crc.update(data);
        output.writeBytes(ByteBuffer.allocate(4).putInt((int) crc.getValue()).array());
    }

    private static byte[] gif(byte[] source) {
        require(source, 0, 13);
        if (!matches(source, 0, "GIF87a") && !matches(source, 0, "GIF89a")) throw invalid();
        int position = 13 + colorTableSize(source[10]);
        require(source, 0, position);
        var output = new ByteArrayOutputStream(source.length);
        output.write(source, 0, position);
        while (position < source.length) {
            int start = position;
            int block = u8(source[position++]);
            if (block == 59) {
                output.write(59);
                return output.toByteArray();
            }
            if (block == 44) {
                require(source, position, 9);
                position += 9 + colorTableSize(source[position + 8]);
                require(source, position, 1);
                position = subBlocksEnd(source, position + 1); // LZW minimum code size then data.
                output.write(source, start, position - start);
            } else if (block == 33) {
                require(source, position, 1);
                int label = u8(source[position++]);
                int dataStart = position;
                position = subBlocksEnd(source, position);
                boolean keep = label == 249 && position - dataStart == 6 && u8(source[dataStart]) == 4;
                if (label == 249 && !keep) throw invalid();
                // Plain-text extensions are visible image content, not hidden comments.
                keep |= label == 1 && u8(source[dataStart]) == 12;
                if (label == 1 && u8(source[dataStart]) != 12) throw invalid();
                // Only the standard 3-byte animation loop record, no extra application payload.
                keep |= label == 255 && position - dataStart == 17 && u8(source[dataStart]) == 11
                        && (matches(source, dataStart + 1, "NETSCAPE2.0")
                            || matches(source, dataStart + 1, "ANIMEXTS1.0"))
                        && u8(source[dataStart + 12]) == 3 && u8(source[dataStart + 13]) == 1;
                if (keep) output.write(source, start, position - start);
            } else {
                throw invalid();
            }
        }
        throw invalid();
    }

    private static int subBlocksEnd(byte[] source, int position) {
        while (true) {
            require(source, position, 1);
            int size = u8(source[position++]);
            if (size == 0) return position;
            require(source, position, size);
            position += size;
        }
    }

    private static int colorTableSize(byte flags) {
        return (flags & 128) == 0 ? 0 : 3 * (1 << ((flags & 7) + 1));
    }

    /** Reads just the fixed-size IFD0 orientation value. Never follows GPS/Exif/thumbnail pointers. */
    private static int orientation(byte[] source, int start, int length) {
        if (length < 8) return 0;
        ByteOrder order;
        if (source[start] == 'I' && source[start + 1] == 'I') order = ByteOrder.LITTLE_ENDIAN;
        else if (source[start] == 'M' && source[start + 1] == 'M') order = ByteOrder.BIG_ENDIAN;
        else return 0;
        ByteBuffer tiff = ByteBuffer.wrap(source, start, length).slice().order(order);
        if (Short.toUnsignedInt(tiff.getShort(2)) != 42) return 0;
        long offset = Integer.toUnsignedLong(tiff.getInt(4));
        if (offset < 8 || offset > length - 2L) return 0;
        int entries = Short.toUnsignedInt(tiff.getShort((int) offset));
        if (offset + 2L + entries * 12L + 4 > length) return 0;
        for (int entry = 0; entry < entries; entry++) {
            int position = (int) offset + 2 + entry * 12;
            if (Short.toUnsignedInt(tiff.getShort(position)) == 274
                    && Short.toUnsignedInt(tiff.getShort(position + 2)) == 3
                    && tiff.getInt(position + 4) == 1) {
                int value = Short.toUnsignedInt(tiff.getShort(position + 8));
                return value >= 1 && value <= 8 ? value : 0;
            }
        }
        return 0;
    }

    private static byte[] orientationTiff(int value) {
        return ByteBuffer.allocate(26).order(ByteOrder.LITTLE_ENDIAN)
                .put((byte) 'I').put((byte) 'I').putShort((short) 42).putInt(8)
                .putShort((short) 1).putShort((short) 274).putShort((short) 3).putInt(1)
                .putShort((short) value).putShort((short) 0).putInt(0).array();
    }

    private static boolean matches(byte[] source, int start, String value) {
        byte[] expected = value.getBytes(StandardCharsets.US_ASCII);
        return start >= 0 && start <= source.length - expected.length
                && Arrays.equals(source, start, start + expected.length, expected, 0, expected.length);
    }

    private static int u8(byte value) { return value & 255; }

    private static void require(byte[] source, int position, int count) {
        if (position < 0 || count < 0 || position > source.length - count) throw invalid();
    }

    private static IllegalArgumentException invalid() {
        return new IllegalArgumentException("图片结构损坏或无法安全处理");
    }
}
