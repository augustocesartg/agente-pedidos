package com.exemplo.agente.observabilidade;

import org.springframework.stereotype.Component;

import io.micrometer.core.instrument.MeterRegistry;

/**
 * Métricas próprias do agente, em /actuator/metrics. O Spring AI já mede sozinho os tokens
 * (gen_ai.client.token.usage), a latência das chamadas ao modelo (gen_ai.client.operation) e
 * as ferramentas (spring.ai.tool); aqui ficam os eventos que só o código do agente conhece.
 */
@Component
public class MetricasAgente {

    private final MeterRegistry registro;

    public MetricasAgente(MeterRegistry registro) {
        this.registro = registro;
    }

    /** O modelo principal falhou e a pergunta foi para o reserva. Subindo muito: cota ou instabilidade. */
    public void usoDaReserva() {
        registro.counter("agente.modelo.reserva").increment();
    }

    /**
     * Um guardrail mudou a resposta. Tipos: entrada (dado sensível na pergunta), politica-sem-consulta
     * e pedido-de-outro-cliente. Comparado ao total de perguntas, mostra se as regras barram demais.
     */
    public void guardrail(String tipo) {
        registro.counter("agente.guardrail", "tipo", tipo).increment();
    }

    /** Pergunta recusada pelo limite de uso por usuário. */
    public void limiteExcedido() {
        registro.counter("agente.limite.excedido").increment();
    }

    /** Respostas vazias ou com JSON inválido, que exigem nova tentativa (e gastam cota em dobro). */
    public void respostaInvalida() {
        registro.counter("agente.resposta.invalida").increment();
    }
}
