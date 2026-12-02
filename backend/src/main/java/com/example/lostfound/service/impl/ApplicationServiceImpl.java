package com.example.lostfound.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.example.lostfound.entity.Application;
import com.example.lostfound.entity.Conversation;
import com.example.lostfound.entity.Item;
import com.example.lostfound.entity.User;
import com.example.lostfound.mapper.ApplicationMapper;
import com.example.lostfound.mapper.ItemMapper;
import com.example.lostfound.service.ApplicationService;
import com.example.lostfound.service.ConversationService;
import com.example.lostfound.service.MessageService;
import com.example.lostfound.service.UserService;
import com.example.lostfound.util.ContactRedaction;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

@Service
public class ApplicationServiceImpl implements ApplicationService {
    private final ApplicationMapper applications;
    private final ItemMapper items;
    private final ConversationService conversations;
    private final MessageService notifications;
    private final UserService users;

    public ApplicationServiceImpl(ApplicationMapper applications, ItemMapper items,
                                  ConversationService conversations, MessageService notifications,
                                  UserService users) {
        this.applications = applications;
        this.items = items;
        this.conversations = conversations;
        this.notifications = notifications;
        this.users = users;
    }

    @Override public Application findById(Long id) { return applications.selectById(id); }
    @Override
    public List<Application> findByItemId(Long itemId) {
        List<Application> result = applications.findByItemId(itemId);
        if (result.isEmpty()) return result;
        Item item = items.selectById(itemId);
        String title = item == null ? "物品已移除" : ContactRedaction.maskPhone(item.getTitle());
        Map<Long, String> nameById = new HashMap<>();
        result.forEach(application -> {
            application.setItemTitle(title);
            Long applicantId = application.getApplicantId();
            String name = applicantId == null ? "同学" : nameById.computeIfAbsent(applicantId, id -> {
                User applicant = users.findById(id);
                if (applicant == null || applicant.getNickname() == null || applicant.getNickname().isBlank()) {
                    return "同学";
                }
                return ContactRedaction.maskPhone(applicant.getNickname());
            });
            application.setApplicantName(name);
        });
        return result;
    }
    @Override
    public List<Application> findByApplicantId(Long id) {
        List<Application> result = applications.findByApplicantId(id);
        if (result.isEmpty()) return result;
        Map<Long, Item> itemById = items.selectByIds(result.stream()
                .map(Application::getItemId).distinct().toList()).stream()
                .collect(Collectors.toMap(Item::getId, item -> item));
        result.forEach(application -> {
            Item item = itemById.get(application.getItemId());
            application.setItemTitle(item == null ? "物品已移除" : ContactRedaction.maskPhone(item.getTitle()));
            application.setItemRemoved(item == null || "deleted".equals(item.getStatus()));
        });
        return result;
    }
    @Override public Application findByItemAndApplicant(Long itemId, Long userId, String type) {
        return applications.findByItemAndApplicant(itemId, userId, type);
    }

    @Override
    @Transactional
    public Application save(Application application) {
        if (application.getId() == null) {
            application.setStatus("pending");
            application.setCreatedAt(LocalDateTime.now());
            applications.insert(application);
        } else {
            applications.updateById(application);
        }
        return application;
    }

    @Override
    @Transactional
    public Application submit(Long userId, Long itemId, String content) {
        if (itemId == null || itemId <= 0 || content == null || content.isBlank() || content.length() > 500) {
            throw new IllegalArgumentException("物品 ID 和 1 到 500 字申请内容均为必填");
        }
        if (!users.isAuthenticated(userId)) {
            throw new SecurityException("请先完成校园卡认证");
        }
        Item item = items.lockById(itemId);
        if (item == null) throw new IllegalArgumentException("物品不存在");
        if (!"active".equals(item.getStatus()) || item.getExpireAt() == null
                || !item.getExpireAt().isAfter(LocalDateTime.now())) {
            throw new IllegalStateException("该物品目前不接受申请");
        }
        if (userId.equals(item.getPublisherId())) {
            throw new IllegalArgumentException("不能申请自己发布的物品");
        }
        String type = "found".equals(item.getType()) ? "claim" : "help";
        Application application = new Application();
        application.setItemId(itemId);
        application.setApplicantId(userId);
        application.setType(type);
        application.setContent(content.trim());
        application.setStatus("pending");
        application.setCreatedAt(LocalDateTime.now());
        try {
            applications.insert(application);
        } catch (DuplicateKeyException e) {
            throw new IllegalArgumentException("您已提交过此物品的申请");
        }
        User applicant = users.findById(userId);
        String name = applicant != null && applicant.getNickname() != null ? applicant.getNickname() : "用户";
        if ("claim".equals(type)) notifications.sendClaimApplyMessage(item.getPublisherId(), itemId, name);
        else notifications.sendHelpOfferMessage(item.getPublisherId(), itemId, name);
        return application;
    }

