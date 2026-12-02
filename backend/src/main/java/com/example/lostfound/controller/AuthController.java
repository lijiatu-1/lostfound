package com.example.lostfound.controller;

import com.example.lostfound.entity.Certification;
import com.example.lostfound.entity.User;
import com.example.lostfound.service.CertificationService;
import com.example.lostfound.service.MessageService;
import com.example.lostfound.service.MediaAssetService;
import com.example.lostfound.service.UserService;
import com.example.lostfound.service.WechatSessionClient;
import com.example.lostfound.util.JwtUtil;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.ResponseEntity;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.util.HashMap;
import java.util.Map;

@RestController
@RequestMapping("/api/auth")
public class AuthController {

    private static final Logger log = LoggerFactory.getLogger(AuthController.class);
    private static final java.util.regex.Pattern PUBLIC_PHONE =
            java.util.regex.Pattern.compile("(?<![0-9])1[3-9](?:[\\s-]?[0-9]){9}(?![0-9])");

    private final UserService userService;
    private final MessageService messageService;
    private final CertificationService certificationService;
    private final JwtUtil jwtUtil;
    private final MediaAssetService mediaAssets;
    private final WechatSessionClient wechatSessionClient;

    public AuthController(UserService userService, MessageService messageService,
                          CertificationService certificationService, JwtUtil jwtUtil,
                          MediaAssetService mediaAssets, WechatSessionClient wechatSessionClient) {
        this.userService = userService;
        this.messageService = messageService;
        this.certificationService = certificationService;
        this.jwtUtil = jwtUtil;
        this.mediaAssets = mediaAssets;
        this.wechatSessionClient = wechatSessionClient;
    }

    @PostMapping("/login")
    public ResponseEntity<Map<String, Object>> login(@RequestBody Map<String, String> request) {
        String code = request.get("code");
        if (code == null || code.trim().isEmpty()) {
            Map<String, Object> error = new HashMap<>();
            error.put("success", false);
            error.put("message", "登录失败，code不能为空");
            return ResponseEntity.badRequest().body(error);
        }

        // 用 code 换取 openid
        String openid = exchangeCodeForOpenid(code);
        if (openid == null) {
            Map<String, Object> error = new HashMap<>();
            error.put("success", false);
            error.put("message", "登录失败，无法获取用户身份");
            return ResponseEntity.badRequest().body(error);
        }

        User user = userService.findByOpenid(openid);
        if (user == null) {
            user = new User();
            user.setOpenid(openid);
            user.setNickname("用户" + System.currentTimeMillis());
            user = userService.save(user);
        }

        // 检查用户是否被封禁（预留机制，目前 status 不含 banned，但提前做好防御）
        if ("banned".equals(user.getStatus())) {
            Map<String, Object> error = new HashMap<>();
            error.put("success", false);
            error.put("message", "该账号已被封禁");
            return ResponseEntity.status(403).body(error);
        }

        String token = jwtUtil.generateToken(user.getId());
        Integer unreadCount = messageService.countUnread(user.getId());

        Map<String, Object> response = new HashMap<>();
        response.put("token", token);
        response.put("user", user);
        response.put("unreadMessageCount", unreadCount);

        return ResponseEntity.ok(response);
    }

    /**
     * 调用微信 jscode2session 接口，用 code 换取 openid
     * 开发模式：仅当 spring.profiles.active=dev 时，允许 mock_ 前缀的 code
     */
    @Value("${spring.profiles.active:}")
    private String activeProfile;

    private String exchangeCodeForOpenid(String code) {
        // 开发模式：仅 dev 环境允许 mock_ 前缀的 code，防止生产环境被冒充
        if (code.startsWith("mock_")) {
            return "dev".equals(activeProfile) ? code : null;
        }
        return wechatSessionClient.exchangeCodeForOpenid(code);
    }

    @GetMapping("/user")
    public ResponseEntity<Map<String, Object>> getUser(
            @RequestHeader("Authorization") String token) {
        Long userId;
        try {
            userId = jwtUtil.getUserIdFromToken(jwtUtil.extractToken(token));
        } catch (Exception e) {
            Map<String, Object> error = new HashMap<>();
            error.put("success", false);
            error.put("message", "Token无效");
            return ResponseEntity.status(401).body(error);
        }
        User user = userService.findById(userId);
        if (user == null) {
            Map<String, Object> error = new HashMap<>();
            error.put("success", false);
            error.put("message", "用户不存在");
            return ResponseEntity.status(404).body(error);
        }
        java.util.List<Certification> existing = certificationService.findByUserId(userId);
        String certificationStatus = existing == null || existing.isEmpty()
                ? "none" : existing.get(0).getStatus();
        Map<String, Object> response = new HashMap<>();
        response.put("id", user.getId());
        response.put("nickname", user.getNickname());
        response.put("avatarUrl", user.getAvatarUrl());
        response.put("status", user.getStatus());
        response.put("role", user.getRole());
        response.put("realName", user.getRealName());
        response.put("studentId", user.getStudentId());
        response.put("certificationStatus", certificationStatus);
        response.put("createdAt", user.getCreatedAt());
        return ResponseEntity.ok(response);
    }

