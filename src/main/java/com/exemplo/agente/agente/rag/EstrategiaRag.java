package com.exemplo.agente.agente.rag;

import java.util.List;

import org.springframework.ai.chat.client.advisor.api.Advisor;

/**
 * Strategy: cada modo de RAG diz o que acrescenta ao agente. A AgenteConfig escolhe a estratégia
 * da propriedade agente.rag.modo e monta o ChatClient sem precisar saber como cada modo funciona.
 * Um modo novo é uma classe nova, sem mexer nas outras.
 */
public interface EstrategiaRag {

    ModoRag modo();

    /** Prompt (em prompts/agente) com as instruções sobre as políticas que entram no system prompt. */
    String promptDasPoliticas();

    /** Objetos com métodos @Tool que este modo acrescenta às ferramentas de pedido. */
    default List<Object> ferramentas() {
        return List.of();
    }

    /** Advisors que este modo acrescenta à cadeia do ChatClient. */
    default List<Advisor> advisors() {
        return List.of();
    }
}
