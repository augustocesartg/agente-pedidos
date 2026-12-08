package com.exemplo.agente.transportadora;

import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;

import io.modelcontextprotocol.client.McpSyncClient;
import io.modelcontextprotocol.spec.McpSchema;

/**
 * Cliente MCP da transportadora. O Spring AI cria um McpSyncClient para cada conexão configurada em
 * spring.ai.mcp.client.streamable-http.connections; aqui se escolhe o da transportadora e se chama
 * a ferramenta dela pelo protocolo (tools/call).
 *
 * A conexão só é aberta na primeira chamada (spring.ai.mcp.client.initialized=false): com a
 * transportadora fora do ar, o agente sobe normalmente e só o rastreio fica indisponível.
 */
@Component
public class ClienteTransportadora {

    private static final Logger log = LoggerFactory.getLogger(ClienteTransportadora.class);

    static final String CONEXAO = "transportadora";
    static final String FERRAMENTA = "rastrearEntrega";

    private final ObjectProvider<List<McpSyncClient>> clientes;

    public ClienteTransportadora(ObjectProvider<List<McpSyncClient>> clientes) {
        this.clientes = clientes;
    }

    /** O rastreio como a transportadora devolve (JSON em texto). */
    public String rastrear(Long pedidoId) {
        McpSyncClient cliente = conexao();
        McpSchema.CallToolResult resultado;
        try {
            resultado = cliente.callTool(new McpSchema.CallToolRequest(FERRAMENTA, Map.of("pedidoId", pedidoId)));
        }
        catch (RuntimeException e) {
            log.warn("Transportadora indisponível: {}", e.getMessage());
            throw new TransportadoraIndisponivelException("A transportadora não respondeu", e);
        }

        String texto = resultado.content().stream()
            .filter(McpSchema.TextContent.class::isInstance)
            .map(c -> ((McpSchema.TextContent) c).text())
            .collect(Collectors.joining("\n"));
        if (Boolean.TRUE.equals(resultado.isError())) {
            log.warn("Transportadora respondeu com erro: {}", texto);
            throw new TransportadoraIndisponivelException("A transportadora respondeu com erro: " + texto, null);
        }
        return texto;
    }

    // O nome do cliente termina com o nome da conexão ("agente-pedidos - transportadora")
    private McpSyncClient conexao() {
        return clientes.getIfAvailable(List::of).stream()
            .filter(c -> c.getClientInfo().name().endsWith(CONEXAO))
            .findFirst()
            .orElseThrow(() -> new TransportadoraIndisponivelException("Conexão MCP com a transportadora não configurada", null));
    }
}
