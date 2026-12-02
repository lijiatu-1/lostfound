package com.example.lostfound.controller;

import com.example.lostfound.entity.Comment;
import com.example.lostfound.entity.Item;
import com.example.lostfound.mapper.ItemMapper;
import com.example.lostfound.service.CommentService;
import com.example.lostfound.service.ItemService;
import com.example.lostfound.service.UserService;
import com.example.lostfound.util.JwtUtil;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

class CommentPrivacyTest {
    private final CommentService comments = mock(CommentService.class);
    private final ItemService items = mock(ItemService.class);
    private final ItemMapper itemMapper = mock(ItemMapper.class);
    private final UserService users = mock(UserService.class);
    private final JwtUtil jwt = mock(JwtUtil.class);
    private final CommentController controller = new CommentController(comments, items, itemMapper, users, jwt);

    @Test
    void rejectsPhoneNumberWithSpacesBeforeSaving() {
        when(jwt.extractToken("Bearer token")).thenReturn("token");
        when(jwt.getUserIdFromToken("token")).thenReturn(7L);
        when(users.isAuthenticated(7L)).thenReturn(true);

        var response = controller.createComment("Bearer token",
                Map.of("itemId", 9L, "content", "联系 138 0000 0000"));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        verify(comments, never()).save(any());
    }

    @Test
    void malformedCommentFieldsReturnBadRequestWithoutLockingOrSaving() {
        when(jwt.extractToken("Bearer token")).thenReturn("token");
        when(jwt.getUserIdFromToken("token")).thenReturn(7L);
        when(users.isAuthenticated(7L)).thenReturn(true);

        assertThat(controller.createComment("Bearer token", Map.of("itemId", "9", "content", "线索"))
                .getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(controller.createComment("Bearer token", Map.of("itemId", 9.5, "content", "线索"))
                .getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(controller.createComment("Bearer token", Map.of("itemId", 9, "content", 123))
                .getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(controller.createComment("Bearer token", null)
                .getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        verifyNoInteractions(itemMapper, comments);
    }

    @Test
    void validPublicCommentLocksTheItemBeforeSaving() {
        when(jwt.extractToken("Bearer token")).thenReturn("token");
        when(jwt.getUserIdFromToken("token")).thenReturn(7L);
        when(users.isAuthenticated(7L)).thenReturn(true);
        Item item = new Item();
        item.setType("lost");
        item.setStatus("active");
        item.setPublisherId(8L);
        item.setExpireAt(java.time.LocalDateTime.now().plusDays(1));
        when(itemMapper.lockById(9L)).thenReturn(item);
        when(comments.save(any())).thenAnswer(invocation -> invocation.getArgument(0));

        var response = controller.createComment("Bearer token", Map.of("itemId", 9L, "content", "在图书馆见过"));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        var inOrder = inOrder(itemMapper, comments);
        inOrder.verify(itemMapper).lockById(9L);
        inOrder.verify(comments).save(any());
    }

    @Test
    void masksPhoneNumberInHistoricalPublicComments() {
        Item item = new Item();
        item.setStatus("active");
        when(items.findById(9L)).thenReturn(item);
        Comment old = new Comment();
        old.setId(3L);
        old.setItemId(9L);
        old.setUserId(7L);
        old.setContent("联系 138-0000-0000");
        when(comments.findByItemId(9L)).thenReturn(List.of(old));
        var author = new com.example.lostfound.entity.User();
        author.setNickname("王同学 139 0000 0000");
        when(users.findById(7L)).thenReturn(author);

        var response = controller.getCommentsByItem(9L);

        assertThat(response.getBody()).hasSize(1);
        assertThat(response.getBody().get(0).get("content"))
                .isEqualTo("联系 [已隐藏联系方式]");
        assertThat(response.getBody().get(0).get("nickname"))
                .isEqualTo("王同学 [已隐藏联系方式]");
    }
}
