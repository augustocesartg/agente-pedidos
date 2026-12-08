package com.exemplo.agente.agente;

import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.UUID;

import org.springframework.ai.chat.model.ToolContext;

/**
 * Dados que o código entrega às ferramentas sem passar pelo modelo.
 * O modelo não vê nem consegue alterar nada daqui: ele só escolhe os parâmetros anotados com @ToolParam.
 *
 * @param clienteId     cliente do usuário autenticado
 * @param chaveConversa identifica a conversa de um usuário (ver {@link #chaveDaConversa})
 * @param requisicaoId  identifica a mensagem atual do usuário
 */
public record ContextoAgente(Long clienteId, String chaveConversa, String requisicaoId) {

    static final String CHAVE = "contextoAgente";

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
