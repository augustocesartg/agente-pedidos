package com.exemplo.agente.agente.rag;

import java.util.List;

import org.springframework.ai.document.Document;
import org.springframework.ai.rag.retrieval.search.DocumentRetriever;
import org.springframework.ai.rag.retrieval.search.VectorStoreDocumentRetriever;
import org.springframework.ai.vectorstore.SearchRequest;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.ai.vectorstore.filter.Filter;
import org.springframework.ai.vectorstore.filter.FilterExpressionBuilder;
import org.springframework.stereotype.Component;

import com.exemplo.agente.agente.AgenteProperties;

/**
 * A busca nas políticas, igual nos três modos de RAG: mesma quantidade de trechos, mesma similaridade
 * mínima e mesmo filtro. Cada modo só a consome do jeito que o seu componente do Spring AI pede.
 */
@Component
public class BuscaPoliticas {

    /** Marca os trechos das políticas da loja no pgvector (ver IngestaoDocumentos). */
    public static final String COLECAO = "politicas";

    private final VectorStore vectorStore;
    private final AgenteProperties.Busca config;

    public BuscaPoliticas(VectorStore vectorStore, AgenteProperties propriedades) {
        this.vectorStore = vectorStore;
        this.config = propriedades.rag().busca();
    }

    /** Para a ferramenta consultarPolitica; sem tema, busca em todas as políticas. */
    public List<Document> buscar(String pergunta, Tema tema) {
        return vectorStore.similaritySearch(requisicao(tema).query(pergunta).build());
    }

    /** Para o QuestionAnswerAdvisor, que preenche a pergunta a cada mensagem. */
    public SearchRequest requisicaoSemPergunta() {
        return requisicao(null).build();
    }

    /** Para o RetrievalAugmentationAdvisor do modo avançado. */
    public DocumentRetriever comoRetriever() {
        return VectorStoreDocumentRetriever.builder()
            .vectorStore(vectorStore)
            .topK(config.topK())
            .similarityThreshold(config.limiar())
            .filterExpression(filtro(null))
            .build();
    }

    private SearchRequest.Builder requisicao(Tema tema) {
        return SearchRequest.builder()
            .topK(config.topK())
            .similarityThreshold(config.limiar())
            .filterExpression(filtro(tema));
    }

    private static Filter.Expression filtro(Tema tema) {
        FilterExpressionBuilder f = new FilterExpressionBuilder();
        return tema == null
            ? f.eq("colecao", COLECAO).build()
            : f.and(f.eq("colecao", COLECAO), f.eq("tema", tema.name())).build();
    }
}
