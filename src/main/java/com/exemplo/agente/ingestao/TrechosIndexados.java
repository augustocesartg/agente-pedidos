package com.exemplo.agente.ingestao;

import java.util.List;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * As consultas que o VectorStore não oferece (contar e apagar por metadado), direto na tabela
 * vector_store do pgvector. Ficam aqui para a ingestão não depender do formato da tabela: trocar
 * de banco vetorial mexe só nesta classe.
 */
@Repository
class TrechosIndexados {

    private final JdbcTemplate jdbc;

    TrechosIndexados(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** Trechos da fonte já indexados com este conteúdo (hash) e este modelo de embeddings. */
    int contarAtuais(String fonte, String hash, String modeloEmbedding) {
        Integer total = jdbc.queryForObject("""
            select count(*) from vector_store
            where metadata->>'fonte' = ? and metadata->>'hash' = ? and metadata->>'modeloEmbedding' = ?""",
            Integer.class, fonte, hash, modeloEmbedding);
        return total == null ? 0 : total;
    }

    /** Apaga os trechos da fonte de outras versões (outro hash ou outro modelo). */
    int removerVersoesAntigas(String fonte, String hash, String modeloEmbedding) {
        return jdbc.update("""
            delete from vector_store
            where metadata->>'fonte' = ? and (metadata->>'hash' <> ? or metadata->>'modeloEmbedding' <> ?)""",
            fonte, hash, modeloEmbedding);
    }

    int removerFonte(String fonte) {
        return jdbc.update("delete from vector_store where metadata->>'fonte' = ?", fonte);
    }

    List<String> fontes() {
        return jdbc.queryForList(
            "select distinct metadata->>'fonte' from vector_store where metadata->>'fonte' is not null", String.class);
    }
}
