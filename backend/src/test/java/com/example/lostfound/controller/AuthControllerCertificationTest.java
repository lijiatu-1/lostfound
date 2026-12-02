package com.example.lostfound.controller;

import com.example.lostfound.entity.Certification;
import com.example.lostfound.entity.User;
import com.example.lostfound.service.CertificationService;
import com.example.lostfound.service.MediaAssetService;
import com.example.lostfound.service.MessageService;
import com.example.lostfound.service.UserService;
import com.example.lostfound.service.WechatSessionClient;
import com.example.lostfound.util.JwtUtil;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.*;

class AuthControllerCertificationTest {
    private final UserService users = mock(UserService.class);
    private final MessageService messages = mock(MessageService.class);
    private final CertificationService certifications = mock(CertificationService.class);
    private final JwtUtil jwt = mock(JwtUtil.class);
    private final MediaAssetService assets = mock(MediaAssetService.class);
    private final AuthController controller = new AuthController(users, messages, certifications, jwt,
            assets, mock(WechatSessionClient.class));

    private void token(long userId) {
        when(jwt.extractToken("Bearer token")).thenReturn("token");
        when(jwt.getUserIdFromToken("token")).thenReturn(userId);
    }

    @Test
    void profileExposesPendingCertificationWithoutClaimingTheUserIsAuthorized() {
        token(7L);
        User user = new User();
        user.setId(7L);
        user.setStatus("unauthorized");
        user.setRole("user");
        when(users.findById(7L)).thenReturn(user);
        Certification pending = new Certification();
        pending.setStatus("pending");
        when(certifications.findByUserId(7L)).thenReturn(List.of(pending));

        var response = controller.getUser("Bearer token");

        assertThat(response.getStatusCode().is2xxSuccessful()).isTrue();
        assertThat(response.getBody()).containsEntry("status", "unauthorized")
                .containsEntry("certificationStatus", "pending");
    }

    @Test
    void databaseFailureWhenReadingProfileIsNotReportedAsInvalidToken() {
        token(7L);
        when(users.findById(7L)).thenThrow(new IllegalStateException("database unavailable"));

        assertThatThrownBy(() -> controller.getUser("Bearer token"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("database unavailable");
    }

    @Test
    void alreadyReviewedCertificationCannotBeReviewedAgain() {
        token(1L);
        User reviewer = new User();
        reviewer.setRole("admin");
        when(users.findById(1L)).thenReturn(reviewer);
        Certification cert = new Certification();
        cert.setStatus("rejected");
        when(certifications.lockById(2L)).thenReturn(cert);

        assertThatThrownBy(() -> controller.reviewCertification("Bearer token", 2L,
                Map.of("action", "accept"))).isInstanceOf(IllegalStateException.class);
        verify(certifications, never()).update(any());
        verify(users, never()).clearCertificationIdentity(any());
    }

    @Test
    void rejectionClearsUserIdentity() {
        token(1L);
        User reviewer = new User();
        reviewer.setRole("admin");
        when(users.findById(1L)).thenReturn(reviewer);
        Certification cert = new Certification();
        cert.setStatus("pending");
        cert.setUserId(7L);
        when(certifications.lockById(2L)).thenReturn(cert);

        var response = controller.reviewCertification("Bearer token", 2L,
                Map.of("action", "reject", "reviewMsg", "照片模糊"));

        assertThat(response.getStatusCode().is2xxSuccessful()).isTrue();
        assertThat(cert.getStatus()).isEqualTo("rejected");
        verify(users).clearCertificationIdentity(7L);
    }

    @Test
    void rejectedCertificationUsesExplicitResubmissionReset() {
        token(7L);
        Certification cert = new Certification();
        cert.setId(2L);
        cert.setStatus("rejected");
        when(certifications.findByUserId(7L)).thenReturn(List.of(cert));
        when(users.findById(7L)).thenReturn(new User());

        var response = controller.submitCertification("Bearer token", Map.of(
                "realName", "张同学", "studentId", "20260002", "cardPhotoAssetId", "9"));

        assertThat(response.getStatusCode().is2xxSuccessful()).isTrue();
        verify(certifications).resubmit(2L, "张同学", "20260002", "9");
        verify(certifications, never()).update(any());
    }

    @Test
    void studentIdAlreadyHeldByAnotherAccountCannotBeSubmitted() {
        token(7L);
        User holder = new User();
        holder.setId(8L);
        when(users.findByStudentId("20260002")).thenReturn(holder);

        var response = controller.submitCertification("Bearer token", Map.of(
                "realName", "张同学", "studentId", "20260002", "cardPhotoAssetId", "9"));

        assertThat(response.getStatusCode().value()).isEqualTo(409);
        verify(certifications, never()).save(any());
        verify(certifications, never()).resubmit(any(), any(), any(), any());
    }
}
