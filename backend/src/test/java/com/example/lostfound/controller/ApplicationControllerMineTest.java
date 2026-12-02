package com.example.lostfound.controller;

import com.example.lostfound.entity.Application;
import com.example.lostfound.entity.Item;
import com.example.lostfound.service.ApplicationService;
import com.example.lostfound.service.ItemService;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

class ApplicationControllerMineTest {
    private final ApplicationService applications = mock(ApplicationService.class);
    private final ItemService items = mock(ItemService.class);
    private final ApplicationController controller = new ApplicationController(applications, items);

    @Test
    void readsOnlyCurrentApplicantsClaimForFoundItem() {
        Item item = new Item();
        item.setType("found");
        when(items.findById(9L)).thenReturn(item);
        Application own = new Application();
        own.setId(4L);
        own.setApplicantId(7L);
        when(applications.findByItemAndApplicant(9L, 7L, "claim")).thenReturn(own);

        var response = controller.mineForItem(7L, 9L);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(((Map<?, ?>) response.getBody()).get("application")).isSameAs(own);
        verify(applications).findByItemAndApplicant(9L, 7L, "claim");
    }

    @Test
    void missingApplicationReturnsNullWithoutQueryingAnotherApplicant() {
        Item item = new Item();
        item.setType("lost");
        when(items.findById(9L)).thenReturn(item);

        var response = controller.mineForItem(7L, 9L);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(((Map<?, ?>) response.getBody()).get("application")).isNull();
        verify(applications).findByItemAndApplicant(9L, 7L, "help");
        verifyNoMoreInteractions(applications);
    }
}
