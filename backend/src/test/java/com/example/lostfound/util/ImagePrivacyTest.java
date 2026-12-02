package com.example.lostfound.util;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageWriteParam;
import javax.imageio.stream.MemoryCacheImageOutputStream;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.zip.CRC32;

import static org.assertj.core.api.Assertions.*;

class ImagePrivacyTest {
    private static final byte[] PRIVATE = "GPS:12.345,67.890;camera:private-device;date:2026"
            .getBytes(StandardCharsets.US_ASCII);

    @Test
    void pngDropsTextCompressedTextUnknownChunksExifAndTrailingDataButRetainsPixelsAndAlpha() throws Exception {
        byte[] original = image("png", true);
        byte[] withMetadata = insert(original, original.length - 12,
                concat(pngChunk("tEXt", PRIVATE), pngChunk("zTXt", PRIVATE), pngChunk("iTXt", PRIVATE),
                        pngChunk("eXIf", PRIVATE), pngChunk("prIv", PRIVATE), pngChunk("tIME", new byte[7]),
                        pngChunk("iCCP", PRIVATE)));
        byte[] sanitized = ImagePrivacy.sanitize(concat(withMetadata, PRIVATE), "image/png");
        assertThat(sanitized).isEqualTo(original);
        assertSamePixels(original, sanitized);
        assertThat(ImageIO.read(new ByteArrayInputStream(sanitized)).getColorModel().hasAlpha()).isTrue();
    }

    @ParameterizedTest
    @ValueSource(ints = {1, 2, 3, 4, 5, 6, 7, 8})
    void jpegRetainsOnlyOrientationNotGpsPointersOrThumbnail(int orientation) throws Exception {
        for (ByteOrder order : new ByteOrder[]{ByteOrder.LITTLE_ENDIAN, ByteOrder.BIG_ENDIAN}) {
            byte[] original = image("jpeg", false);
            byte[] exif = concat("Exif\0\0".getBytes(StandardCharsets.US_ASCII), tiff(orientation, order));
            byte[] source = concat(insert(original, 2, concat(jpegSegment(225, exif),
                    jpegSegment(225, PRIVATE), jpegSegment(237, PRIVATE), jpegSegment(254, PRIVATE))), PRIVATE);
            byte[] sanitized = ImagePrivacy.sanitize(source, "image/jpeg");
            assertThat(new String(sanitized, StandardCharsets.ISO_8859_1)).doesNotContain("GPS:", "private-device");
            // The only EXIF segment is freshly built, exactly one IFD entry and no next IFD.
            assertThat(Arrays.copyOfRange(sanitized, 2, 38)).isEqualTo(jpegSegment(225,
                    concat("Exif\0\0".getBytes(StandardCharsets.US_ASCII), minimalTiff(orientation))));
            assertSamePixels(original, sanitized);
            assertThat(ImagePrivacy.sanitize(sanitized, "image/jpeg")).isEqualTo(sanitized);
        }
    }

    @Test
    void pngOrientationIsRebuiltWithCorrectCrcAndWithoutOtherExifData() throws Exception {
        byte[] original = image("png", true);
        byte[] sanitized = ImagePrivacy.sanitize(insert(original, 33,
                pngChunk("eXIf", tiff(6, ByteOrder.BIG_ENDIAN))), "image/png");
        assertThat(sanitized).isEqualTo(insert(original, 33, pngChunk("eXIf", minimalTiff(6))));
        assertSamePixels(original, sanitized);
        assertThat(ImagePrivacy.sanitize(sanitized, "image/png")).isEqualTo(sanitized);
    }

