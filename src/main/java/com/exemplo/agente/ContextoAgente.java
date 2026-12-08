package com.exemplo.agente;

import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import org.springframework.ai.chat.model.ToolContext;

/**
 * Dados que o código entrega às ferramentas sem passar pelo modelo.
 * O modelo não vê nem consegue alterar nada daqui: ele só escolhe os parâmetros anotados com @ToolParam.
 *
 * @param clienteId    cliente do usuário autenticado
 * @param chaveConversa identifica a conversa de um usuário (ver {@link #chaveDaConversa})
 * @param requisicaoId identifica a requisição HTTP atual (uma mensagem do usuário)
 * @param ferramentasChamadas ferramentas que o modelo chamou nesta mensagem, conferidas pelo GuardrailSaida
 */
public record ContextoAgente(Long clienteId, String chaveConversa, String requisicaoId,
                             Set<String> ferramentasChamadas) {

    private static final String CHAVE = "contextoAgente";

    public ContextoAgente(Long clienteId, String chaveConversa, String requisicaoId) {
        // As ferramentas podem rodar em outras threads: o conjunto precisa aceitar escrita concorrente
        this(clienteId, chaveConversa, requisicaoId, ConcurrentHashMap.newKeySet());
    }

    public void registrarFerramenta(String nome) {
        ferramentasChamadas.add(nome);
    }

    public boolean chamou(String ferramenta) {
        return ferramentasChamadas.contains(ferramenta);
    }

    /**
     * UUID gerado a partir de usuário + conversa: o mesmo par gera sempre a mesma chave, e usuários
     * diferentes nunca se misturam. Tem sempre 36 caracteres, o tamanho da coluna conversation_id da
     * tabela de memória do Spring AI; "usuario:conversaId" direto estourava a coluna com ids longos.
     */
    public static String chaveDaConversa(String usuario, String conversa) {
        return UUID.nameUUIDFromBytes((usuario + ":" + conversa).getBytes(StandardCharsets.UTF_8)).toString();
    }

    public Map<String, Object> comoMapa() {
        return Map.of(CHAVE, this);
    }

    /** Nulo quando a ferramenta é chamada de fora do agente, como pelo servidor MCP. */
    public static ContextoAgente de(ToolContext toolContext) {
        return toolContext == null ? null : (ContextoAgente) toolContext.getContext().get(CHAVE);
    }
}