    @Override
    @Transactional
    public Long handle(Long applicationId, Long publisherId, String action) {
        if (!"accept".equals(action) && !"reject".equals(action)) {
            throw new IllegalArgumentException("action 必须为 accept 或 reject");
        }
        Application first = applications.selectById(applicationId);
        if (first == null) throw new IllegalArgumentException("申请不存在");
        Item item = items.lockById(first.getItemId());
        if (item == null) throw new IllegalArgumentException("物品不存在");
        if (!publisherId.equals(item.getPublisherId())) throw new SecurityException("无权处理此申请");
        Application current = applications.selectById(applicationId);
        if (!"active".equals(item.getStatus()) || !"pending".equals(current.getStatus())) {
            throw new IllegalStateException("物品或申请状态已变化，请刷新后重试");
        }
        if (item.getExpireAt() == null || !item.getExpireAt().isAfter(LocalDateTime.now())) {
            throw new IllegalStateException("物品已过期，请先延期后处理申请");
        }
        if ("reject".equals(action)) {
            current.setStatus("rejected");
            applications.updateById(current);
            notifications.sendSystemNotice(current.getApplicantId(), "申请被拒绝", "您对“" + item.getTitle() + "”的申请未通过");
            return null;
        }
        // The item row lock serializes approvals and new applications.
        item.setStatus("processing");
        items.updateById(item);
        current.setStatus("accepted");
        applications.updateById(current);
        // 防御性处理异常历史数据：同一物品只允许一条 accepted 申请。
        closeAcceptedApplications(item.getId(), current.getId(), "已有新的处理中申请");
        List<Application> pending = applications.selectList(new QueryWrapper<Application>()
                .eq("item_id", item.getId()).eq("status", "pending"));
        for (Application other : pending) {
            other.setStatus("closed");
            applications.updateById(other);
            notifications.sendSystemNotice(other.getApplicantId(), "申请已关闭", "物品“" + item.getTitle() + "”已有处理中的申请");
        }
        // 关闭异常遗留的旧会话，再为本次批准创建唯一新会话。
        conversations.closeByItemId(item.getId());
        Conversation conversation = conversations.createForAcceptedApplication(current, publisherId);
        notifications.sendSystemNotice(current.getApplicantId(), "申请通过", "您对“" + item.getTitle() + "”的申请已通过，可进入私信沟通");
        return conversation.getId();
    }

    @Override
    @Transactional
    public void closePendingByItemId(Long itemId) {
        List<Application> pending = applications.selectList(new QueryWrapper<Application>()
                .eq("item_id", itemId).eq("status", "pending"));
        if (pending.isEmpty()) {
            return;
        }
        Item item = items.selectById(itemId);
        String title = item == null ? "物品已移除" : item.getTitle();
        for (Application application : pending) {
            application.setStatus("closed");
            applications.updateById(application);
            if (application.getApplicantId() != null) {
                notifications.sendSystemNotice(application.getApplicantId(), "申请已关闭",
                        "物品“" + title + "”已结案或删除，申请已关闭");
            }
        }
    }

    @Override
    @Transactional
    public void closeAcceptedByItemId(Long itemId) {
        closeAcceptedApplications(itemId, null, "已重新开放");
    }

    private void closeAcceptedApplications(Long itemId, Long keepApplicationId, String reason) {
        QueryWrapper<Application> query = new QueryWrapper<Application>()
                .eq("item_id", itemId).eq("status", "accepted");
        if (keepApplicationId != null) {
            query.ne("id", keepApplicationId);
        }
        List<Application> accepted = applications.selectList(query);
        if (accepted.isEmpty()) {
            return;
        }
        Item item = items.selectById(itemId);
        String title = item == null ? "物品已移除" : item.getTitle();
        for (Application application : accepted) {
            application.setStatus("closed");
            applications.updateById(application);
            if (application.getApplicantId() != null) {
                notifications.sendSystemNotice(application.getApplicantId(), "申请已关闭",
                        "物品“" + title + "”" + reason + "，原申请已关闭");
            }
        }
    }

    @Override
    @Transactional
    public void deleteByItemId(Long itemId) {
        applications.delete(new QueryWrapper<Application>().eq("item_id", itemId));
    }
}
