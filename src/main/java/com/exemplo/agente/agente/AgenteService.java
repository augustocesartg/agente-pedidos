package com.exemplo.agente.agente;

import java.util.List;

import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Service;

import com.exemplo.agente.agente.guardrail.GuardrailEntrada;
import com.exemplo.agente.agente.guardrail.PosProcessadorResposta;
import com.exemplo.agente.seguranca.SecurityConfig;

import reactor.core.publisher.Flux;

/**
 * O fluxo de uma pergunta, de ponta a ponta. Cada etapa tem a sua classe: o guardrail de entrada,
 * a chamada ao modelo (com reserva e nova tentativa) e as regras aplicadas à resposta.
 */
@Service
public class AgenteService {

    private static final String CONVERSA_PADRAO = "padrao";

    private final GuardrailEntrada guardrailEntrada;
    private final ChamadaAoModelo chamada;
    private final List<PosProcessadorResposta> posProcessadores;

    public AgenteService(GuardrailEntrada guardrailEntrada, ChamadaAoModelo chamada,
                         List<PosProcessadorResposta> posProcessadores) {
        this.guardrailEntrada = guardrailEntrada;
        this.chamada = chamada;
        this.posProcessadores = posProcessadores;   // já na ordem do @Order de cada um
    }

    /** Resposta completa, convertida para o record e conferida antes de sair. */
    public RespostaAgente perguntar(String conversaId, String mensagem, Authentication usuario) {
        if (guardrailEntrada.bloqueia(mensagem)) {
            return guardrailEntrada.respostaBloqueada();
        }

        Turno turno = novoTurno(conversaId, mensagem, usuario);
        RespostaAgente resposta = chamada.responder(turno, mensagem);
        for (PosProcessadorResposta posProcessador : posProcessadores) {
            resposta = posProcessador.processar(resposta, turno);
        }
        return resposta;
    }

    /**
     * Texto em streaming: os pedaços da resposta chegam ao cliente conforme o modelo gera.
     * Sem os pós-processadores: o texto sai antes de estar completo para ser conferido.
     * O guardrail de entrada é o SafeGuardAdvisor, na cadeia do ChatClient.
     */
    public Flux<String> perguntarEmStreaming(String conversaId, String mensagem, Authentication usuario) {
        return chamada.responderEmStreaming(novoTurno(conversaId, mensagem, usuario));
    }

    private static Turno novoTurno(String conversaId, String mensagem, Authentication usuario) {
        String conversa = conversaId == null || conversaId.isBlank() ? CONVERSA_PADRAO : conversaId;

        // Tudo que identifica o cliente vem da autenticação, nunca do texto da pergunta
        return new Turno(
            SecurityConfig.CLIENTE_DO_USUARIO.get(usuario.getName()),
            ContextoAgente.chaveDaConversa(usuario.getName(), conversa),
            mensagem);
    }
}
