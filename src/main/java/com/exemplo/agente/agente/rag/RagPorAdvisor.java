package com.exemplo.agente.agente.rag;

import java.util.List;

import org.springframework.ai.chat.client.advisor.api.Advisor;
import org.springframework.ai.chat.client.advisor.vectorstore.QuestionAnswerAdvisor;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.stereotype.Component;

import com.exemplo.agente.agente.Prompts;

/** Busca os trechos mais parecidos com a pergunta e injeta no prompt, sempre. */
@Component
class RagPorAdvisor implements EstrategiaRag {

    private final VectorStore vectorStore;
    private final BuscaPoliticas busca;
    private final Prompts prompts;

    RagPorAdvisor(VectorStore vectorStore, BuscaPoliticas busca, Prompts prompts) {
        this.vectorStore = vectorStore;
        this.busca = busca;
        this.prompts = prompts;
    }

    @Override
    public ModoRag modo() {
        return ModoRag.ADVISOR;
    }

    @Override
    public String promptDasPoliticas() {
        return "agente/politicas-contexto";
    }

    @Override
    public List<Advisor> advisors() {
        return List.of(QuestionAnswerAdvisor.builder(vectorStore)
            .searchRequest(busca.requisicaoSemPergunta())
            // O template padrão manda responder só com o contexto, e o modelo deixa de usar as ferramentas
            .promptTemplate(prompts.template("rag/question-answer"))
            .build());
    }
}
