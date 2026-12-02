package com.example.lostfound.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.example.lostfound.entity.Certification;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.util.List;

@Mapper
public interface CertificationMapper extends BaseMapper<Certification> {

    @Select("SELECT * FROM certifications WHERE user_id = #{userId} ORDER BY created_at DESC, id DESC")
    List<Certification> findByUserId(@Param("userId") Long userId);

    @Select("SELECT * FROM certifications WHERE status = #{status} ORDER BY created_at DESC")
    List<Certification> findByStatus(@Param("status") String status);

    @Select("SELECT * FROM certifications WHERE id = #{id} FOR UPDATE")
    Certification lockById(@Param("id") Long id);

    @Update("UPDATE certifications SET real_name = #{realName}, student_id = #{studentId}, "
            + "card_photo = #{cardPhoto}, status = 'pending', reviewer_id = NULL, "
            + "review_msg = NULL, reviewed_at = NULL, created_at = CURRENT_TIMESTAMP "
            + "WHERE id = #{id} AND status = 'rejected'")
    int resetForResubmission(@Param("id") Long id, @Param("realName") String realName,
                             @Param("studentId") String studentId, @Param("cardPhoto") String cardPhoto);
}
