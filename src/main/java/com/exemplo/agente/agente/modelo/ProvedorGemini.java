package com.exemplo.agente.agente.modelo;

import org.springframework.ai.chat.prompt.ChatOptions;
import org.springframework.ai.google.genai.GoogleGenAiChatOptions;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/** O Gemini, pelo starter spring-ai-starter-model-google-genai. */
@Component
class ProvedorGemini implements ProvedorDoModelo {

    private final String modeloDeEmbeddings;

    ProvedorGemini(@Value("${spring.ai.google.genai.embedding.text.options.model}") String modeloDeEmbeddings) {
        this.modeloDeEmbeddings = modeloDeEmbeddings;
    }

    @Override
    public ChatOptions.Builder<?> opcoesComModelo(String modelo) {
        return GoogleGenAiChatOptions.builder().model(modelo);
    }

    @Override
    public boolean falhaPassageira(Throwable erro) {
        return FalhasDoModelo.passageira(erro);
    }

    @Override
    public String modeloDeEmbeddings() {
        return modeloDeEmbeddings;
    }
}
