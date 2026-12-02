package com.example.lostfound.controller;

import com.example.lostfound.entity.User;
import com.example.lostfound.service.CertificationService;
import com.example.lostfound.service.MediaAssetService;
import com.example.lostfound.service.MessageService;
import com.example.lostfound.service.UserService;
import com.example.lostfound.service.WechatSessionClient;
import com.example.lostfound.util.JwtUtil;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

class AuthControllerProfileTest {
    @Test
    void rejectsPhoneNumberInPublicNickname() {
        UserService users = mock(UserService.class);
        JwtUtil jwt = mock(JwtUtil.class);
        AuthController controller = new AuthController(users, mock(MessageService.class),
                mock(CertificationService.class), jwt, mock(MediaAssetService.class),
                mock(WechatSessionClient.class));
        when(jwt.extractToken("Bearer token")).thenReturn("token");
        when(jwt.getUserIdFromToken("token")).thenReturn(7L);
        when(users.findById(7L)).thenReturn(new User());

        var response = controller.updateProfile("Bearer token", Map.of("nickname", "联系 138-0000-0000"));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        verify(users, never()).update(any());
    }

    @Test
    void rejectsBlankNicknameInsteadOfReportingASuccessfulNoOp() {
        UserService users = mock(UserService.class);
        JwtUtil jwt = mock(JwtUtil.class);
        AuthController controller = new AuthController(users, mock(MessageService.class),
                mock(CertificationService.class), jwt, mock(MediaAssetService.class),
                mock(WechatSessionClient.class));
        when(jwt.extractToken("Bearer token")).thenReturn("token");
        when(jwt.getUserIdFromToken("token")).thenReturn(7L);
        when(users.findById(7L)).thenReturn(new User());

        var response = controller.updateProfile("Bearer token", Map.of("nickname", "   "));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        verify(users, never()).update(any());
    }
}
