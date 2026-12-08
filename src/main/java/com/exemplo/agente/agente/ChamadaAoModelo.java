package com.exemplo.agente.agente;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.memory.ChatMemory;
import org.springframework.stereotype.Component;

import com.exemplo.agente.agente.modelo.ExecucaoComReserva;
import com.exemplo.agente.agente.modelo.ProvedorDoModelo;
import com.exemplo.agente.observabilidade.MetricasAgente;

import reactor.core.publisher.Flux;
import tools.jackson.core.JacksonException;

/**
 * Uma ida ao modelo para um turno: monta a requisição (mensagem, memória, contexto das ferramentas),
 * passa pela troca para o reserva e tolera a resposta vazia ou com JSON inválido com uma nova tentativa.
 */
@Component
public class ChamadaAoModelo {

    private static final Logger log = LoggerFactory.getLogger(ChamadaAoModelo.class);

    private final ChatClient chatClient;
    private final ExecucaoComReserva reserva;
    private final ProvedorDoModelo provedor;
    private final MetricasAgente metricas;

    public ChamadaAoModelo(ChatClient chatClient, ExecucaoComReserva reserva, ProvedorDoModelo provedor,
                           MetricasAgente metricas) {
        this.chatClient = chatClient;
        this.reserva = reserva;
        this.provedor = provedor;
        this.metricas = metricas;
    }

    /** Resposta estruturada. A mensagem pode diferir da do turno, como numa nova tentativa com lembrete. */
    public RespostaAgente responder(Turno turno, String mensagem) {
        RespostaAgente resposta = reserva.executar(modelo -> tentar(turno, mensagem, modelo));
        if (vazia(resposta)) {
            // O modelo às vezes encerra sem gerar texto ou com JSON inválido; uma nova tentativa costuma funcionar.
            // As ferramentas toleram a repetição: o cancelamento só acontece uma vez.
            metricas.respostaInvalida();
            resposta = reserva.executar(modelo -> tentar(turno, mensagem, modelo));
        }
        if (vazia(resposta)) {
            metricas.respostaInvalida();
            throw new RespostaVaziaException();
        }
        return resposta;
    }

    public Flux<String> responderEmStreaming(Turno turno) {
        return reserva.executarEmStreaming(modelo -> requisicao(turno, turno.mensagem(), modelo).stream().content());
    }

    /** Null quando o modelo devolve um JSON que não pode ser convertido. */
    private RespostaAgente tentar(Turno turno, String mensagem, String modelo) {
        try {
            return requisicao(turno, mensagem, modelo).call().entity(RespostaAgente.class);
        }
        catch (RuntimeException e) {
            if (causadoPorJson(e)) {
                log.warn("Resposta do modelo não pôde ser convertida para JSON: {}", e.getMessage());
                return null;
            }
            throw e;
        }
    }

    private ChatClient.ChatClientRequestSpec requisicao(Turno turno, String mensagem, String modelo) {
        ChatClient.ChatClientRequestSpec requisicao = chatClient.prompt();
        if (modelo != null) {
            // Troca só o modelo desta requisição; ferramentas, advisors e system prompt continuam os mesmos
            requisicao = requisicao.options(provedor.opcoesComModelo(modelo));
        }
        return requisicao
            .user(mensagem)
            .toolContext(turno.toolContext())
            .advisors(a -> a.param(ChatMemory.CONVERSATION_ID, turno.contexto().chaveConversa()));
    }

    private static boolean vazia(RespostaAgente resposta) {
        return resposta == null || resposta.resposta() == null || resposta.resposta().isBlank();
    }

    private static boolean causadoPorJson(Throwable erro) {
        for (Throwable t = erro; t != null; t = t.getCause()) {
            if (t instanceof JacksonException) {
                return true;
            }
        }
        return false;
    }
}
