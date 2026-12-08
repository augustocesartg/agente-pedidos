package com.exemplo.agente.ingestao;

import java.io.IOException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.document.Document;
import org.springframework.ai.transformer.splitter.TokenTextSplitter;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.ResourcePatternResolver;
import org.springframework.stereotype.Component;

import com.exemplo.agente.agente.AgenteProperties;
import com.exemplo.agente.agente.modelo.ProvedorDoModelo;
import com.exemplo.agente.agente.rag.BuscaPoliticas;
import com.exemplo.agente.agente.rag.Tema;

/**
 * Ingestão do RAG: lê cada documento da pasta, quebra em trechos, gera embeddings e grava no pgvector.
 *
 * Cada formato tem o seu leitor (ver LeitorDeDocumento). Cada trecho leva metadados (fonte, tema, seção)
 * que servem para filtrar a busca e citar a origem.
 *
 * A ingestão é incremental: um documento só é reindexado se o conteúdo (hash) ou o modelo de embeddings
 * mudou, já que vetores de modelos diferentes não são comparáveis. Documentos que saíram da pasta
 * têm os trechos removidos.
 *
 * Sem transação: gerar embeddings é uma chamada remota lenta, e uma transação aberta durante ela
 * seguraria uma conexão do banco. Em vez disso, a nova versão é gravada antes de a antiga ser apagada:
 * se a geração falhar no meio, a versão antiga continua respondendo, e a próxima subida tenta de novo.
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

    // Trechos pequenos deixam a busca mais precisa; seções longas são quebradas em mais de um trecho
    private static final TokenTextSplitter DIVISOR = TokenTextSplitter.builder().withChunkSize(150).build();

    private final VectorStore vectorStore;
    private final TrechosIndexados trechos;
    private final List<LeitorDeDocumento> leitores;
    private final ResourcePatternResolver recursos;
    private final String pasta;
    private final String modeloEmbedding;

    @Autowired
    public IngestaoDocumentos(VectorStore vectorStore, TrechosIndexados trechos, List<LeitorDeDocumento> leitores,
                              ResourcePatternResolver recursos, AgenteProperties propriedades,
                              ProvedorDoModelo provedor) {
        this(vectorStore, trechos, leitores, recursos, propriedades.rag().documentos(), provedor.modeloDeEmbeddings());
    }

    // Os testes indicam a pasta e o modelo de embeddings diretamente
    IngestaoDocumentos(VectorStore vectorStore, TrechosIndexados trechos, List<LeitorDeDocumento> leitores,
                       ResourcePatternResolver recursos, String pasta, String modeloEmbedding) {
        this.vectorStore = vectorStore;
        this.trechos = trechos;
        this.leitores = leitores;
        this.recursos = recursos;
        this.pasta = pasta;
        this.modeloEmbedding = modeloEmbedding;
    }

    @Override
    public void run(ApplicationArguments args) throws IOException {
        List<String> fontes = new ArrayList<>();
        for (Resource documento : recursos.getResources(pasta)) {
            String fonte = documento.getFilename();
            Optional<LeitorDeDocumento> leitor = fonte == null ? Optional.empty() : leitorPara(fonte);
            if (leitor.isEmpty()) {
                continue;   // formato sem leitor: ignorado
            }
            fontes.add(fonte);
            indexarSeMudou(documento, fonte, leitor.get());
        }
        removerAusentes(fontes);
    }

    private Optional<LeitorDeDocumento> leitorPara(String fonte) {
        return leitores.stream().filter(l -> l.suporta(fonte)).findFirst();
    }

    private void indexarSeMudou(Resource documento, String fonte, LeitorDeDocumento leitor) throws IOException {
        String hash = hash(documento.getContentAsByteArray());
        int atuais = trechos.contarAtuais(fonte, hash, modeloEmbedding);
        if (atuais > 0) {
            log.info("RAG: {} sem mudanças ({} trechos), ingestão ignorada", fonte, atuais);
            return;
        }

        Tema tema = TEMA_POR_ARQUIVO.get(fonte);
        List<Document> novos = new ArrayList<>();
        for (Document trecho : DIVISOR.apply(leitor.ler(documento))) {
            Map<String, Object> metadados = new HashMap<>(trecho.getMetadata());
            metadados.put("colecao", BuscaPoliticas.COLECAO);
            metadados.put("fonte", fonte);
            metadados.put("tema", tema == null ? "GERAL" : tema.name());
            metadados.put("secao", leitor.secao(trecho));
            metadados.put("hash", hash);
            metadados.put("modeloEmbedding", modeloEmbedding);
            novos.add(new Document(trecho.getText(), metadados));
        }

        vectorStore.add(novos);   // aqui o EmbeddingModel é chamado para cada trecho
        int removidos = trechos.removerVersoesAntigas(fonte, hash, modeloEmbedding);
        log.info("RAG: {} indexado com {} ({} trechos{})", fonte, modeloEmbedding, novos.size(),
            removidos > 0 ? ", " + removidos + " antigos removidos" : "");
    }

    private void removerAusentes(List<String> fontes) {
        for (String fonte : trechos.fontes()) {
            if (!fontes.contains(fonte)) {
                log.info("RAG: {} saiu da pasta, {} trechos removidos", fonte, trechos.removerFonte(fonte));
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
