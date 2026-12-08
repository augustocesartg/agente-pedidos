package com.exemplo.transportadora;

import java.time.Clock;
import java.time.LocalDate;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.stereotype.Component;

/**
 * Rastreio simulado. A transportadora conhece pedidos, não clientes: ela entrega o rastreio de
 * qualquer pedido que receber. Quem garante que um cliente só veja os próprios pedidos é a loja,
 * antes de chamar esta ferramenta.
 */
@Component
public class RastreioTools {

    private static final Logger log = LoggerFactory.getLogger(RastreioTools.class);

    public enum Situacao { AGUARDANDO_COLETA, EM_TRANSITO, SAIU_PARA_ENTREGA, ENTREGUE, NAO_ENCONTRADO }

    /** @param diasParaChegar a partir de hoje; nulo quando não se aplica */
    private record Etapa(Situacao situacao, String cidadeAtual, Integer diasParaChegar) {}

    // Dados fixos para os pedidos de exemplo da loja
    private static final Map<Long, Etapa> ETAPAS = Map.of(
        1L, new Etapa(Situacao.EM_TRANSITO, "Curitiba - PR", 2),
        2L, new Etapa(Situacao.ENTREGUE, "Porto Alegre - RS", null),
        3L, new Etapa(Situacao.AGUARDANDO_COLETA, "São Paulo - SP", 5),
        4L, new Etapa(Situacao.SAIU_PARA_ENTREGA, "Belo Horizonte - MG", 0));

    public record Rastreio(Long pedidoId, Situacao situacao, String cidadeAtual, LocalDate previsaoDeChegada) {}

    private final Clock relogio;

    public RastreioTools() {
        this(Clock.systemDefaultZone());
    }

    RastreioTools(Clock relogio) {
        this.relogio = relogio;
    }

    @Tool(description = "Situação da entrega de um pedido: etapa, cidade onde está e previsão de chegada")
    public Rastreio rastrearEntrega(@ToolParam(description = "Número do pedido na loja") Long pedidoId) {
        log.info("Rastreio pedido pela loja: pedido {}", pedidoId);
        Etapa etapa = ETAPAS.get(pedidoId);
        if (etapa == null) {
            return new Rastreio(pedidoId, Situacao.NAO_ENCONTRADO, null, null);
        }
        LocalDate previsao = etapa.diasParaChegar() == null ? null : LocalDate.now(relogio).plusDays(etapa.diasParaChegar());
        return new Rastreio(pedidoId, etapa.situacao(), etapa.cidadeAtual(), previsao);
    }
}
