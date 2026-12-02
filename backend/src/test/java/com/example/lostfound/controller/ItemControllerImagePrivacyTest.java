package com.example.lostfound.controller;

import com.example.lostfound.entity.Item;
import com.example.lostfound.mapper.ItemMapper;
import com.example.lostfound.service.ApplicationService;
import com.example.lostfound.service.ConversationService;
import com.example.lostfound.service.ItemService;
import com.example.lostfound.service.MediaAssetService;
import com.example.lostfound.service.UserService;
import tools.jackson.databind.json.JsonMapper;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class ItemControllerImagePrivacyTest {
    private final ItemService items = mock(ItemService.class);
    private final ItemMapper mapper = mock(ItemMapper.class);
    private final ItemController controller = new ItemController(items, mapper,
            mock(UserService.class), mock(ApplicationService.class), mock(ConversationService.class),
            mock(MediaAssetService.class), new JsonMapper());

    @Test
    void publicDetailOmitsLegacyUrlsWithoutChangingStoredImageReferences() throws Exception {
        Item original = new Item();
        original.setId(7L);
        original.setStatus("active");
        original.setImages("[\"/images/13800000000.jpg\",42,\"43\"]");
        when(items.findById(7L)).thenReturn(original);

        Item response = (Item) controller.detail(7L).getBody();

        assertThat(response).isNotNull();
        assertThat(response.getImages()).isEqualTo("[42,43]");
        assertThat(response.getLegacyImagesPresent()).isTrue();
        assertThat(response.getImages()).doesNotContain("13800000000");
        assertThat(new JsonMapper().writeValueAsString(response))
                .contains("\"legacyImagesPresent\":true")
                .doesNotContain("13800000000");
        assertThat(original.getImages()).contains("/images/13800000000.jpg");
    }

    @Test
    void malformedHistoricalImagesAreNotReturnedToPublicClients() {
        Item original = new Item();
        original.setId(8L);
        original.setStatus("active");
        original.setImages("/images/old.jpg");
        when(items.findById(8L)).thenReturn(original);

        Item response = (Item) controller.detail(8L).getBody();

        assertThat(response).isNotNull();
        assertThat(response.getImages()).isEqualTo("[]");
        assertThat(response.getLegacyImagesPresent()).isTrue();
    }

    @Test
    void resolveResponseAlsoMasksHistoricalTitleAndImageUrl() {
        Item original = new Item();
        original.setId(9L);
        original.setPublisherId(7L);
        original.setStatus("active");
        original.setTitle("联系 138 0000 0000");
        original.setImages("[\"/images/old.jpg\",42]");
        when(mapper.lockById(9L)).thenReturn(original);

        @SuppressWarnings("unchecked")
        var body = (java.util.Map<String, Object>) controller.resolve(7L, 9L).getBody();
        Item response = (Item) body.get("item");

        assertThat(response.getTitle()).isEqualTo("联系 [已隐藏联系方式]");
        assertThat(response.getImages()).isEqualTo("[42]");
        assertThat(original.getTitle()).isEqualTo("联系 138 0000 0000");
        assertThat(original.getImages()).contains("/images/old.jpg");
    }
}
