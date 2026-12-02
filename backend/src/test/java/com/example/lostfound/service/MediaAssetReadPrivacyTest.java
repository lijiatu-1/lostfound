package com.example.lostfound.service;

import com.example.lostfound.entity.MediaAsset;
import com.example.lostfound.mapper.MediaAssetMapper;
import com.example.lostfound.service.impl.MediaAssetServiceImpl;
import com.example.lostfound.util.ImagePrivacy;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import tools.jackson.databind.json.JsonMapper;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.*;

class MediaAssetReadPrivacyTest {
    @TempDir Path directory;
    private final MediaAssetMapper mapper = mock(MediaAssetMapper.class);

    @ParameterizedTest
    @ValueSource(strings = {"jpeg", "png", "gif"})
    void legacyAssetsAreSanitizedOnReadWithoutRewritingOriginalFilesOrRecords(String format) throws Exception {
        var encoded = new ByteArrayOutputStream();
        assertThat(ImageIO.write(new BufferedImage(2, 2, BufferedImage.TYPE_INT_RGB), format, encoded)).isTrue();
        byte[] original = encoded.toByteArray();
        byte[] hidden = "GPS:12.345,67.890;camera:private-device;date:2026".getBytes(StandardCharsets.US_ASCII);
        byte[] historical = Arrays.copyOf(original, original.length + hidden.length);
        System.arraycopy(hidden, 0, historical, original.length, hidden.length);
        var service = new MediaAssetServiceImpl(mapper, new JsonMapper(), directory.toString(), 1024);
        for (String purpose : new String[]{"item", "certification"}) {
            MediaAsset asset = new MediaAsset();
            asset.setStorageKey(purpose + "/old." + format);
            asset.setContentType("image/" + format);
            asset.setPurpose(purpose);
            asset.setSizeBytes((long) historical.length);
            Path stored = directory.resolve(asset.getStorageKey());
            Files.createDirectories(stored.getParent());
            Files.write(stored, historical);

            byte[] served = service.readContent(asset);

            assertThat(served).isEqualTo(ImagePrivacy.sanitize(original, asset.getContentType()));
            assertThat(new String(served, StandardCharsets.ISO_8859_1)).doesNotContain("GPS:", "private-device");
            assertThat(ImageIO.read(new ByteArrayInputStream(served))).isNotNull();
            assertThat(Files.readAllBytes(stored)).isEqualTo(historical);
            assertThat(asset.getSizeBytes()).isEqualTo((long) historical.length);
        }
        verifyNoInteractions(mapper);
    }

    @Test
    void corruptUnknownAndOversizedFilesFailClosedWithoutChangingSources() throws Exception {
        var service = new MediaAssetServiceImpl(mapper, new JsonMapper(), directory.toString(), 1024);
        MediaAsset asset = new MediaAsset();
        asset.setStorageKey("old.png");
        Path stored = directory.resolve(asset.getStorageKey());
        for (byte[] source : new byte[][]{new byte[0], "private-GPS-not-image".getBytes(StandardCharsets.US_ASCII), new byte[1025]}) {
            Files.write(stored, source);
            asset.setContentType("image/png");
            assertThatThrownBy(() -> service.readContent(asset)).isInstanceOf(IOException.class);
            assertThat(Files.readAllBytes(stored)).isEqualTo(source);
        }
        Files.write(stored, com.example.lostfound.util.TestImages.png());
        for (String type : new String[]{null, "text/html", "image/svg+xml"}) {
            asset.setContentType(type);
            assertThatThrownBy(() -> service.readContent(asset))
                    .isInstanceOf(IOException.class).hasMessage("图片文件无法安全读取");
        }
        verifyNoInteractions(mapper);
    }

    @Test
    void exactSizeLimitIsAllowedAndStoredSizeCannotBypassActualFileLimit() throws Exception {
        byte[] source = com.example.lostfound.util.TestImages.png();
        MediaAsset asset = new MediaAsset();
        asset.setStorageKey("bounded.png");
        asset.setContentType("image/png");
        asset.setSizeBytes(1L);
        Files.write(directory.resolve(asset.getStorageKey()), source);
        var atLimit = new MediaAssetServiceImpl(mapper, new JsonMapper(), directory.toString(), source.length);
        assertThat(atLimit.readContent(asset)).isEqualTo(source);
        var belowLimit = new MediaAssetServiceImpl(mapper, new JsonMapper(), directory.toString(), source.length - 1);
        assertThatThrownBy(() -> belowLimit.readContent(asset)).isInstanceOf(IOException.class);
        verifyNoInteractions(mapper);
    }
}
