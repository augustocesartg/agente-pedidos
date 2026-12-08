package com.exemplo.agente;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.model.ToolContext;
import org.springframework.beans.factory.annotation.Autowired;

/**
 * As regras de negócio das ferramentas, chamadas diretamente como o Spring AI faria.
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

        assertThat(tools.solicitarCancelamento(3L, primeira)).contains("aguardando confirmação");

        // Na mesma requisição, o modelo não consegue confirmar
        assertThat(tools.confirmarCancelamento(primeira)).startsWith("RECUSADO");
        assertThat(statusDo(3)).isEqualTo(Pedido.PENDENTE);

        // Na mensagem seguinte, a confirmação é aceita
        assertThat(tools.confirmarCancelamento(mensagem(42, conversa))).contains("cancelado com sucesso");
        assertThat(statusDo(3)).isEqualTo(Pedido.CANCELADO);
    }

    @Test
    void confirmarSemSolicitarNaoCancelaNada() {
        assertThat(tools.confirmarCancelamento(mensagem(42, "ana:" + UUID.randomUUID())))
            .contains("Não há cancelamento aguardando confirmação");
    }

    @Test
    void clienteNaoEnxergaNemCancelaPedidoDeOutro() {
        ToolContext bruno = mensagem(7, "bruno:" + UUID.randomUUID());

        assertThat(tools.buscarPedidos(null, bruno)).extracting(Pedido::getId).containsExactly(4L);
        assertThat(tools.solicitarCancelamento(1L, bruno)).contains("não encontrado para este cliente");
        assertThat(statusDo(1)).isEqualTo(Pedido.PENDENTE);
    }

    @Test
    void pedidoEntregueNaoPodeSerCancelado() {
        assertThat(tools.solicitarCancelamento(2L, mensagem(42, "ana:" + UUID.randomUUID())))
            .contains("não pode ser cancelado").contains(Pedido.ENTREGUE);
    }

    @Test
    void filtroPorStatusTrazSoOsDoCliente() {
        assertThat(tools.buscarPedidos("pendente", mensagem(42, "ana:" + UUID.randomUUID())))
            .extracting(Pedido::getId).containsExactly(1L, 3L);
    }
}
