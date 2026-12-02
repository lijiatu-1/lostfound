package com.example.lostfound.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.example.lostfound.entity.User;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.util.List;

@Mapper
public interface UserMapper extends BaseMapper<User> {

    @Select("SELECT * FROM users WHERE openid = #{openid}")
    User findByOpenid(@Param("openid") String openid);

    @Select("SELECT * FROM users WHERE student_id = #{studentId} LIMIT 1")
    User findByStudentId(@Param("studentId") String studentId);

    @Select("SELECT * FROM users WHERE status = #{status}")
    List<User> findByStatus(@Param("status") String status);

    @Update("UPDATE users SET real_name = NULL, student_id = NULL, "
            + "status = 'unauthorized', updated_at = CURRENT_TIMESTAMP WHERE id = #{userId}")
    int clearCertificationIdentity(@Param("userId") Long userId);
}
