package com.exemplo.agente.agente.ferramentas;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.util.Optional;

import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.model.ToolContext;

import com.exemplo.agente.agente.ContextoAgente;
import com.exemplo.agente.pedido.Pedido;
import com.exemplo.agente.pedido.PedidoRepository;
import com.exemplo.agente.pedido.StatusPedido;
import com.exemplo.agente.transportadora.ClienteTransportadora;
import com.exemplo.agente.transportadora.TransportadoraIndisponivelException;

/** O adaptador local da ferramenta de terceiro: o dono do pedido é conferido antes de qualquer chamada. */
class EntregaToolsTest {

    private final PedidoRepository pedidos = mock(PedidoRepository.class);
    private final ClienteTransportadora transportadora = mock(ClienteTransportadora.class);
    private final EntregaTools tools = new EntregaTools(pedidos, transportadora);

    private static ToolContext da(long clienteId) {
        return new ToolContext(new ContextoAgente(clienteId, "conversa", "req").comoMapa());
    }

    @Test
    void pedidoDoClienteEhRastreadoNaTransportadora() {
        when(pedidos.findByIdAndClienteId(1L, 42L))
            .thenReturn(Optional.of(new Pedido(1L, 42L, StatusPedido.PENDENTE, new BigDecimal("150.00"))));
        when(transportadora.rastrear(1L)).thenReturn("{\"situacao\":\"EM_TRANSITO\"}");

        assertThat(tools.rastrearEntrega(1L, da(42)).rastreio()).contains("EM_TRANSITO");
    }

    @Test
    void pedidoDeOutroClienteNemChegaATransportadora() {
        when(pedidos.findByIdAndClienteId(4L, 42L)).thenReturn(Optional.empty());

        EntregaTools.RespostaRastreio resposta = tools.rastrearEntrega(4L, da(42));

        assertThat(resposta.rastreio()).isNull();
        assertThat(resposta.orientacao()).contains("não encontrado");
        verify(transportadora, never()).rastrear(anyLong());
    }

    @Test
    void transportadoraForaDoArViraOrientacaoEmVezDeErro() {
        when(pedidos.findByIdAndClienteId(1L, 42L))
            .thenReturn(Optional.of(new Pedido(1L, 42L, StatusPedido.PENDENTE, new BigDecimal("150.00"))));
        when(transportadora.rastrear(1L)).thenThrow(mock(TransportadoraIndisponivelException.class));

        assertThat(tools.rastrearEntrega(1L, da(42)).orientacao()).contains("indisponível");
    }
}
