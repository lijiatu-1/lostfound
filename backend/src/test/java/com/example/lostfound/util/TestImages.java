package com.example.lostfound.util;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;

/** Generated fixtures with correct checksums, not copied opaque base64 blobs. */
public final class TestImages {
    private TestImages() { }

    public static byte[] png() {
        try (var output = new ByteArrayOutputStream()) {
            if (!ImageIO.write(new BufferedImage(1, 1, BufferedImage.TYPE_INT_ARGB), "png", output)) {
                throw new IllegalStateException("PNG test writer unavailable");
            }
            return output.toByteArray();
        } catch (IOException failure) {
            throw new UncheckedIOException(failure);
        }
    }
}
