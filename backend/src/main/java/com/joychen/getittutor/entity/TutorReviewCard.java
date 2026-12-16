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
@TableName(value = "tutor_review_cards", autoResultMap = true)
public class TutorReviewCard {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long userId;

    private Long primaryPointId;

    @TableField(typeHandler = JsonbStringTypeHandler.class)
    private String relatedPointIdsJson;

    private String slug;

    private String title;

    private String front;

    @TableField(typeHandler = JsonbStringTypeHandler.class)
    private String backJson;

    private OffsetDateTime createdAt;

    private OffsetDateTime updatedAt;
}
