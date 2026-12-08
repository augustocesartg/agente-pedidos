package com.exemplo.agente.agente.modelo;

import java.util.function.Function;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import com.exemplo.agente.agente.AgenteProperties;
import com.exemplo.agente.observabilidade.MetricasAgente;

import reactor.core.publisher.Flux;

/**
 * Executa uma chamada no modelo principal e, se ele falhar de forma passageira (cota, 5xx, tempo esgotado),
 * repete no modelo reserva. A chamada recebe o modelo a usar: null é o principal, configurado no Spring AI.
 * Erros definitivos (chave inválida, requisição malformada) sobem direto: outro modelo falharia igual.
 */
@Component
public class ExecucaoComReserva {

    private static final Logger log = LoggerFactory.getLogger(ExecucaoComReserva.class);

    private final AgenteProperties.Modelo config;
    private final ProvedorDoModelo provedor;
    private final MetricasAgente metricas;

    public ExecucaoComReserva(AgenteProperties propriedades, ProvedorDoModelo provedor, MetricasAgente metricas) {
        this.config = propriedades.modelo();
        this.provedor = provedor;
        this.metricas = metricas;
    }

    public <T> T executar(Function<String, T> chamada) {
        try {
            return chamada.apply(null);
        }
        catch (RuntimeException erro) {
            if (!podeUsarReserva(erro)) {
                throw erro;
            }
            avisarTroca(erro);
            return chamada.apply(config.reserva());
        }
    }

    /** No streaming, só dá para trocar de modelo antes do primeiro pedaço: depois, o cliente já recebeu texto. */
    public <T> Flux<T> executarEmStreaming(Function<String, Flux<T>> chamada) {
        boolean[] comecou = {false};
        return chamada.apply(null)
            .doOnNext(pedaco -> comecou[0] = true)
            .onErrorResume(erro -> !comecou[0] && podeUsarReserva(erro), erro -> {
                avisarTroca(erro);
                return chamada.apply(config.reserva());
            });
    }

    private boolean podeUsarReserva(Throwable erro) {
        return config.temReserva() && provedor.falhaPassageira(erro);
    }

    private void avisarTroca(Throwable erro) {
        metricas.usoDaReserva();
        log.warn("Modelo principal indisponível ({}), usando reserva: {}", erro.getMessage(), config.reserva());
    }
}
