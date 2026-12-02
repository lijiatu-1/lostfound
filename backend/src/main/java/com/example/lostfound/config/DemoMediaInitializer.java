package com.example.lostfound.config;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper;
import com.example.lostfound.entity.Item;
import com.example.lostfound.entity.MediaAsset;
import com.example.lostfound.entity.User;
import com.example.lostfound.mapper.ItemMapper;
import com.example.lostfound.mapper.MediaAssetMapper;
import com.example.lostfound.service.MediaAssetService;
import com.example.lostfound.service.UserService;
import com.example.lostfound.util.ImagePrivacy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.CommandLineRunner;
import org.springframework.context.annotation.Profile;
import org.springframework.core.annotation.Order;
import org.springframework.core.io.ClassPathResource;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardOpenOption;
import java.util.List;

/**
 * dev-only：为 7 条演示帖准备受控图片资产。图片源在
 * {@code src/main/resources/demo-media}，落盘到 MEDIA_UPLOAD_DIR/demo/；
 * 资产以 storage_key 确定性复用，重启不会重复插入或复制。
 *
 * <p>若物品 images 已是合法受控资产 ID 数组则跳过，绝不覆盖用户图片；
 * 正式环境没有该组件。</p>
 */
@Component
@Profile("dev")
@Order(1)
public class DemoMediaInitializer implements CommandLineRunner {

    private static final Logger log = LoggerFactory.getLogger(DemoMediaInitializer.class);
    private static final String DEMO_DIR = "demo";
    private static final String RESOURCE_PREFIX = "demo-media/";

    private final UserService userService;
    private final ItemMapper itemMapper;
    private final MediaAssetMapper mediaAssetMapper;
    private final MediaAssetService mediaAssetService;
    private final JsonMapper json;
    private final Path uploadRoot;

    public DemoMediaInitializer(UserService userService, ItemMapper itemMapper,
                                MediaAssetMapper mediaAssetMapper,
                                MediaAssetService mediaAssetService, JsonMapper json,
                                @Value("${media.upload-dir:uploads/media}") String uploadDir) {
        this.userService = userService;
        this.itemMapper = itemMapper;
        this.mediaAssetMapper = mediaAssetMapper;
        this.mediaAssetService = mediaAssetService;
        this.json = json;
        this.uploadRoot = Paths.get(uploadDir).toAbsolutePath().normalize();
    }

    @Override
    public void run(String... args) {
        int linked = 0;
        for (DemoSeedCatalog.DemoSeed seed : DemoSeedCatalog.VISIBLE_SEEDS) {
            User publisher = userService.findByOpenid(seed.publisherOpenid());
            if (publisher == null) {
                log.info("dev 演示图片：种子“{}”的发布者不存在，跳过", seed.title());
                continue;
            }
            List<Item> matches = itemMapper.selectList(new QueryWrapper<Item>()
                    .eq("publisher_id", publisher.getId())
                    .eq("type", seed.type())
                    .eq("title", seed.title())
                    .eq("description", seed.description())
                    .eq("location_name", seed.locationName()));
            if (matches.size() != 1) {
                log.info("dev 演示图片：种子“{}”按完整文本命中 {} 行，跳过", seed.title(), matches.size());
                continue;
            }
            Item item = matches.get(0);
            if (hasValidControlledImages(item.getImages())) {
                log.debug("dev 演示图片：物品 {} 已有受控图片，跳过", item.getId());
                continue;
            }
            try {
                MediaAsset asset = ensureAsset(publisher, seed);
                if (asset == null) {
                    continue;
                }
                UpdateWrapper<Item> update = new UpdateWrapper<>();
                update.eq("id", item.getId()).set("images", "[" + asset.getId() + "]");
                if (itemMapper.update(null, update) == 1) {
                    linked++;
                    log.info("dev 演示图片：物品 {} 已关联资产 {}", item.getId(), asset.getId());
                } else {
                    log.info("dev 演示图片：物品 {} 更新失败，保留原状", item.getId());
                }
            } catch (IOException | IllegalArgumentException e) {
                // 日志只记录类型，不输出图片字节或底层路径细节。
                log.warn("dev 演示图片：{} 准备失败（{}），跳过", seed.title(), e.getClass().getSimpleName());
            }
        }
        if (linked > 0) {
            log.info("dev 演示图片：本次为 {} 条演示帖补充图片", linked);
        }
    }

    /** 仅把正整数（或正整数字符串）的 JSON 数组视为已有受控图片。 */
    private boolean hasValidControlledImages(String images) {
        if (images == null || images.isBlank()) {
            return false;
        }
        try {
            JsonNode refs = json.readTree(images);
            if (refs == null || !refs.isArray() || refs.size() == 0) {
                return false;
            }
            for (JsonNode ref : refs) {
                if (!isPositiveAssetRef(ref)) {
                    return false;
                }
            }
            return true;
        } catch (JacksonException e) {
            return false;
        }
    }