    @PostMapping("/certification")
    @Transactional
    public ResponseEntity<Map<String, Object>> submitCertification(
            @RequestHeader("Authorization") String token,
            @RequestBody Map<String, String> request) {
        try {
            Long userId = jwtUtil.getUserIdFromToken(jwtUtil.extractToken(token));

            String realName = request.get("realName");
            String studentId = request.get("studentId");
            String cardPhotoId = request.get("cardPhotoAssetId");

            if (realName == null || realName.trim().isEmpty() ||
                studentId == null || studentId.trim().isEmpty() ||
                cardPhotoId == null || !cardPhotoId.matches("[0-9]+")) {
                Map<String, Object> error = new HashMap<>();
                error.put("success", false);
                error.put("message", "姓名、学号和受控校园卡图片均为必填");
                return ResponseEntity.badRequest().body(error);
            }
            if (realName.trim().length() > 100 || studentId.trim().length() > 50) {
                return ResponseEntity.badRequest().body(Map.of("success", false,
                        "message", "姓名不能超过100字，学号不能超过50字"));
            }
            mediaAssets.requireOwnedAsset(userId, Long.valueOf(cardPhotoId),
                    MediaAssetService.PURPOSE_CERTIFICATION);

            User currentHolder = userService.findByStudentId(studentId.trim());
            if (currentHolder != null && !userId.equals(currentHolder.getId())) {
                return ResponseEntity.status(409).body(Map.of("success", false,
                        "message", "该学号已被其他账号使用，请联系管理员核实"));
            }

            // 检查是否已有认证记录
            java.util.List<Certification> existingList = certificationService.findByUserId(userId);
            Certification existing = (existingList != null && !existingList.isEmpty()) ? existingList.get(0) : null;
            if (existing != null && "pending".equals(existing.getStatus())) {
                Map<String, Object> error = new HashMap<>();
                error.put("success", false);
                error.put("message", "您已有待审核的认证申请");
                return ResponseEntity.badRequest().body(error);
            }
            if (existing != null && !"rejected".equals(existing.getStatus())) {
                throw new IllegalStateException("当前认证状态不能重新提交");
            }

            if (existing != null) {
                // 条件更新确保只有 rejected 可重新提交，并明确清空旧审核信息。
                certificationService.resubmit(existing.getId(), realName.trim(), studentId.trim(), cardPhotoId);
            } else {
                Certification cert = new Certification();
                cert.setUserId(userId);
                cert.setRealName(realName.trim());
                cert.setStudentId(studentId.trim());
                cert.setCardPhoto(cardPhotoId);
                cert.setStatus("pending");
                certificationService.save(cert);
            }

            // 更新用户信息
            User user = userService.findById(userId);
            user.setRealName(realName.trim());
            user.setStudentId(studentId.trim());
            userService.update(user);

            Map<String, Object> response = new HashMap<>();
            response.put("success", true);
            response.put("message", "认证申请已提交，请等待审核");
            return ResponseEntity.ok(response);
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(Map.of("success", false, "message", e.getMessage()));
        } catch (Exception e) {
            if (e instanceof RuntimeException runtime) throw runtime;
            log.error("提交认证失败", e);
            throw new RuntimeException("提交认证失败", e);
        }
    }

