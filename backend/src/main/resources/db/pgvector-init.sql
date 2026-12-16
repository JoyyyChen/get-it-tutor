-- PgVector 向量表初始化脚本（假设 vector 扩展与 vector schema 已由 DBA/运维预先就绪，不执行 CREATE SCHEMA）
-- Embedding 模型：DashScope text-embedding-v3（1024 维）

CREATE TABLE IF NOT EXISTS vector.tutor_vector_store (
    id UUID PRIMARY KEY,
    content TEXT NOT NULL,
    metadata JSONB NOT NULL DEFAULT '{}'::jsonb,
    embedding vector(1024) NOT NULL
);

CREATE INDEX IF NOT EXISTS idx_tutor_vector_store_embedding
    ON vector.tutor_vector_store
    USING HNSW (embedding vector_cosine_ops);

CREATE INDEX IF NOT EXISTS idx_tutor_vector_store_metadata_source_type
    ON vector.tutor_vector_store ((metadata ->> 'source_type'));

CREATE INDEX IF NOT EXISTS idx_tutor_vector_store_metadata_user_id
    ON vector.tutor_vector_store ((metadata ->> 'user_id'));
