package com.example.lostfound.service;

import com.example.lostfound.entity.User;

public interface UserService {

    User findByOpenid(String openid);

    User findByStudentId(String studentId);

    User findById(Long id);

    User save(User user);

    User update(User user);

    void updateStatus(Long id, String status);

    void clearCertificationIdentity(Long id);

    boolean isAuthenticated(Long userId);
}
