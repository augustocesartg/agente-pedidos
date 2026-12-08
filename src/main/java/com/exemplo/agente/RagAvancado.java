package com.exemplo.agente;

import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.google.genai.GoogleGenAiChatOptions;
import org.springframework.ai.rag.advisor.RetrievalAugmentationAdvisor;
import org.springframework.ai.rag.generation.augmentation.ContextualQueryAugmenter;
import org.springframework.ai.rag.preretrieval.query.expansion.MultiQueryExpander;
import org.springframework.ai.rag.preretrieval.query.transformation.CompressionQueryTransformer;
import org.springframework.ai.rag.preretrieval.query.transformation.RewriteQueryTransformer;
import org.springframework.ai.rag.retrieval.join.ConcatenationDocumentJoiner;
import org.springframework.ai.rag.retrieval.search.VectorStoreDocumentRetriever;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.ai.vectorstore.filter.FilterExpressionBuilder;

/**
 * RAG modular (modo "avancado"): a pergunta passa por um pipeline antes de chegar ao modelo principal.
 *
 * 1. Compressão: com o histórico, "E se for defeito?" vira uma pergunta completa.
 * 2. Reescrita: a pergunta vira uma consulta enxuta, boa para busca por similaridade.
 * 3. Expansão: gera variações da consulta e busca com cada uma, para não depender de uma só formulação.
 * 4. Busca: no pgvector, só nos trechos das políticas (filtro por metadado) e acima da similaridade mínima.
 * 5. Junção: une os trechos das várias buscas, sem repetir.
 * 6. Aumento: insere os trechos no prompt do usuário.
 *
 * As etapas 1 a 3 chamam um modelo; usam um mais barato que o da resposta.
 * Os prompts de cada etapa ficam em src/main/resources/prompts/rag.
 */
final class RagAvancado {

    private RagAvancado() {
    }

    static RetrievalAugmentationAdvisor advisor(ChatModel chatModel, VectorStore vectorStore, Prompts prompts,
                                                String modeloTransformacao) {
        ChatClient.Builder transformador = ChatClient.builder(chatModel)
            .defaultOptions(GoogleGenAiChatOptions.builder().model(modeloTransformacao));

        return RetrievalAugmentationAdvisor.builder()
            .queryTransformers(
                CompressionQueryTransformer.builder()
                    .chatClientBuilder(transformador.clone())
                    .promptTemplate(prompts.template("rag/compressao"))
                    .build(),
                RewriteQueryTransformer.builder()
                    .chatClientBuilder(transformador.clone())
                    .targetSearchSystem("busca por similaridade nas políticas de trocas, entrega e garantia de uma loja")
                    .promptTemplate(prompts.template("rag/reescrita"))
                    .build())
            .queryExpander(MultiQueryExpander.builder()
                .chatClientBuilder(transformador.clone())
                .numberOfQueries(3)
                .includeOriginal(true)
                .promptTemplate(prompts.template("rag/expansao"))
                .build())
            .documentRetriever(VectorStoreDocumentRetriever.builder()
                .vectorStore(vectorStore)
                .topK(3)
                .similarityThreshold(0.5)
                .filterExpression(new FilterExpressionBuilder().eq("colecao", IngestaoDocumentos.COLECAO).build())
                .build())
            .documentJoiner(new ConcatenationDocumentJoiner())
            .queryAugmenter(ContextualQueryAugmenter.builder()
                // Sem trechos, a pergunta segue como está: pode ser sobre pedidos, e aí o modelo usa as ferramentas
                .allowEmptyContext(true)
                // O template padrão manda responder só com o contexto, e o modelo deixaria de usar as ferramentas
                .promptTemplate(prompts.template("rag/aumento"))
                .build())
            .build();
    }
}
