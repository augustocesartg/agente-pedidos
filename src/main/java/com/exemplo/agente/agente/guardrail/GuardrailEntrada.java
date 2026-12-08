package com.exemplo.agente.agente.guardrail;

import java.util.List;
import java.util.Locale;
import java.util.stream.Stream;

import org.springframework.ai.chat.client.advisor.SafeGuardAdvisor;
import org.springframework.ai.chat.client.advisor.api.Advisor;
import org.springframework.core.Ordered;
import org.springframework.stereotype.Component;

import com.exemplo.agente.agente.RespostaAgente;
import com.exemplo.agente.observabilidade.MetricasAgente;

/**
 * Bloqueia dados sensíveis na pergunta antes de chegarem ao modelo (e à memória da conversa).
 * Uma lista de termos, dois usos: a verificação direta na resposta estruturada e o SafeGuardAdvisor
 * no streaming.
 */
@Component
public class GuardrailEntrada {

    public static final String MENSAGEM_BLOQUEIO =
        "Por segurança, não envie senhas, CPF ou dados de cartão por este canal.";

    private static final List<String> TERMOS = List.of("senha", "cpf", "número do cartão", "numero do cartao");

    private final MetricasAgente metricas;

    public GuardrailEntrada(MetricasAgente metricas) {
        this.metricas = metricas;
    }

    public boolean bloqueia(String mensagem) {
        String texto = mensagem.toLowerCase(Locale.ROOT);
        return TERMOS.stream().anyMatch(texto::contains);
    }

    // Na resposta estruturada, o texto fixo do SafeGuardAdvisor não é um JSON e quebraria a conversão
    public RespostaAgente respostaBloqueada() {
        metricas.guardrail("entrada");
        return new RespostaAgente(MENSAGEM_BLOQUEIO, List.of(), RespostaAgente.AcaoSugerida.NENHUMA);
    }

    /** Para o streaming. O SafeGuardAdvisor diferencia maiúsculas, por isso recebe as variações de cada termo. */
    public Advisor advisor() {
        List<String> variacoes = TERMOS.stream()
            .flatMap(t -> Stream.of(t, Character.toUpperCase(t.charAt(0)) + t.substring(1), t.toUpperCase(Locale.ROOT)))
            .toList();
        return SafeGuardAdvisor.builder()
            .sensitiveWords(variacoes)
            .failureResponse(MENSAGEM_BLOQUEIO)
            .order(Ordered.HIGHEST_PRECEDENCE)
            .build();
    }
}
