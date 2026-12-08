package com.exemplo.agente.transportadora;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;

import io.modelcontextprotocol.client.McpSyncClient;
import io.modelcontextprotocol.spec.McpSchema;

/** O cliente MCP simulado, como o SDK responde ou falha. */
class ClienteTransportadoraTest {

    private final McpSyncClient mcp = mock(McpSyncClient.class);
    @SuppressWarnings("unchecked")
    private final ObjectProvider<List<McpSyncClient>> clientes = mock(ObjectProvider.class);
    private final ClienteTransportadora transportadora = new ClienteTransportadora(clientes);

    @BeforeEach
    void conexaoDaTransportadora() {
        when(mcp.getClientInfo()).thenReturn(new McpSchema.Implementation("agente-pedidos - transportadora", "1.0.0"));
        when(clientes.getIfAvailable(any())).thenReturn(List.of(mcp));
    }

    private static McpSchema.CallToolResult resultado(String texto, boolean erro) {
        return McpSchema.CallToolResult.builder()
            .content(List.of(new McpSchema.TextContent(texto)))
            .isError(erro)
            .build();
    }

    @Test
    void devolveOTextoDoRastreio() {
        when(mcp.callTool(any())).thenReturn(resultado("{\"situacao\":\"EM_TRANSITO\"}", false));

        assertThat(transportadora.rastrear(1L)).contains("EM_TRANSITO");
    }

    @Test
    void falhaDeConexaoViraIndisponivel() {
        when(mcp.callTool(any())).thenThrow(new RuntimeException("Connection refused"));

        assertThatThrownBy(() -> transportadora.rastrear(1L)).isInstanceOf(TransportadoraIndisponivelException.class);
    }

    @Test
    void erroDaFerramentaViraIndisponivel() {
        when(mcp.callTool(any())).thenReturn(resultado("Falha interna", true));

        assertThatThrownBy(() -> transportadora.rastrear(1L)).isInstanceOf(TransportadoraIndisponivelException.class);
    }

    @Test
    void semConexaoConfiguradaViraIndisponivel() {
        when(clientes.getIfAvailable(any())).thenReturn(List.of());

        assertThatThrownBy(() -> transportadora.rastrear(1L)).isInstanceOf(TransportadoraIndisponivelException.class);
    }
}
