package com.joychen.getittutor.vector;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.joychen.getittutor.entity.TutorKnowledgePoint;
import com.joychen.getittutor.mapper.TutorKnowledgePointMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.document.Document;
import org.springframework.ai.vectorstore.SearchRequest;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.ai.vectorstore.filter.Filter;
import org.springframework.ai.vectorstore.filter.FilterExpressionBuilder;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

@Slf4j
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(name = "app.vector.pgvector-enabled", havingValue = "true")
public class PgVectorKnowledgeGateway implements KnowledgeVectorGateway {

    private static final String TABLE_NAME = "vector.tutor_vector_store";

    private final VectorStore vectorStore;
    private final JdbcTemplate jdbcTemplate;
    private final TutorKnowledgePointMapper tutorKnowledgePointMapper;

    private final Set<Long> syncedUsers = ConcurrentHashMap.newKeySet();

    @Override
    public boolean hasPublicKbVersion(String docSlug, String docVersion) {
        Integer count = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM " + TABLE_NAME
                        + " WHERE metadata ->> 'source_type' = ? AND metadata ->> 'doc_slug' = ? AND metadata ->> 'doc_version' = ?",
                Integer.class,
                SOURCE_TYPE_PUBLIC_KB, docSlug, docVersion
        );
        return count != null && count > 0;
    }

    @Override
    public void replacePublicKbDocument(String docSlug, String docVersion, List<PublicKbChunk> chunks) {
        FilterExpressionBuilder b = new FilterExpressionBuilder();
        Filter.Expression deleteFilter = b.and(
                b.eq("source_type", SOURCE_TYPE_PUBLIC_KB),
                b.eq("doc_slug", docSlug)
        ).build();
        vectorStore.delete(deleteFilter);

        List<Document> docs = new ArrayList<>();
        for (PublicKbChunk chunk : chunks) {
            String docId = PersonalPointDocumentFormatter.publicKbChunkDocId(chunk.docSlug(), chunk.chunkIndex());
            Map<String, Object> metadata = new LinkedHashMap<>();
            metadata.put("source_type", SOURCE_TYPE_PUBLIC_KB);
            metadata.put("doc_slug", chunk.docSlug());
            metadata.put("doc_version", chunk.docVersion());
            metadata.put("title", chunk.title());
            metadata.put("domains", chunk.domains());
            metadata.put("chunk_index", chunk.chunkIndex());
            docs.add(new Document(docId, chunk.content(), metadata));
        }
        if (!docs.isEmpty()) {
            vectorStore.add(docs);
        }
    }

    @Override
    public List<PublicKbHit> searchPublicKb(String query, int topK) {
        if (query == null || query.isBlank() || topK <= 0) {
            return List.of();
        }
        try {
            FilterExpressionBuilder b = new FilterExpressionBuilder();
            SearchRequest request = SearchRequest.builder()
                    .query(query)
                    .topK(topK)
                    .filterExpression(b.eq("source_type", SOURCE_TYPE_PUBLIC_KB).build())
                    .build();
            List<Document> results = vectorStore.similaritySearch(request);
            if (results == null) {
                return List.of();
            }
            return results.stream()
                    .map(doc -> new PublicKbHit(
                            stringMeta(doc, "doc_slug"),
                            stringMeta(doc, "title"),
                            doc.getText(),
                            extractScore(doc),
                            stringMeta(doc, "domains")
                    ))
                    .toList();
        } catch (Exception ex) {
            log.warn("PgVector public_kb search failed, falling back to empty result: {}", ex.getMessage());
            return List.of();
        }
    }

    @Override
    public void upsertPersonalPoint(TutorKnowledgePoint point) {
        if (point == null || point.getUserId() == null || point.getId() == null) {
            return;
        }
        String docId = PersonalPointDocumentFormatter.personalPointDocId(point.getUserId(), point.getId());
        String content = PersonalPointDocumentFormatter.buildPersonalPointContent(point);
        Map<String, Object> metadata = new LinkedHashMap<>();
        metadata.put("source_type", SOURCE_TYPE_PERSONAL_POINT);
        metadata.put("user_id", String.valueOf(point.getUserId()));
        metadata.put("point_id", String.valueOf(point.getId()));
        metadata.put("name", point.getName() == null ? "" : point.getName());
        metadata.put("status", point.getStatus() == null ? "unknown" : point.getStatus());
        metadata.put("box", point.getBox() == null ? 1 : point.getBox());

        try {
            vectorStore.delete(List.of(docId));
            vectorStore.add(List.of(new Document(docId, content, metadata)));
        } catch (Exception ex) {
            log.warn("Failed to upsert personal_point vector for userId={}, pointId={}: {}",
                    point.getUserId(), point.getId(), ex.getMessage());
        }
    }

    @Override
    public List<PersonalPointHit> searchPersonalPoints(Long userId, String query, int topK) {
        if (userId == null || query == null || query.isBlank() || topK <= 0) {
            return List.of();
        }
        ensureUserPointsSynced(userId);
        try {
            FilterExpressionBuilder b = new FilterExpressionBuilder();
            Filter.Expression filter = b.and(
                    b.eq("source_type", SOURCE_TYPE_PERSONAL_POINT),
                    b.eq("user_id", String.valueOf(userId))
            ).build();
            SearchRequest request = SearchRequest.builder()
                    .query(query)
                    .topK(topK)
                    .filterExpression(filter)
                    .build();
            List<Document> results = vectorStore.similaritySearch(request);
            if (results != null && !results.isEmpty()) {
                return results.stream()
                        .map(doc -> new PersonalPointHit(
                                parseLong(stringMeta(doc, "point_id")),
                                stringMeta(doc, "name"),
                                extractScore(doc),
                                doc.getText()
                        ))
                        .filter(hit -> hit.pointId() != null)
                        .toList();
            }
        } catch (Exception ex) {
            log.warn("PgVector personal_point search failed for userId={}, using keyword fallback: {}",
                    userId, ex.getMessage());
        }
        return keywordFallbackSearch(userId, query, topK);
    }

    @Override
    public void deleteByUserId(Long userId) {
        if (userId == null) {
            return;
        }
        syncedUsers.remove(userId);
        try {
            FilterExpressionBuilder b = new FilterExpressionBuilder();
            Filter.Expression filter = b.and(
                    b.eq("source_type", SOURCE_TYPE_PERSONAL_POINT),
                    b.eq("user_id", String.valueOf(userId))
            ).build();
            vectorStore.delete(filter);
        } catch (Exception ex) {
            log.warn("PgVector filter delete failed for userId={}, attempting SQL fallback: {}",
                    userId, ex.getMessage());
            jdbcTemplate.update(
                    "DELETE FROM " + TABLE_NAME
                            + " WHERE metadata ->> 'source_type' = ? AND metadata ->> 'user_id' = ?",
                    SOURCE_TYPE_PERSONAL_POINT, String.valueOf(userId)
            );
        }
    }

    @Override
    public long countPublicKbChunks() {
        Long count = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM " + TABLE_NAME + " WHERE metadata ->> 'source_type' = ?",
                Long.class,
                SOURCE_TYPE_PUBLIC_KB
        );
        return count == null ? 0L : count;
    }

    @Override
    public long countPersonalPoints(Long userId) {
        Long count = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM " + TABLE_NAME
                        + " WHERE metadata ->> 'source_type' = ? AND metadata ->> 'user_id' = ?",
                Long.class,
                SOURCE_TYPE_PERSONAL_POINT, String.valueOf(userId)
        );
        return count == null ? 0L : count;
    }

    private void ensureUserPointsSynced(Long userId) {
        if (syncedUsers.contains(userId)) {
            return;
        }
        try {
            long existingCount = countPersonalPoints(userId);
            if (existingCount == 0) {
                List<TutorKnowledgePoint> dbPoints = tutorKnowledgePointMapper.selectList(
                        new LambdaQueryWrapper<TutorKnowledgePoint>()
                                .eq(TutorKnowledgePoint::getUserId, userId)
                );
                for (TutorKnowledgePoint point : dbPoints) {
                    upsertPersonalPoint(point);
                }
            }
            syncedUsers.add(userId);
        } catch (Exception ex) {
            log.warn("On-demand personal_point sync skipped for userId={}: {}", userId, ex.getMessage());
        }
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

    private String stringMeta(Document doc, String key) {
        Object val = doc.getMetadata().get(key);
        return val == null ? "" : String.valueOf(val);
    }

    private double extractScore(Document doc) {
        if (doc.getScore() != null) {
            return doc.getScore();
        }
        Object distance = doc.getMetadata().get("distance");
        if (distance instanceof Number n) {
            return Math.max(0.0, 1.0 - n.doubleValue());
        }
        return 0.5;
    }

    private Long parseLong(String val) {
        try {
            return Long.parseLong(val);
        } catch (Exception ex) {
            return null;
        }
    }
}
