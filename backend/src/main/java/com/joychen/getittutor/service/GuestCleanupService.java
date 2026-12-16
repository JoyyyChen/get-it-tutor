package com.joychen.getittutor.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.joychen.getittutor.entity.TutorUser;
import com.joychen.getittutor.mapper.TutorUserMapper;
import com.joychen.getittutor.vector.KnowledgeVectorGateway;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.util.List;

@Slf4j
@Service
@RequiredArgsConstructor
public class GuestCleanupService {

    private final TutorUserMapper tutorUserMapper;
    private final KnowledgeVectorGateway knowledgeVectorGateway;

    @Scheduled(cron = "0 0 * * * *")
    public int cleanupExpiredGuests() {
        OffsetDateTime now = OffsetDateTime.now();
        List<TutorUser> expiredGuests = tutorUserMapper.selectList(
                new LambdaQueryWrapper<TutorUser>()
                        .eq(TutorUser::getIsGuest, true)
                        .lt(TutorUser::getExpiresAt, now)
        );

        int deletedCount = 0;
        for (TutorUser guest : expiredGuests) {
            if (cleanupSingleGuest(guest.getId())) {
                deletedCount++;
            }
        }

        if (deletedCount > 0) {
            log.info("Cleaned up {} expired guest accounts", deletedCount);
        }
        return deletedCount;
    }

    @Transactional
    public boolean cleanupSingleGuest(Long userId) {
        onUserDeleted(userId);
        int affected = tutorUserMapper.deleteById(userId);
        return affected > 0;
    }

    /**
     * 预留扩展点：第 3 次变更接入 PgVector 后在此清理该用户的 personal_point 向量数据。
     */
    protected void onUserDeleted(Long userId) {
        knowledgeVectorGateway.deleteByUserId(userId);
    }
}