    private boolean isPositiveAssetRef(JsonNode ref) {
        if (ref == null) {
            return false;
        }
        if (ref.isIntegralNumber()) {
            return ref.canConvertToLong() && ref.longValue() > 0;
        }
        if (!ref.isString()) {
            return false;
        }
        try {
            return Long.parseLong(ref.asString()) > 0;
        } catch (NumberFormatException e) {
            return false;
        }
    }

    private MediaAsset ensureAsset(User publisher, DemoSeedCatalog.DemoSeed seed) throws IOException {
        String storageKey = DEMO_DIR + "/" + seed.mediaFile();
        Path destination = uploadRoot.resolve(storageKey).normalize();
        if (!destination.startsWith(uploadRoot)) {
            throw new IllegalArgumentException("演示图片路径无效");
        }
        MediaAsset existing = findByStorageKey(storageKey);
        if (existing != null) {
            if (!isUsable(existing, publisher.getId())) {
                log.warn("dev 演示图片：资产 {} 与演示种子不匹配，跳过", storageKey);
                return null;
            }
            if (!Files.isRegularFile(destination)) {
                writeResource(seed.mediaFile(), destination);
            }
            return existing;
        }

        byte[] content = readResource(seed.mediaFile());
        String contentType = detectContentType(content);
        BufferedImage decoded = ImageIO.read(new ByteArrayInputStream(content));
        if (decoded == null || decoded.getWidth() < 1 || decoded.getHeight() < 1) {
            throw new IllegalArgumentException("演示图片无法解码");
        }
        int width = decoded.getWidth();
        int height = decoded.getHeight();
        decoded.flush();
        if (width > 1600 || height > 1600) {
            throw new IllegalArgumentException("演示图片像素过大");
        }

        Files.createDirectories(destination.getParent());
        try {
            Files.write(destination, content, StandardOpenOption.CREATE_NEW);
        } catch (FileAlreadyExistsException ignored) {
            // Another startup already wrote the deterministic file; reuse it.
        }

        MediaAsset asset = new MediaAsset();
        asset.setOwnerId(publisher.getId());
        asset.setPurpose(MediaAssetService.PURPOSE_ITEM);
        asset.setStorageKey(storageKey);
        asset.setOriginalFilename(seed.mediaFile());
        asset.setContentType(contentType);
        asset.setSizeBytes((long) content.length);
        asset.setWidth(width);
        asset.setHeight(height);
        asset.setIsPublic(true);
        try {
            return mediaAssetService.save(asset);
        } catch (DuplicateKeyException race) {
            MediaAsset other = findByStorageKey(storageKey);
            if (other == null) {
                throw race;
            }
            return isUsable(other, publisher.getId()) ? other : null;
        }
    }

    private MediaAsset findByStorageKey(String storageKey) {
        return mediaAssetMapper.selectOne(new QueryWrapper<MediaAsset>()
                .eq("storage_key", storageKey));
    }

    private boolean isUsable(MediaAsset asset, Long publisherId) {
        return publisherId.equals(asset.getOwnerId())
                && MediaAssetService.PURPOSE_ITEM.equals(asset.getPurpose())
                && Boolean.TRUE.equals(asset.getIsPublic());
    }

    private byte[] readResource(String filename) throws IOException {
        var resource = new ClassPathResource(RESOURCE_PREFIX + filename);
        if (!resource.exists()) {
            throw new IOException("演示图片资源不存在");
        }
        byte[] raw;
        try (InputStream input = resource.getInputStream()) {
            raw = input.readAllBytes();
        }
        String contentType = detectContentType(raw);
        // 资源本身已无个人信息；读取时再做一次结构清理，防止后续换图带入元数据。
        return ImagePrivacy.sanitize(raw, contentType);
    }

    private void writeResource(String filename, Path destination) throws IOException {
        byte[] content = readResource(filename);
        Files.createDirectories(destination.getParent());
        try {
            Files.write(destination, content, StandardOpenOption.CREATE_NEW);
        } catch (FileAlreadyExistsException ignored) {
            // Reuse the deterministic file from an earlier startup.
        }
    }

    private String detectContentType(byte[] content) {
        if (content.length >= 3 && (content[0] & 0xFF) == 0xFF
                && (content[1] & 0xFF) == 0xD8 && (content[2] & 0xFF) == 0xFF) {
            return "image/jpeg";
        }
        if (content.length >= 8 && (content[0] & 0xFF) == 0x89 && content[1] == 0x50
                && content[2] == 0x4E && content[3] == 0x47 && content[4] == 0x0D
                && content[5] == 0x0A && content[6] == 0x1A && content[7] == 0x0A) {
            return "image/png";
        }
        if (content.length >= 6 && content[0] == 'G' && content[1] == 'I'
                && content[2] == 'F' && content[3] == '8'
                && (content[4] == '7' || content[4] == '9') && content[5] == 'a') {
            return "image/gif";
        }
        throw new IllegalArgumentException("演示图片格式不支持");
    }
}
