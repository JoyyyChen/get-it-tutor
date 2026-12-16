package com.joychen.getittutor.vector;

import com.joychen.getittutor.entity.TutorKnowledgePoint;

import java.util.List;

public interface KnowledgeVectorGateway {

    String SOURCE_TYPE_PUBLIC_KB = "public_kb";
    String SOURCE_TYPE_PERSONAL_POINT = "personal_point";

    boolean hasPublicKbVersion(String docSlug, String docVersion);

    void replacePublicKbDocument(String docSlug, String docVersion, List<PublicKbChunk> chunks);

    List<PublicKbHit> searchPublicKb(String query, int topK);

    void upsertPersonalPoint(TutorKnowledgePoint point);

    List<PersonalPointHit> searchPersonalPoints(Long userId, String query, int topK);

    void deleteByUserId(Long userId);

    long countPublicKbChunks();

    long countPersonalPoints(Long userId);

    record PublicKbChunk(
            String docSlug,
            String docVersion,
            String title,
            String domains,
            int chunkIndex,
            String content
    ) {
    }

    record PublicKbHit(
            String docSlug,
            String title,
            String content,
            double score,
            String domains
    ) {
    }

    record PersonalPointHit(
            Long pointId,
            String name,
            double score,
            String content
    ) {
    }
}