    @Test
    void invalidExifOffsetsCannotReadOutsideTheMetadataSegmentOrKeepPrivatePayload() throws Exception {
        byte[] original = image("jpeg", false);
        for (int offset : new int[]{-1, Integer.MAX_VALUE, 1, 8}) {
            byte[] tiff = ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN)
                    .put((byte) 'I').put((byte) 'I').putShort((short) 42).putInt(offset).array();
            byte[] source = insert(original, 2, jpegSegment(225,
                    concat("Exif\0\0".getBytes(StandardCharsets.US_ASCII), tiff)));
            byte[] sanitized = ImagePrivacy.sanitize(source, "image/jpeg");
            assertThat(new String(sanitized, StandardCharsets.ISO_8859_1)).doesNotContain("Exif");
            assertSamePixels(original, sanitized);
        }
    }

    @Test
    void progressiveJpegAllScansArePreservedAndMetadataBetweenScansIsRemoved() throws Exception {
        var writer = ImageIO.getImageWritersByFormatName("jpeg").next();
        var bytes = new ByteArrayOutputStream();
        try (var stream = new MemoryCacheImageOutputStream(bytes)) {
            writer.setOutput(stream);
            var params = writer.getDefaultWriteParam();
            params.setProgressiveMode(ImageWriteParam.MODE_DEFAULT);
            writer.write(null, new IIOImage(bitmap(false), null, null), params);
        } finally { writer.dispose(); }
        byte[] original = bytes.toByteArray();
        // Insert immediately before EOI, i.e. after the final entropy-coded scan.
        byte[] source = insert(original, original.length - 2, jpegSegment(254, PRIVATE));
        byte[] sanitized = ImagePrivacy.sanitize(source, "image/jpeg");
        assertSamePixels(original, sanitized);
        assertThat(new String(sanitized, StandardCharsets.ISO_8859_1)).doesNotContain("GPS:");
        assertThat(sanitized.length).isEqualTo(original.length);
    }

    @Test
    void gifRetainsMultipleFramesDelayTransparencyAndLoopButDropsCommentAndPrivateApplications() throws Exception {
        var writer = ImageIO.getImageWritersByFormatName("gif").next();
        var bytes = new ByteArrayOutputStream();
        try (var stream = new MemoryCacheImageOutputStream(bytes)) {
            writer.setOutput(stream);
            writer.prepareWriteSequence(null);
            var params = writer.getDefaultWriteParam();
            params.setProgressiveMode(ImageWriteParam.MODE_DISABLED);
            for (int frame = 0; frame < 2; frame++) {
                BufferedImage pixels = bitmap(true);
                pixels.setRGB(1, 1, frame == 0 ? 0xffff0000 : 0xff0000ff);
                // Let the writer derive the actual palette/transparency from the bitmap;
                // default metadata alone can carry a palette unrelated to these pixels.
                writer.writeToSequence(new IIOImage(pixels, null, null), params);
            }
            writer.endWriteSequence();
        } finally { writer.dispose(); }
        byte[] original = bytes.toByteArray();
        int controls = 0;
        for (int position = 0; position < original.length - 7; position++) {
            if (original[position] == 33 && (original[position + 1] & 255) == 249
                    && original[position + 2] == 4) {
                original[position + 4] = 7; // 70ms frame delay; GCE is fixed size.
                controls++;
            }
        }
        assertThat(controls).isEqualTo(2);
        assertThat(ImageIO.read(new ByteArrayInputStream(original)).getRGB(1, 1))
                .as("generated first GIF frame is visibly red before sanitizing").isEqualTo(0xffff0000);
        byte[] loop = concat(new byte[]{33, (byte) 255, 11}, "NETSCAPE2.0".getBytes(StandardCharsets.US_ASCII),
                new byte[]{3, 1, 0, 0, 0});
        byte[] comment = concat(new byte[]{33, (byte) 254, (byte) PRIVATE.length}, PRIVATE, new byte[]{0});
        byte[] app = concat(new byte[]{33, (byte) 255, 11}, "PRIVATEX1.0".getBytes(StandardCharsets.US_ASCII),
                new byte[]{(byte) PRIVATE.length}, PRIVATE, new byte[]{0});
        byte[] expected = insert(original, original.length - 1, loop);
        byte[] source = concat(insert(expected, expected.length - 1, concat(comment, app)), PRIVATE);
        byte[] sanitized = ImagePrivacy.sanitize(source, "image/gif");
        assertThat(sanitized).isEqualTo(expected);
        try (var input = ImageIO.createImageInputStream(new ByteArrayInputStream(sanitized))) {
            var reader = ImageIO.getImageReadersByFormatName("gif").next();
            try {
                reader.setInput(input);
                assertThat(reader.getNumImages(true)).isEqualTo(2);
                assertThat(reader.read(0).getRGB(1, 1)).isEqualTo(0xffff0000);
                assertThat(reader.read(1).getRGB(1, 1)).isEqualTo(0xff0000ff);
            } finally { reader.dispose(); }
        }
    }

    @Test
    void corruptContainerLengthsCrcAndMissingTerminatorsFailWithSafeErrors() throws Exception {
        byte[] png = image("png", false);
        byte[] badCrc = png.clone();
        badCrc[29] ^= 1;
        byte[] badLength = png.clone();
        ByteBuffer.wrap(badLength).putInt(8, Integer.MAX_VALUE);
        for (byte[] source : new byte[][]{badCrc, badLength, Arrays.copyOf(png, png.length - 12)}) {
            assertInvalid(source, "image/png");
        }
        byte[] jpeg = image("jpeg", false);
        assertInvalid(insert(jpeg, 2, new byte[]{(byte) 255, (byte) 225, (byte) 255, (byte) 255}), "image/jpeg");
        assertInvalid(Arrays.copyOf(jpeg, jpeg.length - 2), "image/jpeg");
        byte[] gif = image("gif", false);
        assertInvalid(insert(gif, gif.length - 1, new byte[]{33, (byte) 254, (byte) 255}), "image/gif");
        assertInvalid(Arrays.copyOf(gif, gif.length - 1), "image/gif");
    }

    private static void assertInvalid(byte[] source, String type) {
        assertThatThrownBy(() -> ImagePrivacy.sanitize(source, type))
                .isInstanceOf(IllegalArgumentException.class).hasMessage("图片结构损坏或无法安全处理");
    }

    private static BufferedImage bitmap(boolean alpha) {
        var image = new BufferedImage(3, 2, alpha ? BufferedImage.TYPE_INT_ARGB : BufferedImage.TYPE_INT_RGB);
        image.setRGB(0, 0, 0xff33cc88);
        image.setRGB(1, 1, alpha ? 0x403399ff : 0xff3399ff);
        return image;
    }

    private static byte[] image(String type, boolean alpha) throws Exception {
        var bytes = new ByteArrayOutputStream();
        assertThat(ImageIO.write(bitmap(alpha), type, bytes)).isTrue();
        return bytes.toByteArray();
    }

    private static void assertSamePixels(byte[] before, byte[] after) throws Exception {
        var first = ImageIO.read(new ByteArrayInputStream(before));
        var second = ImageIO.read(new ByteArrayInputStream(after));
        assertThat(second).isNotNull();
        assertThat(second.getWidth()).isEqualTo(first.getWidth());
        assertThat(second.getHeight()).isEqualTo(first.getHeight());
        assertThat(second.getRGB(0, 0, second.getWidth(), second.getHeight(), null, 0, second.getWidth()))
                .isEqualTo(first.getRGB(0, 0, first.getWidth(), first.getHeight(), null, 0, first.getWidth()));
    }

    private static byte[] tiff(int orientation, ByteOrder order) {
        var buffer = ByteBuffer.allocate(58 + PRIVATE.length).order(order);
        buffer.put((byte) (order == ByteOrder.LITTLE_ENDIAN ? 'I' : 'M'))
                .put((byte) (order == ByteOrder.LITTLE_ENDIAN ? 'I' : 'M')).putShort((short) 42).putInt(8);
        buffer.putShort((short) 3);
        buffer.putShort((short) 274).putShort((short) 3).putInt(1).putShort((short) orientation).putShort((short) 0);
        buffer.putShort((short) 34853).putShort((short) 4).putInt(1).putInt(58); // GPS pointer.
        buffer.putShort((short) 271).putShort((short) 2).putInt(PRIVATE.length).putInt(58); // device name.
        buffer.putInt(50).putInt(0).putInt(0).put(PRIVATE);
        return buffer.array();
    }

    private static byte[] minimalTiff(int orientation) {
        return ByteBuffer.allocate(26).order(ByteOrder.LITTLE_ENDIAN).put((byte) 'I').put((byte) 'I')
                .putShort((short) 42).putInt(8).putShort((short) 1).putShort((short) 274)
                .putShort((short) 3).putInt(1).putShort((short) orientation).putShort((short) 0).putInt(0).array();
    }

    private static byte[] jpegSegment(int marker, byte[] data) {
        return concat(new byte[]{(byte) 255, (byte) marker, (byte) ((data.length + 2) >>> 8),
                (byte) (data.length + 2)}, data);
    }

    private static byte[] pngChunk(String type, byte[] data) {
        byte[] name = type.getBytes(StandardCharsets.US_ASCII);
        CRC32 crc = new CRC32();
        crc.update(name);
        crc.update(data);
        return concat(ByteBuffer.allocate(4).putInt(data.length).array(), name, data,
                ByteBuffer.allocate(4).putInt((int) crc.getValue()).array());
    }

    private static byte[] insert(byte[] source, int offset, byte[] extra) {
        return concat(Arrays.copyOfRange(source, 0, offset), extra, Arrays.copyOfRange(source, offset, source.length));
    }

    private static byte[] concat(byte[]... parts) {
        var output = new ByteArrayOutputStream();
        for (byte[] part : parts) output.writeBytes(part);
        return output.toByteArray();
    }
}
