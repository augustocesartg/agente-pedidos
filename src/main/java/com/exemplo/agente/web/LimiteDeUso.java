package com.exemplo.agente.web;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import com.exemplo.agente.agente.AgenteProperties;
import com.exemplo.agente.observabilidade.MetricasAgente;

/**
 * Limite de perguntas por usuário numa janela deslizante de um minuto. Cada pergunta custa chamadas
 * ao modelo (e dinheiro, fora do nível gratuito): sem limite, um único usuário ou script esgota a cota de todos.
 *
 * Fica em memória, então vale por instância. Com várias instâncias, o contador iria para um lugar
 * compartilhado, como o Redis, ou para o gateway de API na frente da aplicação.
 */
@Component
public class LimiteDeUso {

    private static final Duration JANELA = Duration.ofMinutes(1);

    private final int perguntasPorMinuto;
    private final Clock relogio;
    private final MetricasAgente metricas;
    private final Map<String, Deque<Instant>> perguntasPorUsuario = new ConcurrentHashMap<>();

    @Autowired
    public LimiteDeUso(AgenteProperties propriedades, MetricasAgente metricas) {
        this(propriedades.limite().perguntasPorMinuto(), metricas, Clock.systemUTC());
    }

    LimiteDeUso(int perguntasPorMinuto, MetricasAgente metricas, Clock relogio) {
        this.perguntasPorMinuto = perguntasPorMinuto;
        this.metricas = metricas;
        this.relogio = relogio;
    }

    /** Registra a pergunta ou, se o usuário passou do limite, lança LimiteExcedidoException. */
    public void registrar(String usuario) {
        Instant agora = Instant.now(relogio);
        Duration[] espera = {Duration.ZERO};

        // compute roda atomicamente por usuário: duas perguntas simultâneas não passam juntas do limite
        perguntasPorUsuario.compute(usuario, (u, horarios) -> {
            Deque<Instant> recentes = horarios == null ? new ArrayDeque<>() : horarios;
            while (!recentes.isEmpty() && !recentes.peekFirst().isAfter(agora.minus(JANELA))) {
                recentes.pollFirst();
            }
            if (recentes.size() >= perguntasPorMinuto) {
                espera[0] = Duration.between(agora, recentes.peekFirst().plus(JANELA));
            }
            else {
                recentes.addLast(agora);
            }
            return recentes;
        });

        if (!espera[0].isZero()) {
            metricas.limiteExcedido();
            throw new LimiteExcedidoException(espera[0]);
        }
    }

    public static class LimiteExcedidoException extends RuntimeException {

        private final Duration espera;

        LimiteExcedidoException(Duration espera) {
            super("Limite de perguntas por minuto atingido.");
            this.espera = espera;
        }

        /** Segundos até a pergunta mais antiga sair da janela, arredondado para cima. */
        public long segundosParaTentarDeNovo() {
            return Math.max(1, (espera.toMillis() + 999) / 1000);
        }
    }
}
