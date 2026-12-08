package com.exemplo.agente;

import java.io.IOException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;

import org.springframework.ai.document.Document;
import org.springframework.ai.reader.markdown.MarkdownDocumentReader;
import org.springframework.ai.reader.markdown.config.MarkdownDocumentReaderConfig;
import org.springframework.ai.reader.pdf.PagePdfDocumentReader;
import org.springframework.ai.transformer.splitter.TokenTextSplitter;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.ResourcePatternResolver;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Ingestão do RAG: lê cada documento da pasta, quebra em trechos, gera embeddings e grava no pgvector.
 *
 * O leitor depende do formato: o Markdown é quebrado por seção (título) e o PDF por página.
 * Cada trecho leva metadados (fonte, tema, seção) que servem para filtrar a busca e citar a origem.
 *
 * A ingestão é incremental: um documento só é reindexado se o conteúdo (hash) ou o modelo de embeddings
 * mudou, já que vetores de modelos diferentes não são comparáveis. Documentos que saíram da pasta
 * têm os trechos removidos.
 */
// Os testes sem modelo desligam a ingestão (agente.rag.ingestao=false) para não chamar o Gemini na subida
@Component
@ConditionalOnProperty(name = "agente.rag.ingestao", havingValue = "true", matchIfMissing = true)
public class IngestaoDocumentos implements ApplicationRunner {

    /** Marca os trechos das políticas da loja; o modo avançado filtra a busca por ela. */
    static final String COLECAO = "politicas";

    // Tema de cada documento: vira filtro opcional na ferramenta consultarPolitica
    private static final Map<String, String> TEMA_POR_ARQUIVO = Map.of(
        "politica-trocas.md", "TROCAS",
        "politica-entrega.md", "ENTREGA",
        "garantia.pdf", "GARANTIA");

    private final VectorStore vectorStore;
    private final JdbcTemplate jdbcTemplate;
    private final ResourcePatternResolver recursos;
    private final String pasta;
    private final String modeloEmbedding;

    public IngestaoDocumentos(VectorStore vectorStore, JdbcTemplate jdbcTemplate, ResourcePatternResolver recursos,
                              @Value("${agente.rag.documentos:classpath:documentos/*}") String pasta,
                              @Value("${spring.ai.google.genai.embedding.text.options.model}") String modeloEmbedding) {
        this.vectorStore = vectorStore;
        this.jdbcTemplate = jdbcTemplate;
        this.recursos = recursos;
        this.pasta = pasta;
        this.modeloEmbedding = modeloEmbedding;
    }

    @Override
    @Transactional
    public void run(ApplicationArguments args) throws IOException {
        List<String> fontes = new ArrayList<>();
        for (Resource documento : recursos.getResources(pasta)) {
            String fonte = documento.getFilename();
            if (fonte == null || !(fonte.endsWith(".md") || fonte.endsWith(".pdf"))) {
                continue;
            }
            fontes.add(fonte);
            indexarSeMudou(documento, fonte);
        }
        removerAusentes(fontes);
    }

    private void indexarSeMudou(Resource documento, String fonte) throws IOException {
        String hash = hash(documento.getContentAsByteArray());
        Integer atuais = jdbcTemplate.queryForObject("""
            select count(*) from vector_store
            where metadata->>'fonte' = ? and metadata->>'hash' = ? and metadata->>'modeloEmbedding' = ?""",
            Integer.class, fonte, hash, modeloEmbedding);
        if (atuais != null && atuais > 0) {
            System.out.printf(">>> RAG: %s sem mudanças (%d trechos), ingestão ignorada%n", fonte, atuais);
            return;
        }

        // Conteúdo ou modelo de embeddings mudou: os trechos antigos saem antes da nova indexação
        int removidos = jdbcTemplate.update("delete from vector_store where metadata->>'fonte' = ?", fonte);

        List<Document> trechos = new ArrayList<>();
        // Trechos pequenos deixam a busca mais precisa; seções longas são quebradas em mais de um trecho
        for (Document trecho : TokenTextSplitter.builder().withChunkSize(150).build().apply(ler(documento, fonte))) {
            Map<String, Object> metadados = new HashMap<>(trecho.getMetadata());
            metadados.put("colecao", COLECAO);
            metadados.put("fonte", fonte);
            metadados.put("tema", TEMA_POR_ARQUIVO.getOrDefault(fonte, "GERAL"));
            metadados.put("secao", secao(trecho));
            metadados.put("hash", hash);
            metadados.put("modeloEmbedding", modeloEmbedding);
            trechos.add(new Document(trecho.getText(), metadados));
        }

        vectorStore.add(trechos); // aqui o EmbeddingModel é chamado para cada trecho
        System.out.printf(">>> RAG: %s indexado com %s (%d trechos%s)%n", fonte, modeloEmbedding, trechos.size(),
            removidos > 0 ? ", " + removidos + " antigos removidos" : "");
    }

    private static List<Document> ler(Resource documento, String fonte) {
        if (fonte.endsWith(".pdf")) {
            return new PagePdfDocumentReader(documento).get();
        }
        return new MarkdownDocumentReader(documento, MarkdownDocumentReaderConfig.builder().build()).get();
    }

    // O leitor de Markdown grava o título da seção em "title"; o de PDF, o número da página
    private static String secao(Document trecho) {
        Object titulo = trecho.getMetadata().get("title");
        if (titulo != null && !titulo.toString().isBlank()) {
            return titulo.toString();
        }
        Object pagina = trecho.getMetadata().get("page_number");
        return pagina != null ? "página " + pagina : "introdução";
    }

    private void removerAusentes(List<String> fontes) {
        List<String> indexadas = jdbcTemplate.queryForList(
            "select distinct metadata->>'fonte' from vector_store where metadata->>'fonte' is not null", String.class);
        for (String fonte : indexadas) {
            if (!fontes.contains(fonte)) {
                int removidos = jdbcTemplate.update("delete from vector_store where metadata->>'fonte' = ?", fonte);
                System.out.printf(">>> RAG: %s saiu da pasta, %d trechos removidos%n", fonte, removidos);
            }
        }
    }

    private static String hash(byte[] conteudo) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(conteudo));
        }
        catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
