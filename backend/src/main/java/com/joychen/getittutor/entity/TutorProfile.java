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
@TableName(value = "tutor_profiles", autoResultMap = true)
public class TutorProfile {

    @TableId(type = IdType.INPUT)
    private Long userId;

    private Boolean initialized;

    @TableField(typeHandler = JsonbStringTypeHandler.class)
    private String tiersJson;

    @TableField(typeHandler = JsonbStringTypeHandler.class)
    private String languagesJson;

    @TableField(typeHandler = JsonbStringTypeHandler.class)
    private String scaffoldsJson;

    @TableField(typeHandler = JsonbStringTypeHandler.class)
    private String uncheckedVocabJson;

    @TableField(typeHandler = JsonbStringTypeHandler.class)
    private String bannedWordsJson;

    @TableField(typeHandler = JsonbStringTypeHandler.class)
    private String boundariesJson;

    private OffsetDateTime updatedAt;
}
