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

import java.time.LocalDate;
import java.time.OffsetDateTime;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@TableName(value = "tutor_knowledge_points", autoResultMap = true)
public class TutorKnowledgePoint {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long userId;

    private String name;

    @TableField(typeHandler = JsonbStringTypeHandler.class)
    private String domainsJson;

    private String status;

    private String evidence;

    private String stickingPoint;

    private String userWords;

    private String aiNote;

    @TableField(typeHandler = JsonbStringTypeHandler.class)
    private String keyMaterialJson;

    @TableField(typeHandler = JsonbStringTypeHandler.class)
    private String signalsJson;

    private String breakpoint;

    private String stuckReason;

    private String blockedBy;

    private Integer box;

    private LocalDate learnedAt;

    private LocalDate nextReviewDate;

    private String lastReviewResult;

    private OffsetDateTime createdAt;

    private OffsetDateTime updatedAt;
}
