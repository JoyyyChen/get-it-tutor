package com.joychen.getittutor.vector;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.List;

@Slf4j
@Component
@RequiredArgsConstructor
public class PublicKbIngestionRunner implements ApplicationRunner {

    private static final String KB_PATTERN = "classpath:kb/*.md";

    private final KnowledgeVectorGateway knowledgeVectorGateway;

    @Value("${app.vector.public-kb-auto-ingest:true}")
    private boolean autoIngest;

    @Override
    public void run(ApplicationArguments args) {
        if (!autoIngest) {
            log.debug("Public KB auto-ingest is disabled");
            return;
        }
        try {
            IngestionSummary summary = ingestAll();
            log.info("Public KB ingestion finished: totalDocs={}, ingestedDocs={}, skippedDocs={}, totalChunks={}",
                    summary.totalDocs(), summary.ingestedDocs(), summary.skippedDocs(), summary.totalChunks());
        } catch (Exception ex) {
            log.warn("Public KB auto-ingest skipped due to error: {}", ex.getMessage());
        }
    }

    public IngestionSummary ingestAll() {
        Resource[] resources;
        try {
            resources = new PathMatchingResourcePatternResolver().getResources(KB_PATTERN);
        } catch (IOException e) {
            throw new IllegalStateException("Failed to scan public KB markdown files", e);
        }
        Arrays.sort(resources, Comparator.comparing(r -> r.getFilename() == null ? "" : r.getFilename()));

        int ingestedDocs = 0;
        int skippedDocs = 0;
        int totalChunks = 0;

        for (Resource resource : resources) {
            String filename = resource.getFilename();
            if (filename == null || !filename.endsWith(".md")) {
                continue;
            }
            String docSlug = filename.substring(0, filename.length() - 3);
            String markdown = readUtf8(resource);
            String docVersion = sha256(markdown);

            if (knowledgeVectorGateway.hasPublicKbVersion(docSlug, docVersion)) {
                skippedDocs++;
                continue;
            }

            List<KnowledgeVectorGateway.PublicKbChunk> chunks = splitIntoSemanticChunks(docSlug, docVersion, markdown);
            knowledgeVectorGateway.replacePublicKbDocument(docSlug, docVersion, chunks);
            ingestedDocs++;
            totalChunks += chunks.size();
        }

        return new IngestionSummary(resources.length, ingestedDocs, skippedDocs, totalChunks);
    }

    List<KnowledgeVectorGateway.PublicKbChunk> splitIntoSemanticChunks(String docSlug, String docVersion, String markdown) {
        String title = docSlug;
        String domains = "";
        String[] lines = markdown.split("\\R");
        for (String line : lines) {
            if (line.startsWith("# ")) {
                title = line.substring(2).trim();
            } else if (line.contains("所属领域")) {
                domains = line.replaceAll(".*所属领域\\*\\*[：:]\\s*", "").replace("`", "").trim();
            }
        }

        String[] sections = markdown.split("(?m)(?=^##\\s+)", -1);
        List<KnowledgeVectorGateway.PublicKbChunk> chunks = new ArrayList<>();
        int index = 0;
        for (String section : sections) {
            String trimmed = section.trim();
            if (trimmed.isEmpty()) {
                continue;
            }
            // Skip pure header-only section if it has no substantive body
            if (!trimmed.startsWith("## ") && trimmed.length() < 80) {
                continue;
            }
            String chunkContent = trimmed.startsWith("# ") ? trimmed : ("# " + title + "\n\n" + trimmed);
            chunks.add(new KnowledgeVectorGateway.PublicKbChunk(
                    docSlug,
                    docVersion,
                    title,
                    domains,
                    index++,
                    chunkContent
            ));
        }

        if (chunks.isEmpty()) {
            chunks.add(new KnowledgeVectorGateway.PublicKbChunk(
                    docSlug, docVersion, title, domains, 0, markdown.trim()
            ));
        }
        return chunks;
    }

    private String readUtf8(Resource resource) {
        try {
            return resource.getContentAsString(StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new IllegalStateException("Failed to read KB file: " + resource.getFilename(), e);
        }
    }

    private String sha256(String content) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(md.digest(content.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 not available", e);
        }
    }

    public record IngestionSummary(int totalDocs, int ingestedDocs, int skippedDocs, int totalChunks) {
    }
}
