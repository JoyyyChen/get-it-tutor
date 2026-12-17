package com.joychen.getittutor.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.OffsetDateTime;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@TableName("tutor_review_logs")
public class TutorReviewLog {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long userId;

    private Long pointId;

    private String result;

    private String via;

    private String note;

    private OffsetDateTime reviewedAt;

    private Long cardId;

    private Integer boxBefore;

    private Integer boxAfter;

    private String statusBefore;

    private String statusAfter;

    private Integer stageReached;
}
