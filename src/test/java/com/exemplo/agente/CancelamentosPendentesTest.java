package com.exemplo.agente;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;

import org.junit.jupiter.api.Test;

/** Teste de unidade puro: sem Spring e sem banco, com um relógio que o teste avança. */
class CancelamentosPendentesTest {

    private final RelogioDeTeste relogio = new RelogioDeTeste();
    private final CancelamentosPendentes pendentes = new CancelamentosPendentes(relogio);
    private final ContextoAgente ctx = new ContextoAgente(42L, "ana:conversa", "req-1");

    @Test
    void pedidoAguardandoConfirmacaoExpiraDepoisDaValidade() {
        pendentes.registrar(ctx, 3L);

        relogio.avancar(CancelamentosPendentes.VALIDADE.minusSeconds(1));
        assertThat(pendentes.buscar(ctx)).isPresent();

        relogio.avancar(Duration.ofSeconds(2));
        assertThat(pendentes.buscar(ctx)).isEmpty();
    }

    @Test
    void conversasDiferentesNaoSeMisturam() {
        pendentes.registrar(ctx, 3L);

        assertThat(pendentes.buscar(new ContextoAgente(7L, "bruno:conversa", "req-2"))).isEmpty();
    }
}
