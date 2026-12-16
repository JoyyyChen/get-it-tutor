package com.joychen.getittutor.vector;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.joychen.getittutor.entity.TutorKnowledgePoint;
import com.joychen.getittutor.mapper.TutorKnowledgePointMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

@Component
@RequiredArgsConstructor
@ConditionalOnProperty(name = "app.vector.pgvector-enabled", havingValue = "false", matchIfMissing = true)
public class InMemoryKnowledgeVectorGateway implements KnowledgeVectorGateway {

    private final TutorKnowledgePointMapper tutorKnowledgePointMapper;

    private final Map<String, PublicKbChunk> publicKbStore = new ConcurrentHashMap<>();
    private final Map<String, PersonalVectorRecord> personalStore = new ConcurrentHashMap<>();
    private final Set<Long> syncedUsers = ConcurrentHashMap.newKeySet();

    private volatile boolean simulateVectorFailure = false;

    public void setSimulateVectorFailure(boolean simulateVectorFailure) {
        this.simulateVectorFailure = simulateVectorFailure;
    }

    public void clearAll() {
        publicKbStore.clear();
        personalStore.clear();
        syncedUsers.clear();
        simulateVectorFailure = false;
    }

    @Override
    public boolean hasPublicKbVersion(String docSlug, String docVersion) {
        return publicKbStore.values().stream()
                .anyMatch(c -> c.docSlug().equals(docSlug) && c.docVersion().equals(docVersion));
    }

    @Override
    public void replacePublicKbDocument(String docSlug, String docVersion, List<PublicKbChunk> chunks) {
        publicKbStore.entrySet().removeIf(entry -> entry.getValue().docSlug().equals(docSlug));
        for (PublicKbChunk chunk : chunks) {
            String docId = PersonalPointDocumentFormatter.publicKbChunkDocId(chunk.docSlug(), chunk.chunkIndex());
            publicKbStore.put(docId, chunk);
        }
    }

    @Override
    public List<PublicKbHit> searchPublicKb(String query, int topK) {
        if (query == null || query.isBlank() || topK <= 0) {
            return List.of();
        }
        return publicKbStore.values().stream()
                .map(chunk -> new PublicKbHit(
                        chunk.docSlug(),
                        chunk.title(),
                        chunk.content(),
                        PersonalPointDocumentFormatter.computeSimilarity(query, chunk.title() + "\n" + chunk.content()),
                        chunk.domains()
                ))
                .filter(hit -> hit.score() > 0.05)
                .sorted(Comparator.comparingDouble(PublicKbHit::score).reversed())
                .limit(topK)
                .toList();
    }

    @Override
    public void upsertPersonalPoint(TutorKnowledgePoint point) {
        if (point == null || point.getUserId() == null || point.getId() == null) {
            return;
        }
        String docId = PersonalPointDocumentFormatter.personalPointDocId(point.getUserId(), point.getId());
        String content = PersonalPointDocumentFormatter.buildPersonalPointContent(point);
        personalStore.put(docId, new PersonalVectorRecord(
                docId,
                point.getUserId(),
                point.getId(),
                point.getName() == null ? "" : point.getName(),
                content
        ));
    }

    @Override
    public List<PersonalPointHit> searchPersonalPoints(Long userId, String query, int topK) {
        if (userId == null || query == null || query.isBlank() || topK <= 0) {
            return List.of();
        }
        if (simulateVectorFailure) {
            return keywordFallbackSearch(userId, query, topK);
        }
        ensureUserPointsSynced(userId);
        List<PersonalPointHit> hits = personalStore.values().stream()
                .filter(record -> record.userId().equals(userId))
                .map(record -> new PersonalPointHit(
                        record.pointId(),
                        record.name(),
                        PersonalPointDocumentFormatter.computeSimilarity(query, record.content()),
                        record.content()
                ))
                .filter(hit -> hit.score() > 0.05)
                .sorted(Comparator.comparingDouble(PersonalPointHit::score).reversed())
                .limit(topK)
                .toList();
        if (!hits.isEmpty()) {
            return hits;
        }
        return keywordFallbackSearch(userId, query, topK);
    }

    @Override
    public void deleteByUserId(Long userId) {
        if (userId == null) {
            return;
        }
        syncedUsers.remove(userId);
        personalStore.entrySet().removeIf(entry -> entry.getValue().userId().equals(userId));
    }

    @Override
    public long countPublicKbChunks() {
        return publicKbStore.size();
    }

    @Override
    public long countPersonalPoints(Long userId) {
        return personalStore.values().stream()
                .filter(record -> record.userId().equals(userId))
                .count();
    }

    private void ensureUserPointsSynced(Long userId) {
        if (syncedUsers.contains(userId)) {
            return;
        }
        if (countPersonalPoints(userId) == 0) {
            List<TutorKnowledgePoint> dbPoints = tutorKnowledgePointMapper.selectList(
                    new LambdaQueryWrapper<TutorKnowledgePoint>()
                            .eq(TutorKnowledgePoint::getUserId, userId)
            );
            for (TutorKnowledgePoint point : dbPoints) {
                upsertPersonalPoint(point);
            }
        }
        syncedUsers.add(userId);
    }

    private List<PersonalPointHit> keywordFallbackSearch(Long userId, String query, int topK) {
        List<TutorKnowledgePoint> points = tutorKnowledgePointMapper.selectList(
                new LambdaQueryWrapper<TutorKnowledgePoint>()
                        .eq(TutorKnowledgePoint::getUserId, userId)
        );
        return points.stream()
                .map(point -> {
                    String content = PersonalPointDocumentFormatter.buildPersonalPointContent(point);
                    double score = PersonalPointDocumentFormatter.computeSimilarity(query, content);
                    return new PersonalPointHit(point.getId(), point.getName(), score, content);
                })
                .filter(hit -> hit.score() > 0.05)
                .sorted(Comparator.comparingDouble(PersonalPointHit::score).reversed())
                .limit(topK)
                .toList();
    }

    private record PersonalVectorRecord(
            String docId,
            Long userId,
            Long pointId,
            String name,
            String content
    ) {
    }
}
