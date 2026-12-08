package com.exemplo.agente.agente.ferramentas;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.model.ToolContext;
import org.springframework.beans.factory.annotation.Autowired;

import com.exemplo.agente.agente.ContextoAgente;
import com.exemplo.agente.pedido.Pedido;
import com.exemplo.agente.pedido.CancelamentoService.Situacao;
import com.exemplo.agente.pedido.StatusPedido;
import com.exemplo.agente.TesteSemModelo;

/**
 * As ferramentas chamadas diretamente, como o Spring AI faria, com as regras do CancelamentoService por trás.
 * Não dependem do modelo: valem mesmo que ele ignore o system prompt.
 */
class PedidoToolsTest extends TesteSemModelo {

    @Autowired
    PedidoTools tools;

    /** Uma mensagem do usuário: mesmo cliente e conversa, requisição nova. */
    private static ToolContext mensagem(long clienteId, String conversa) {
        return new ToolContext(new ContextoAgente(clienteId, conversa, UUID.randomUUID().toString()).comoMapa());
    }

    @Test
    void cancelamentoSoEhConfirmadoNumaMensagemSeguinte() {
        String conversa = "ana:" + UUID.randomUUID();
        ToolContext primeira = mensagem(42, conversa);

        assertThat(tools.solicitarCancelamento(3L, primeira).situacao()).isEqualTo(Situacao.AGUARDANDO_CONFIRMACAO);

        // Na mesma requisição, o modelo não consegue confirmar
        assertThat(tools.confirmarCancelamento(primeira).orientacao()).startsWith("RECUSADO");
        assertThat(statusDo(3)).isEqualTo(StatusPedido.PENDENTE);

        // Na mensagem seguinte, a confirmação é aceita
        assertThat(tools.confirmarCancelamento(mensagem(42, conversa)).situacao()).isEqualTo(Situacao.CANCELADO);
        assertThat(statusDo(3)).isEqualTo(StatusPedido.CANCELADO);
    }

    @Test
    void confirmarSemSolicitarNaoCancelaNada() {
        assertThat(tools.confirmarCancelamento(mensagem(42, "ana:" + UUID.randomUUID())).situacao())
            .isEqualTo(Situacao.SEM_SOLICITACAO);
    }

    @Test
    void clienteNaoEnxergaNemCancelaPedidoDeOutro() {
        ToolContext bruno = mensagem(7, "bruno:" + UUID.randomUUID());

        assertThat(tools.buscarPedidos(null, bruno)).extracting(Pedido::getId).containsExactly(4L);
        assertThat(tools.solicitarCancelamento(1L, bruno).situacao()).isEqualTo(Situacao.NAO_ENCONTRADO);
        assertThat(statusDo(1)).isEqualTo(StatusPedido.PENDENTE);
    }

    @Test
    void pedidoEntregueNaoPodeSerCancelado() {
        PedidoTools.RespostaCancelamento resposta = tools.solicitarCancelamento(2L, mensagem(42, "ana:" + UUID.randomUUID()));

        assertThat(resposta.situacao()).isEqualTo(Situacao.NAO_PODE_SER_CANCELADO);
        assertThat(resposta.orientacao()).contains("ENTREGUE");
    }

    @Test
    void filtroPorStatusTrazSoOsDoCliente() {
        assertThat(tools.buscarPedidos("pendente", mensagem(42, "ana:" + UUID.randomUUID())))
            .extracting(Pedido::getId).containsExactly(1L, 3L);
    }

    @Test
    void statusVazioTrazTodosEDesconhecidoNaoTrazNenhum() {
        ToolContext ana = mensagem(42, "ana:" + UUID.randomUUID());

        // O Gemini manda "" quando não quer filtrar
        assertThat(tools.buscarPedidos("", ana)).extracting(Pedido::getId).containsExactly(1L, 2L, 3L);
        assertThat(tools.buscarPedidos("EXTRAVIADO", ana)).isEmpty();
    }
}
