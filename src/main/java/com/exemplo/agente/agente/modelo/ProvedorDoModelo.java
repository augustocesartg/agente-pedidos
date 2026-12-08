package com.exemplo.agente.agente.modelo;

import org.springframework.ai.chat.prompt.ChatOptions;

/**
 * O que o resto do código precisa saber do provedor do modelo, sem conhecer o provedor. O Spring AI
 * já abstrai a chamada (ChatClient, ChatModel); sobram as opções específicas, os erros do SDK e os
 * nomes das propriedades. Trocar de provedor (Gemini para Claude, por exemplo) é escrever outra
 * implementação neste pacote, além de trocar o starter no pom.xml.
 */
public interface ProvedorDoModelo {

    /** Opções de chat que trocam só o modelo, mantendo o resto da configuração. */
    ChatOptions.Builder<?> opcoesComModelo(String modelo);

    /** Falha que vale tentar em outro modelo: cota, instabilidade, tempo esgotado. */
    boolean falhaPassageira(Throwable erro);

    /** Modelo que gera os embeddings; trocá-lo exige reindexar os documentos. */
    String modeloDeEmbeddings();
}
