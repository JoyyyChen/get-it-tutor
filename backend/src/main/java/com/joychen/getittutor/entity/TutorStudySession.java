package com.joychen.getittutor.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.joychen.getittutor.config.JsonbStringTypeHandler;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.OffsetDateTime;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@TableName(value = "tutor_study_sessions", autoResultMap = true)
public class TutorStudySession {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long userId;

    private Long pointId;

    private String phase;

    private String question;

    @TableField(typeHandler = JsonbStringTypeHandler.class)
    private String contextJson;

    private String status;

    private OffsetDateTime createdAt;

    private OffsetDateTime updatedAt;
}