    @PostMapping("/certification/{id}/review")
    @Transactional
    public ResponseEntity<Map<String, Object>> reviewCertification(
            @RequestHeader("Authorization") String token,
            @PathVariable Long id,
            @RequestBody Map<String, String> request) {
        try {
            Long reviewerId = jwtUtil.getUserIdFromToken(jwtUtil.extractToken(token));
            User reviewer = userService.findById(reviewerId);

            if (reviewer == null || !"admin".equals(reviewer.getRole())) {
                Map<String, Object> error = new HashMap<>();
                error.put("success", false);
                error.put("message", "仅管理员可审核认证");
                return ResponseEntity.status(403).body(error);
            }

            Certification cert = certificationService.lockById(id);
            if (cert == null) {
                Map<String, Object> error = new HashMap<>();
                error.put("success", false);
                error.put("message", "认证记录不存在");
                return ResponseEntity.status(404).body(error);
            }
            if (!"pending".equals(cert.getStatus())) {
                throw new IllegalStateException("认证申请已处理，请刷新列表");
            }

            String action = request.get("action");
            String reviewMsg = request.get("reviewMsg");

            // 校验 action 必须是 accept 或 reject
            if (!"accept".equals(action) && !"reject".equals(action)) {
                Map<String, Object> error = new HashMap<>();
                error.put("success", false);
                error.put("message", "action必须为accept或reject");
                return ResponseEntity.badRequest().body(error);
            }

            if ("accept".equals(action)) {
                cert.setStatus("authorized");
                cert.setReviewerId(reviewerId);
                cert.setReviewMsg(reviewMsg);
                certificationService.update(cert);

                // 更新用户状态
                User user = userService.findById(cert.getUserId());
                user.setStatus("authorized");
                userService.update(user);

                // 发送系统通知
                messageService.sendSystemNotice(cert.getUserId(), "认证通过通知",
                        "恭喜！你的校园卡认证已通过，现在可以发布失物信息了。");
            } else if ("reject".equals(action)) {
                cert.setStatus("rejected");
                cert.setReviewerId(reviewerId);
                cert.setReviewMsg(reviewMsg);
                certificationService.update(cert);

                // 显式 SQL 写 NULL，不能依赖通用 updateById 的空值策略。
                userService.clearCertificationIdentity(cert.getUserId());

                messageService.sendSystemNotice(cert.getUserId(), "认证未通过",
                        "很遗憾，你的校园卡认证未通过。原因：" + (reviewMsg != null ? reviewMsg : "信息有误"));
            }

            Map<String, Object> response = new HashMap<>();
            response.put("success", true);
            response.put("message", "审核完成");
            return ResponseEntity.ok(response);
        } catch (Exception e) {
            if (e instanceof RuntimeException runtime) throw runtime;
            log.error("审核认证失败", e);
            throw new RuntimeException("审核认证失败", e);
        }
    }

    @GetMapping("/certifications/pending")
    public ResponseEntity<Map<String, Object>> getPendingCertifications(
            @RequestHeader("Authorization") String token) {
        try {
            Long userId = jwtUtil.getUserIdFromToken(jwtUtil.extractToken(token));
            User user = userService.findById(userId);

            if (user == null || !"admin".equals(user.getRole())) {
                Map<String, Object> error = new HashMap<>();
                error.put("success", false);
                error.put("message", "仅管理员可查看");
                return ResponseEntity.status(403).body(error);
            }

            java.util.List<Certification> certs = certificationService.findPending();
            Map<String, Object> response = new HashMap<>();
            response.put("certifications", certs);
            return ResponseEntity.ok(response);
        } catch (Exception e) {
            log.error("查询待审核认证失败", e);
            Map<String, Object> error = new HashMap<>();
            error.put("success", false);
            error.put("message", "查询失败");
            return ResponseEntity.status(500).body(error);
        }
    }

    @PostMapping("/profile")
    public ResponseEntity<Map<String, Object>> updateProfile(
            @RequestHeader("Authorization") String token,
            @RequestBody Map<String, String> request) {
        try {
            Long userId = jwtUtil.getUserIdFromToken(jwtUtil.extractToken(token));
            User user = userService.findById(userId);

            if (user == null) {
                Map<String, Object> error = new HashMap<>();
                error.put("success", false);
                error.put("message", "用户不存在");
                return ResponseEntity.status(404).body(error);
            }

            if (request == null || request.isEmpty()
                    || !java.util.Set.of("nickname", "avatarUrl").containsAll(request.keySet())) {
                return ResponseEntity.badRequest().body(Map.of("success", false,
                        "message", "请求缺少可修改的资料字段"));
            }
            if (request.containsKey("nickname")) {
                String nickname = request.get("nickname");
                if (nickname == null || nickname.trim().isEmpty()) {
                    return ResponseEntity.badRequest().body(Map.of("success", false,
                            "message", "昵称不能为空"));
                }
                String normalized = nickname.trim();
                if (normalized.length() > 50 || PUBLIC_PHONE.matcher(normalized).find()) {
                    return ResponseEntity.badRequest().body(Map.of("success", false,
                            "message", "昵称不能超过50字或包含电话号码"));
                }
                user.setNickname(normalized);
            }
            if (request.containsKey("avatarUrl")) {
                user.setAvatarUrl(request.get("avatarUrl"));
            }

            userService.update(user);

            Map<String, Object> response = new HashMap<>();
            response.put("success", true);
            response.put("message", "修改成功");
            return ResponseEntity.ok(response);
        } catch (Exception e) {
            log.error("修改用户资料失败", e);
            Map<String, Object> error = new HashMap<>();
            error.put("success", false);
            error.put("message", "修改失败");
            return ResponseEntity.status(500).body(error);
        }
    }
}
