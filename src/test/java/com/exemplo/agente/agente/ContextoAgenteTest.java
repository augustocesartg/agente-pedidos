package com.exemplo.agente.agente;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;


class ContextoAgenteTest {

    private static final String CONVERSA_LONGA = "c".repeat(64);

    @Test
    void mesmaConversaDoMesmoUsuarioGeraSempreAMesmaChave() {
        assertThat(ContextoAgente.chaveDaConversa("ana", "pedidos"))
            .isEqualTo(ContextoAgente.chaveDaConversa("ana", "pedidos"));
    }

    @Test
    void usuariosDiferentesNaoCompartilhamConversa() {
        assertThat(ContextoAgente.chaveDaConversa("ana", "pedidos"))
            .isNotEqualTo(ContextoAgente.chaveDaConversa("bruno", "pedidos"));
    }

    @Test
    void chaveCabeNaColunaDaMemoriaMesmoComConversaIdNoTamanhoMaximo() {
        assertThat(ContextoAgente.chaveDaConversa("ana", CONVERSA_LONGA)).hasSize(36);
    }
}
