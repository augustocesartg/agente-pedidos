package com.exemplo.agente.agente.rag;

import java.util.List;

import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.client.advisor.api.Advisor;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.rag.advisor.RetrievalAugmentationAdvisor;
import org.springframework.ai.rag.generation.augmentation.ContextualQueryAugmenter;
import org.springframework.ai.rag.preretrieval.query.expansion.MultiQueryExpander;
import org.springframework.ai.rag.preretrieval.query.transformation.CompressionQueryTransformer;
import org.springframework.ai.rag.preretrieval.query.transformation.RewriteQueryTransformer;
import org.springframework.ai.rag.retrieval.join.ConcatenationDocumentJoiner;
import org.springframework.stereotype.Component;

import com.exemplo.agente.agente.AgenteProperties;
import com.exemplo.agente.agente.Prompts;
import com.exemplo.agente.agente.modelo.ProvedorDoModelo;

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
@Component
class RagAvancado implements EstrategiaRag {

    private final ChatModel chatModel;
    private final BuscaPoliticas busca;
    private final Prompts prompts;
    private final String modeloTransformacao;
    private final ProvedorDoModelo provedor;

    RagAvancado(ChatModel chatModel, BuscaPoliticas busca, Prompts prompts, AgenteProperties propriedades,
                ProvedorDoModelo provedor) {
        this.chatModel = chatModel;
        this.busca = busca;
        this.prompts = prompts;
        this.modeloTransformacao = propriedades.rag().modeloTransformacao();
        this.provedor = provedor;
    }

    @Override
    public ModoRag modo() {
        return ModoRag.AVANCADO;
    }

    @Override
    public String promptDasPoliticas() {
        return "agente/politicas-contexto";
    }

    @Override
    public List<Advisor> advisors() {
        ChatClient.Builder transformador = ChatClient.builder(chatModel)
            .defaultOptions(provedor.opcoesComModelo(modeloTransformacao));

        return List.of(RetrievalAugmentationAdvisor.builder()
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
            .documentRetriever(busca.comoRetriever())
            .documentJoiner(new ConcatenationDocumentJoiner())
            .queryAugmenter(ContextualQueryAugmenter.builder()
                // Sem trechos, a pergunta segue como está: pode ser sobre pedidos, e aí o modelo usa as ferramentas
                .allowEmptyContext(true)
                // O template padrão manda responder só com o contexto, e o modelo deixaria de usar as ferramentas
                .promptTemplate(prompts.template("rag/aumento"))
                .build())
            .build());
    }
}
