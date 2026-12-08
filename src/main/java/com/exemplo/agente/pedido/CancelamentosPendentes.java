package com.exemplo.agente.pedido;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

import org.springframework.stereotype.Component;

/**
 * Guarda o pedido de cancelamento solicitado em cada conversa até o usuário confirmar.
 *
 * Fica em memória por ser de curta duração; com várias instâncias da aplicação, iria para o banco ou Redis.
 */
@Component
public class CancelamentosPendentes {

    static final Duration VALIDADE = Duration.ofMinutes(5);

    /** @param requisicaoId a mensagem do usuário em que o cancelamento foi solicitado */
    public record Pendente(Long pedidoId, String requisicaoId, Instant expiraEm) {}

    private final Map<String, Pendente> porConversa = new ConcurrentHashMap<>();
    private final Clock relogio;

    public CancelamentosPendentes() {
        this(Clock.systemUTC());
    }

    // Os testes passam um relógio controlado para verificar a expiração sem esperar 5 minutos
    CancelamentosPendentes(Clock relogio) {
        this.relogio = relogio;
    }

    public void registrar(String conversa, String requisicaoId, Long pedidoId) {
        porConversa.put(conversa, new Pendente(pedidoId, requisicaoId, Instant.now(relogio).plus(VALIDADE)));
    }

    public Optional<Pendente> buscar(String conversa) {
        Pendente pendente = porConversa.get(conversa);
        if (pendente != null && Instant.now(relogio).isAfter(pendente.expiraEm())) {
            porConversa.remove(conversa, pendente);
            return Optional.empty();
        }
        return Optional.ofNullable(pendente);
    }

    public void remover(String conversa) {
        porConversa.remove(conversa);
    }
}
