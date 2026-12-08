package com.exemplo.agente.pedido;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;

import org.junit.jupiter.api.Test;

import com.exemplo.agente.RelogioDeTeste;

/** Teste de unidade puro: sem Spring e sem banco, com um relógio que o teste avança. */
class CancelamentosPendentesTest {

    private final RelogioDeTeste relogio = new RelogioDeTeste();
    private final CancelamentosPendentes pendentes = new CancelamentosPendentes(relogio);

    @Test
    void pedidoAguardandoConfirmacaoExpiraDepoisDaValidade() {
        pendentes.registrar("conversa-da-ana", "req-1", 3L);

        relogio.avancar(CancelamentosPendentes.VALIDADE.minusSeconds(1));
        assertThat(pendentes.buscar("conversa-da-ana")).isPresent();

        relogio.avancar(Duration.ofSeconds(2));
        assertThat(pendentes.buscar("conversa-da-ana")).isEmpty();
    }

    @Test
    void conversasDiferentesNaoSeMisturam() {
        pendentes.registrar("conversa-da-ana", "req-1", 3L);

        assertThat(pendentes.buscar("conversa-do-bruno")).isEmpty();
    }
}
