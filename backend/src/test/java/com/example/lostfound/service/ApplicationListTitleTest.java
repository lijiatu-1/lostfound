package com.example.lostfound.service;

import com.example.lostfound.entity.Application;
import com.example.lostfound.entity.Item;
import com.example.lostfound.entity.User;
import com.example.lostfound.mapper.ApplicationMapper;
import com.example.lostfound.mapper.ItemMapper;
import com.example.lostfound.service.impl.ApplicationServiceImpl;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.Mockito.*;

class ApplicationListTitleTest {
    @Test
    void myApplicationsIncludeMaskedItemTitlesWithoutChangingStoredItems() {
        ApplicationMapper applications = mock(ApplicationMapper.class);
        ItemMapper items = mock(ItemMapper.class);
        ApplicationServiceImpl service = new ApplicationServiceImpl(applications, items,
                mock(ConversationService.class), mock(MessageService.class), mock(UserService.class));
        Application first = new Application();
        first.setId(3L);
        first.setItemId(9L);
        Application removed = new Application();
        removed.setId(4L);
        removed.setItemId(10L);
        Application missing = new Application();
        missing.setId(5L);
        missing.setItemId(11L);
        when(applications.findByApplicantId(7L)).thenReturn(List.of(first, removed, missing));
        Item item = new Item();
        item.setId(9L);
        item.setTitle("黑色水杯 联系 138 0000 0000");
        item.setStatus("active");
        Item deletedItem = new Item();
        deletedItem.setId(10L);
        deletedItem.setTitle("旧雨伞");
        deletedItem.setStatus("deleted");
        when(items.selectByIds(anyCollection())).thenReturn(List.of(item, deletedItem));

        List<Application> result = service.findByApplicantId(7L);

        assertThat(result).extracting(Application::getItemTitle)
                .containsExactly("黑色水杯 联系 [已隐藏联系方式]", "旧雨伞", "物品已移除");
        assertThat(result).extracting(Application::getItemRemoved)
                .containsExactly(false, true, true);
        assertThat(item.getTitle()).isEqualTo("黑色水杯 联系 138 0000 0000");
        verify(items, times(1)).selectByIds(anyCollection());
    }

    @Test
    void receivedApplicationsIdentifyTheItemAndApplicantWithoutExposingLegacyPhoneNumbers() {
        ApplicationMapper applications = mock(ApplicationMapper.class);
        ItemMapper items = mock(ItemMapper.class);
        UserService users = mock(UserService.class);
        ApplicationServiceImpl service = new ApplicationServiceImpl(applications, items,
                mock(ConversationService.class), mock(MessageService.class), users);
        Application first = new Application();
        first.setApplicantId(7L);
        Application second = new Application();
        second.setApplicantId(7L);
        when(applications.findByItemId(9L)).thenReturn(List.of(first, second));
        Item item = new Item();
        item.setTitle("蓝色钱包 138-0000-0000");
        when(items.selectById(9L)).thenReturn(item);
        User applicant = new User();
        applicant.setNickname("小李 139 0000 0000");
        when(users.findById(7L)).thenReturn(applicant);

        List<Application> result = service.findByItemId(9L);

        assertThat(result).extracting(Application::getItemTitle)
                .containsExactly("蓝色钱包 [已隐藏联系方式]", "蓝色钱包 [已隐藏联系方式]");
        assertThat(result).extracting(Application::getApplicantName)
                .containsExactly("小李 [已隐藏联系方式]", "小李 [已隐藏联系方式]");
        assertThat(item.getTitle()).isEqualTo("蓝色钱包 138-0000-0000");
        verify(users, times(1)).findById(7L);
    }
}
