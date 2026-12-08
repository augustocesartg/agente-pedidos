package com.exemplo.agente.agente;

import java.util.List;

import com.fasterxml.jackson.annotation.JsonPropertyDescription;

/**
 * Resposta estruturada do agente. O Spring AI gera um JSON Schema deste record, pede ao modelo
 * uma resposta nesse formato e converte o JSON de volta para o record.
 * As descrições abaixo vão para o schema e orientam o modelo.
 */
public record RespostaAgente(

    @JsonPropertyDescription("Resposta ao cliente, em português; pode usar Markdown")
    String resposta,

    @JsonPropertyDescription("IDs dos pedidos citados na resposta; lista vazia se nenhum")
    List<Long> pedidosCitados,

    @JsonPropertyDescription("""
        Próxima ação esperada do cliente: CONFIRMAR_CANCELAMENTO quando houver cancelamento aguardando
        confirmação; CONTATAR_ATENDIMENTO quando ele precisar falar com a central (por exemplo, para trocas);
        NENHUMA nos demais casos""")
    AcaoSugerida acaoSugerida) {

    public enum AcaoSugerida {
        NENHUMA, CONFIRMAR_CANCELAMENTO, CONTATAR_ATENDIMENTO
    }
}
