package com.exemplo.transportadora;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;

import io.modelcontextprotocol.client.McpClient;
import io.modelcontextprotocol.client.McpSyncClient;
import io.modelcontextprotocol.client.transport.HttpClientStreamableHttpTransport;
import io.modelcontextprotocol.spec.McpSchema;

/** O servidor pelo protocolo, com o cliente MCP do SDK: o mesmo caminho que o agente usa. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class RastreioMcpTest {

    @Value("${local.server.port}")
    int porta;

    private McpSyncClient cliente;

    @BeforeEach
    void conectar() {
        cliente = McpClient.sync(HttpClientStreamableHttpTransport.builder("http://localhost:" + porta)
                .endpoint("/mcp")
                .build())
            .build();
        cliente.initialize();
    }

    @AfterEach
    void desconectar() {
        cliente.close();
    }

    @Test
    void publicaAFerramentaDeRastreio() {
        assertThat(cliente.listTools().tools())
            .extracting(McpSchema.Tool::name)
            .containsExactly("rastrearEntrega");
    }

    @Test
    void rastreiaUmPedido() {
        McpSchema.CallToolResult resultado =
            cliente.callTool(new McpSchema.CallToolRequest("rastrearEntrega", Map.of("pedidoId", 1)));

        assertThat(resultado.isError()).isFalse();
        assertThat(((McpSchema.TextContent) resultado.content().get(0)).text())
            .contains("EM_TRANSITO", "Curitiba");
    }

    @Test
    void pedidoDesconhecidoNaoEhErro() {
        McpSchema.CallToolResult resultado =
            cliente.callTool(new McpSchema.CallToolRequest("rastrearEntrega", Map.of("pedidoId", 999)));

        assertThat(((McpSchema.TextContent) resultado.content().get(0)).text()).contains("NAO_ENCONTRADO");
    }
}
