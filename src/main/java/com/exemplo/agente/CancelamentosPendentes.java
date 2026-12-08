package com.exemplo.agente;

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
 * A confirmação só vale numa requisição posterior à da solicitação: ou seja, o usuário precisa ter
 * mandado outra mensagem. Assim o modelo não consegue solicitar e confirmar na mesma resposta,
 * mesmo que ignore a instrução do system prompt.
 *
 * Fica em memória por ser de curta duração; com várias instâncias da aplicação, iria para o banco ou Redis.
 */
@Component
public class CancelamentosPendentes {

    static final Duration VALIDADE = Duration.ofMinutes(5);

    record Pendente(Long pedidoId, String requisicaoId, Instant expiraEm) {}

    private final Map<String, Pendente> porConversa = new ConcurrentHashMap<>();
    private final Clock relogio;

    public CancelamentosPendentes() {
        this(Clock.systemUTC());
    }

    // Os testes passam um relógio controlado para verificar a expiração sem esperar 5 minutos
    CancelamentosPendentes(Clock relogio) {
        this.relogio = relogio;
    }

    public void registrar(ContextoAgente ctx, Long pedidoId) {
        porConversa.put(ctx.chaveConversa(), new Pendente(pedidoId, ctx.requisicaoId(), Instant.now(relogio).plus(VALIDADE)));
    }

    public Optional<Pendente> buscar(ContextoAgente ctx) {
        Pendente pendente = porConversa.get(ctx.chaveConversa());
        if (pendente != null && Instant.now(relogio).isAfter(pendente.expiraEm())) {
            porConversa.remove(ctx.chaveConversa(), pendente);
            return Optional.empty();
        }
        return Optional.ofNullable(pendente);
    }

    public void remover(ContextoAgente ctx) {
        porConversa.remove(ctx.chaveConversa());
    }
}
