package com.exemplo.agente.agente.guardrail;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

import com.exemplo.agente.agente.RespostaAgente;
import com.exemplo.agente.agente.RespostaAgente.AcaoSugerida;
import com.exemplo.agente.agente.Turno;
import com.exemplo.agente.pedido.CancelamentoService;

/**
 * O modelo escolhe a ação sugerida e às vezes erra. Para CONFIRMAR_CANCELAMENTO o código sabe a verdade:
 * há ou não um cancelamento aguardando confirmação nesta conversa. As outras ações dependem de
 * interpretar a pergunta e continuam com o modelo. Fica por último, depois das regras que trocam a resposta.
 */
@Component
@Order(3)
public class AcaoSugeridaConferida implements PosProcessadorResposta {

    private static final Logger log = LoggerFactory.getLogger(AcaoSugeridaConferida.class);

    private final CancelamentoService cancelamentos;

    public AcaoSugeridaConferida(CancelamentoService cancelamentos) {
        this.cancelamentos = cancelamentos;
    }

    @Override
    public RespostaAgente processar(RespostaAgente resposta, Turno turno) {
        AcaoSugerida acao = resposta.acaoSugerida();
        if (cancelamentos.aguardandoConfirmacao(turno.contexto().chaveConversa())) {
            acao = AcaoSugerida.CONFIRMAR_CANCELAMENTO;
        }
        else if (acao == AcaoSugerida.CONFIRMAR_CANCELAMENTO || acao == null) {
            acao = AcaoSugerida.NENHUMA;   // sem pendência, não há o que confirmar
        }

        if (acao == resposta.acaoSugerida()) {
            return resposta;
        }
        log.info("acaoSugerida corrigida pelo código: {} -> {}", resposta.acaoSugerida(), acao);
        return new RespostaAgente(resposta.resposta(), resposta.pedidosCitados(), acao);
    }
}
