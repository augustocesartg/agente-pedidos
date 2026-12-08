package com.exemplo.agente.agente.rag;

/** Como os trechos das políticas chegam ao modelo (propriedade agente.rag.modo). */
public enum ModoRag {

    /** O modelo chama a ferramenta consultarPolitica quando precisa. */
    FERRAMENTA,
    /** O QuestionAnswerAdvisor busca nas políticas a cada mensagem. */
    ADVISOR,
    /** O RetrievalAugmentationAdvisor transforma a pergunta antes de buscar, a cada mensagem. */
    AVANCADO;

    /** Só no modo ferramenta dá para conferir se o modelo consultou as políticas antes de responder. */
    public boolean politicaViaFerramenta() {
        return this == FERRAMENTA;
    }
}
