package com.exemplo.agente.pedido;

import java.math.BigDecimal;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Regra do cancelamento em duas etapas. Não sabe nada de modelo nem de ferramentas: as mesmas regras
 * valeriam para uma tela ou uma API REST, e o agente só as usa (ver PedidoTools).
 *
 * A confirmação só vale numa mensagem posterior à da solicitação. Assim o modelo não consegue solicitar
 * e confirmar na mesma resposta, mesmo que ignore a instrução do system prompt.
 */
@Service
public class CancelamentoService {

    public enum Situacao {
        AGUARDANDO_CONFIRMACAO,
        NAO_ENCONTRADO,
        NAO_PODE_SER_CANCELADO,
        SEM_SOLICITACAO,
        CONFIRMACAO_NA_MESMA_MENSAGEM,
        STATUS_MUDOU,
        CANCELADO
    }

    /** @param status e valor só são preenchidos quando o pedido foi encontrado */
    public record Resultado(Situacao situacao, Long pedidoId, StatusPedido status, BigDecimal valor) {

        static Resultado de(Situacao situacao, Long pedidoId) {
            return new Resultado(situacao, pedidoId, null, null);
        }

        static Resultado de(Situacao situacao, Pedido pedido) {
            return new Resultado(situacao, pedido.getId(), pedido.getStatus(), pedido.getValor());
        }
    }

    private final PedidoRepository pedidos;
    private final CancelamentosPendentes pendentes;

    public CancelamentoService(PedidoRepository pedidos, CancelamentosPendentes pendentes) {
        this.pedidos = pedidos;
        this.pendentes = pendentes;
    }

    /**
     * Primeira etapa: não cancela nada, só deixa o pedido aguardando confirmação.
     *
     * @param conversa     a conversa do usuário, onde a solicitação fica guardada
     * @param requisicaoId a mensagem atual, que não poderá confirmar a própria solicitação
     */
    public Resultado solicitar(Long clienteId, String conversa, String requisicaoId, Long pedidoId) {
        Pedido pedido = pedidos.findByIdAndClienteId(pedidoId, clienteId).orElse(null);
        if (pedido == null) {
            return Resultado.de(Situacao.NAO_ENCONTRADO, pedidoId);
        }
        if (!pedido.podeSerCancelado()) {
            return Resultado.de(Situacao.NAO_PODE_SER_CANCELADO, pedido);
        }
        pendentes.registrar(conversa, requisicaoId, pedidoId);
        return Resultado.de(Situacao.AGUARDANDO_CONFIRMACAO, pedido);
    }

    /** Segunda etapa: cancela o pedido solicitado antes nesta conversa, se a confirmação veio noutra mensagem. */
    @Transactional
    public Resultado confirmar(Long clienteId, String conversa, String requisicaoId) {
        var pendente = pendentes.buscar(conversa).orElse(null);
        if (pendente == null) {
            return Resultado.de(Situacao.SEM_SOLICITACAO, (Long) null);
        }
        if (pendente.requisicaoId().equals(requisicaoId)) {
            return Resultado.de(Situacao.CONFIRMACAO_NA_MESMA_MENSAGEM, pendente.pedidoId());
        }

        pendentes.remover(conversa);
        if (pedidos.cancelarSePendente(clienteId, pendente.pedidoId()) == 1) {
            return Resultado.de(Situacao.CANCELADO, pendente.pedidoId());
        }
        return Resultado.de(Situacao.STATUS_MUDOU, pendente.pedidoId());
    }

    public boolean aguardandoConfirmacao(String conversa) {
        return pendentes.buscar(conversa).isPresent();
    }
}
