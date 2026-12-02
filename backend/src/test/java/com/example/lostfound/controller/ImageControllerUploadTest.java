package com.example.lostfound.controller;

import com.example.lostfound.entity.MediaAsset;
import com.example.lostfound.service.MediaAssetService;
import com.example.lostfound.service.UserService;
import com.example.lostfound.util.JwtUtil;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.mock.web.MockMultipartFile;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class ImageControllerUploadTest {
    @TempDir Path directory;
    private final MediaAssetService assets = mock(MediaAssetService.class);
    private final UserService users = mock(UserService.class);

    private ImageController controller() {
        when(users.isAuthenticated(7L)).thenReturn(true);
        when(assets.save(any(MediaAsset.class))).thenAnswer(call -> {
            MediaAsset asset = call.getArgument(0);
            asset.setId(9L);
            return asset;
        });
        when(assets.contentUrl(9L)).thenReturn("/api/assets/9/content");
        return new ImageController(assets, users, mock(JwtUtil.class), directory.toString(), 1024, 100);
    }

    private static byte[] png() throws Exception {
        return image("png");
    }

    private static byte[] image(String format) throws Exception {
        var bytes = new ByteArrayOutputStream();
        var bitmap = new BufferedImage(2, 2, BufferedImage.TYPE_INT_RGB);
        assertThat(ImageIO.write(bitmap, format, bytes)).isTrue();
        bitmap.flush();
        return bytes.toByteArray();
    }

    @Test
    void validImageUsesDetectedContentRatherThanTheFilenameOrClientMimeType() throws Exception {
        byte[] content = png();
        var response = controller().uploadImage(7L,
                new MockMultipartFile("file", "misleading.jpg", "image/jpeg", content), "item");
        assertThat(response.getStatusCode().value()).isEqualTo(200);
        var captured = org.mockito.ArgumentCaptor.forClass(MediaAsset.class);
        verify(assets).save(captured.capture());
        assertThat(captured.getValue().getContentType()).isEqualTo("image/png");
        assertThat(captured.getValue().getWidth()).isEqualTo(2);
        assertThat(captured.getValue().getHeight()).isEqualTo(2);
        assertThat(Files.readAllBytes(directory.resolve(captured.getValue().getStorageKey()))).isEqualTo(content);
    }

    @Test
    void truncatedImageWithReadableDimensionsIsRejectedWithoutSavingAFileOrAsset() throws Exception {
        byte[] headerOnly = Arrays.copyOf(png(), 33);
        var response = controller().uploadImage(7L,
                new MockMultipartFile("file", "truncated.png", "image/png", headerOnly), "item");
        assertThat(response.getStatusCode().value()).isEqualTo(400);
        verify(assets, never()).save(any());
        try (var paths = Files.list(directory)) { assertThat(paths.count()).isZero(); }
    }

    @ParameterizedTest
    @ValueSource(strings = {"jpeg", "gif"})
    void otherAllowedFormatsRemainReadable(String format) throws Exception {
        var response = controller().uploadImage(7L,
                new MockMultipartFile("file", "item." + format, "application/octet-stream", image(format)), "item");
        assertThat(response.getStatusCode().value()).isEqualTo(200);
        verify(assets).save(any());
    }

    @Test
    void oversizedPixelsAreRejectedBeforeDecodeAndStorage() throws Exception {
        byte[] oversized = png();
        java.nio.ByteBuffer.wrap(oversized).putInt(16, 5000).putInt(20, 5000);
        var response = controller().uploadImage(7L,
                new MockMultipartFile("file", "huge.png", "image/png", oversized), "item");
        assertThat(response.getStatusCode().value()).isEqualTo(400);
        assertThat(response.getBody().get("message")).isEqualTo("图片像素超过限制");
        verify(assets, never()).save(any());
        try (var paths = Files.list(directory)) { assertThat(paths.count()).isZero(); }
    }

    @Test
    void emptyAndOversizedFilesNeverReachStorage() throws Exception {
        ImageController controller = controller();
        for (byte[] content : new byte[][]{new byte[0], new byte[1025]}) {
            assertThat(controller.uploadImage(7L,
                    new MockMultipartFile("file", "item.png", "image/png", content), "item")
                    .getStatusCode().value()).isEqualTo(400);
        }
        verify(assets, never()).save(any());
        try (var paths = Files.list(directory)) { assertThat(paths.count()).isZero(); }
    }

    @Test
    void imageMimeTypeCannotDisguiseNonImageBytes() {
        var response = controller().uploadImage(7L,
                new MockMultipartFile("file", "item.png", "image/png", "not an image".getBytes()), "item");
        assertThat(response.getStatusCode().value()).isEqualTo(400);
        verify(assets, never()).save(any());
    }

    @ParameterizedTest
    @ValueSource(strings = {"jpeg", "png", "gif"})
    void bothItemAndPrivateCardUploadsStripTrailingPrivateMetadataAndStoreCleanSize(String format) throws Exception {
        byte[] original = image(format);
        byte[] privateData = "private-GPS-device-timestamp".getBytes(java.nio.charset.StandardCharsets.US_ASCII);
        byte[] upload = Arrays.copyOf(original, original.length + privateData.length);
        System.arraycopy(privateData, 0, upload, original.length, privateData.length);
        ImageController controller = controller();
        for (String purpose : new String[]{"item", "certification"}) {
            var response = controller.uploadImage(7L,
                    new MockMultipartFile("file", "photo." + format, "application/octet-stream", upload), purpose);
            assertThat(response.getStatusCode().value()).isEqualTo(200);
        }
        var captured = org.mockito.ArgumentCaptor.forClass(MediaAsset.class);
        verify(assets, times(2)).save(captured.capture());
        for (MediaAsset asset : captured.getAllValues()) {
            byte[] stored = Files.readAllBytes(directory.resolve(asset.getStorageKey()));
            assertThat(new String(stored, java.nio.charset.StandardCharsets.ISO_8859_1))
                    .doesNotContain("private-GPS-device-timestamp");
            assertThat(asset.getSizeBytes()).isEqualTo((long) stored.length);
            assertThat(asset.getIsPublic()).isEqualTo("item".equals(asset.getPurpose()));
            assertThat(ImageIO.read(new java.io.ByteArrayInputStream(stored))).isNotNull();
        }
    }
}
