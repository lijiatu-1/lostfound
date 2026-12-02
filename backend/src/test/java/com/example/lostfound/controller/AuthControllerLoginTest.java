package com.example.lostfound.controller;

import com.example.lostfound.entity.User;
import com.example.lostfound.service.CertificationService;
import com.example.lostfound.service.MediaAssetService;
import com.example.lostfound.service.MessageService;
import com.example.lostfound.service.UserService;
import com.example.lostfound.service.WechatSessionClient;
import com.example.lostfound.util.JwtUtil;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.ResponseEntity;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class AuthControllerLoginTest {

    private final UserService users = mock(UserService.class);
    private final MessageService messages = mock(MessageService.class);
    private final JwtUtil jwt = mock(JwtUtil.class);
    private final WechatSessionClient wechat = mock(WechatSessionClient.class);
    private AuthController controller;

    @BeforeEach
    void setUp() {
        controller = new AuthController(users, messages, mock(CertificationService.class), jwt,
                mock(MediaAssetService.class), wechat);
    }

    @Test
    void developmentMockLoginDoesNotCallWechat() {
        ReflectionTestUtils.setField(controller, "activeProfile", "dev");
        User user = existingUser();
        when(users.findByOpenid("mock_demo")).thenReturn(user);
        when(jwt.generateToken(7L)).thenReturn("test-token");
        when(messages.countUnread(7L)).thenReturn(0);

        ResponseEntity<Map<String, Object>> response = controller.login(Map.of("code", "mock_demo"));

        assertThat(response.getStatusCode().value()).isEqualTo(200);
        assertThat(response.getBody()).containsEntry("token", "test-token");
        verifyNoInteractions(wechat);
    }

    @Test
    void productionMockCodeIsRejectedWithoutCallingWechat() {
        ReflectionTestUtils.setField(controller, "activeProfile", "prod");

        ResponseEntity<Map<String, Object>> response = controller.login(Map.of("code", "mock_demo"));

        assertThat(response.getStatusCode().value()).isEqualTo(400);
        assertThat(response.getBody()).containsEntry("success", false);
        verifyNoInteractions(wechat, users);
    }

    @Test
    void realLoginUsesWechatResult() {
        ReflectionTestUtils.setField(controller, "activeProfile", "prod");
        when(wechat.exchangeCodeForOpenid("real-code")).thenReturn("real-openid");
        when(users.findByOpenid("real-openid")).thenReturn(existingUser());
        when(jwt.generateToken(7L)).thenReturn("test-token");
        when(messages.countUnread(7L)).thenReturn(0);

        ResponseEntity<Map<String, Object>> response = controller.login(Map.of("code", "real-code"));

        assertThat(response.getStatusCode().value()).isEqualTo(200);
        assertThat(response.getBody()).containsEntry("token", "test-token");
    }

    private User existingUser() {
        User user = new User();
        user.setId(7L);
        user.setOpenid("real-openid");
        user.setStatus("authorized");
        return user;
    }
}
