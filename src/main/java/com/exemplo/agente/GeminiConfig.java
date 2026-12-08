package com.exemplo.agente;

import java.time.Duration;

import com.google.genai.Client;
import com.google.genai.types.HttpOptions;
import com.google.genai.types.HttpRetryOptions;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Cliente do Gemini usado pelo chat. Substitui o da autoconfiguração (que só cria o seu se este não existir).
 *
 * Por padrão, o SDK repete a chamada até 5 vezes, em silêncio e com espera crescente, quando recebe 429 ou 5xx,
 * e não tem tempo máximo: no nível gratuito isso chegou a 2 minutos por resposta. Aqui ele falha rápido
 * e quem decide o que fazer é o AgenteService, que tenta o modelo reserva.
 */
@Configuration
public class GeminiConfig {

    @Bean
    Client googleGenAiClient(@Value("${spring.ai.google.genai.api-key}") String apiKey,
                             @Value("${agente.modelo.timeout:30s}") Duration timeout) {
        return Client.builder()
            .apiKey(apiKey)
            .httpOptions(HttpOptions.builder()
                .timeout((int) timeout.toMillis())
                .retryOptions(HttpRetryOptions.builder().attempts(1))
                .build())
            .build();
    }
}
