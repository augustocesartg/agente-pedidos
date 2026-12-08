package com.exemplo.agente.ingestao;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.when;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.ai.document.Document;
import org.springframework.ai.embedding.BatchingStrategy;
import org.springframework.ai.embedding.EmbeddingOptions;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.support.ResourcePatternResolver;
import org.springframework.jdbc.core.JdbcTemplate;

import com.exemplo.agente.agente.rag.BuscaPoliticas;
import com.exemplo.agente.TesteSemModelo;

/**
 * A ingestão com embeddings simulados: verifica leitores, metadados e a reindexação incremental
 * sem chamar o Gemini. Os documentos são copiados para uma pasta temporária que o teste altera.
 */
class IngestaoDocumentosTest extends TesteSemModelo {

    private static final List<String> DOCUMENTOS = List.of("politica-trocas.md", "politica-entrega.md", "garantia.pdf");

    @Autowired
    VectorStore vectorStore;

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    ResourcePatternResolver recursos;

    @TempDir
    Path pasta;

    /** Fonte de cada trecho enviado ao modelo de embeddings, na ordem das chamadas. */
    private final List<String> fontesEmbedadas = new ArrayList<>();

    private IngestaoDocumentos ingestao;

    @BeforeEach
    void preparar() throws IOException {
        jdbc.update("delete from vector_store");
        for (String nome : DOCUMENTOS) {
            Files.write(pasta.resolve(nome), new ClassPathResource("documentos/" + nome).getContentAsByteArray());
        }
        ingestao = ingestao("modelo-teste");

        // Um vetor qualquer por trecho; o que importa aqui é quais trechos foram (re)indexados
        when(embeddingModel.dimensions()).thenReturn(768);
        when(embeddingModel.embed(anyList(), any(EmbeddingOptions.class), any(BatchingStrategy.class)))
            .thenAnswer(chamada -> {
                List<Document> trechos = chamada.getArgument(0);
                List<float[]> vetores = new ArrayList<>();
                for (Document trecho : trechos) {
                    fontesEmbedadas.add(String.valueOf(trecho.getMetadata().get("fonte")));
                    float[] vetor = new float[768];
                    Arrays.fill(vetor, 0.1f);
                    vetores.add(vetor);
                }
                return vetores;
            });
    }

    private IngestaoDocumentos ingestao(String modeloEmbedding) {
        return new IngestaoDocumentos(vectorStore, new TrechosIndexados(jdbc), List.of(new LeitorMarkdown(), new LeitorPdf()),
            recursos, "file:" + pasta + "/*", modeloEmbedding);
    }

    private Map<String, Integer> trechosPorFonte() {
        Map<String, Integer> contagem = new java.util.TreeMap<>();
        jdbc.query("select metadata->>'fonte' as fonte, count(*) as n from vector_store group by 1",
            rs -> { contagem.put(rs.getString("fonte"), rs.getInt("n")); });
        return contagem;
    }

    @Test
    void indexaOsTresDocumentosComOsMetadados() throws IOException {
        ingestao.run(null);

        assertThat(trechosPorFonte()).containsOnlyKeys(DOCUMENTOS.toArray(String[]::new));

        // Cada trecho sabe de onde veio: tema para filtrar, seção para citar
        assertThat(jdbc.queryForList("select distinct metadata->>'tema' from vector_store", String.class))
            .containsExactlyInAnyOrder("TROCAS", "ENTREGA", "GARANTIA");
        assertThat(jdbc.queryForList(
            "select metadata->>'secao' from vector_store where metadata->>'fonte' = 'politica-entrega.md'", String.class))
            .contains("Frete grátis", "Rastreio do pedido");
        assertThat(jdbc.queryForList(
            "select distinct metadata->>'secao' from vector_store where metadata->>'fonte' = 'garantia.pdf'", String.class))
            .containsExactly("página 1");
        assertThat(jdbc.queryForObject(
            "select count(*) from vector_store where metadata->>'colecao' = ?", Integer.class, BuscaPoliticas.COLECAO))
            .isEqualTo(trechosPorFonte().values().stream().mapToInt(Integer::intValue).sum());
    }

    @Test
    void semMudancasNaoGeraEmbeddingsDeNovo() throws IOException {
        ingestao.run(null);
        fontesEmbedadas.clear();

        ingestao.run(null);

        assertThat(fontesEmbedadas).isEmpty();
    }

    @Test
    void documentoAlteradoEhOUnicoReindexado() throws IOException {
        ingestao.run(null);
        Map<String, Integer> antes = trechosPorFonte();
        fontesEmbedadas.clear();

        Files.writeString(pasta.resolve("politica-entrega.md"),
            "\n## Retirada na loja\n\nPedidos podem ser retirados na loja física em até 2 dias úteis.\n",
            StandardOpenOption.APPEND);
        ingestao.run(null);

        assertThat(fontesEmbedadas).isNotEmpty().containsOnly("politica-entrega.md");
        assertThat(trechosPorFonte().get("politica-entrega.md")).isGreaterThan(antes.get("politica-entrega.md"));
        assertThat(trechosPorFonte().get("politica-trocas.md")).isEqualTo(antes.get("politica-trocas.md"));
    }

    @Test
    void documentoRemovidoDaPastaSaiDoBanco() throws IOException {
        ingestao.run(null);

        Files.delete(pasta.resolve("garantia.pdf"));
        ingestao.run(null);

        assertThat(trechosPorFonte()).containsOnlyKeys("politica-trocas.md", "politica-entrega.md");
    }

    @Test
    void trocaDoModeloDeEmbeddingsReindexaTudo() throws IOException {
        ingestao.run(null);
        fontesEmbedadas.clear();

        ingestao("outro-modelo").run(null);

        assertThat(fontesEmbedadas).contains(DOCUMENTOS.toArray(String[]::new));
    }

    @Test
    void falhaAoGerarEmbeddingsMantemAVersaoAntiga() throws IOException {
        ingestao.run(null);
        Map<String, Integer> antes = trechosPorFonte();

        Files.writeString(pasta.resolve("politica-entrega.md"),
            "\n## Retirada na loja\n\nPedidos podem ser retirados na loja física.\n", StandardOpenOption.APPEND);
        when(embeddingModel.embed(anyList(), any(EmbeddingOptions.class), any(BatchingStrategy.class)))
            .thenThrow(new RuntimeException("Gemini fora do ar"));

        assertThatThrownBy(() -> ingestao.run(null)).hasMessageContaining("Gemini fora do ar");
        // Sem transação, mas sem buraco: a versão nova só apaga a antiga depois de gravada
        assertThat(trechosPorFonte()).isEqualTo(antes);
    }
}
