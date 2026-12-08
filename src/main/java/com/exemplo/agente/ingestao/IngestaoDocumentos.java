package com.exemplo.agente.ingestao;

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
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.ResourcePatternResolver;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.exemplo.agente.agente.AgenteProperties;
import com.exemplo.agente.agente.rag.BuscaPoliticas;
import com.exemplo.agente.agente.rag.Tema;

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

    private static final Logger log = LoggerFactory.getLogger(IngestaoDocumentos.class);

    // Tema de cada documento: vira filtro opcional na ferramenta consultarPolitica
    private static final Map<String, Tema> TEMA_POR_ARQUIVO = Map.of(
        "politica-trocas.md", Tema.TROCAS,
        "politica-entrega.md", Tema.ENTREGA,
        "garantia.pdf", Tema.GARANTIA);

    private final VectorStore vectorStore;
    private final JdbcTemplate jdbcTemplate;
    private final ResourcePatternResolver recursos;
    private final String pasta;
    private final String modeloEmbedding;

    @Autowired
    public IngestaoDocumentos(VectorStore vectorStore, JdbcTemplate jdbcTemplate, ResourcePatternResolver recursos,
                              AgenteProperties propriedades,
                              @Value("${spring.ai.google.genai.embedding.text.options.model}") String modeloEmbedding) {
        this(vectorStore, jdbcTemplate, recursos, propriedades.rag().documentos(), modeloEmbedding);
    }

    // Os testes indicam a pasta e o modelo de embeddings diretamente
    IngestaoDocumentos(VectorStore vectorStore, JdbcTemplate jdbcTemplate, ResourcePatternResolver recursos,
                       String pasta, String modeloEmbedding) {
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
            log.info("RAG: {} sem mudanças ({} trechos), ingestão ignorada", fonte, atuais);
            return;
        }

        // Conteúdo ou modelo de embeddings mudou: os trechos antigos saem antes da nova indexação
        int removidos = jdbcTemplate.update("delete from vector_store where metadata->>'fonte' = ?", fonte);

        List<Document> trechos = new ArrayList<>();
        // Trechos pequenos deixam a busca mais precisa; seções longas são quebradas em mais de um trecho
        for (Document trecho : TokenTextSplitter.builder().withChunkSize(150).build().apply(ler(documento, fonte))) {
            Map<String, Object> metadados = new HashMap<>(trecho.getMetadata());
            metadados.put("colecao", BuscaPoliticas.COLECAO);
            metadados.put("fonte", fonte);
            Tema tema = TEMA_POR_ARQUIVO.get(fonte);
            metadados.put("tema", tema == null ? "GERAL" : tema.name());
            metadados.put("secao", secao(trecho));
            metadados.put("hash", hash);
            metadados.put("modeloEmbedding", modeloEmbedding);
            trechos.add(new Document(trecho.getText(), metadados));
        }

        vectorStore.add(trechos); // aqui o EmbeddingModel é chamado para cada trecho
        log.info("RAG: {} indexado com {} ({} trechos{})", fonte, modeloEmbedding, trechos.size(),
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
                log.info("RAG: {} saiu da pasta, {} trechos removidos", fonte, removidos);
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
