package com.exemplo.agente.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;

import java.time.Duration;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;

import com.exemplo.agente.observabilidade.MetricasAgente;
import com.exemplo.agente.RelogioDeTeste;
import com.exemplo.agente.agente.modelo.ProvedorDoModelo;

/** Teste de unidade puro, com um relógio que o teste avança. */
class LimiteDeUsoTest {

    private final RelogioDeTeste relogio = new RelogioDeTeste();
    private final SimpleMeterRegistry registro = new SimpleMeterRegistry();
    private final LimiteDeUso limite = new LimiteDeUso(3, new MetricasAgente(registro), relogio);

    @Test
    void acimaDoLimiteRecusaEDizQuantoEsperar() {
        limite.registrar("ana");
        relogio.avancar(Duration.ofSeconds(20));
        limite.registrar("ana");
        limite.registrar("ana");

        // A pergunta mais antiga sai da janela em 40 segundos
        assertThatThrownBy(() -> limite.registrar("ana"))
            .isInstanceOfSatisfying(LimiteDeUso.LimiteExcedidoException.class,
                e -> assertThat(e.segundosParaTentarDeNovo()).isEqualTo(40));
        assertThat(registro.counter("agente.limite.excedido").count()).isEqualTo(1);
    }

    @Test
    void aJanelaDeslizaEAPerguntaMaisAntigaLiberaVaga() {
        limite.registrar("ana");
        relogio.avancar(Duration.ofSeconds(30));
        limite.registrar("ana");
        limite.registrar("ana");

        relogio.avancar(Duration.ofSeconds(31));   // a primeira saiu da janela; as outras duas ainda contam
        limite.registrar("ana");

        assertThatThrownBy(() -> limite.registrar("ana")).isInstanceOf(LimiteDeUso.LimiteExcedidoException.class);
    }

    @Test
    void perguntaRecusadaNaoOcupaVaga() {
        limite.registrar("ana");
        limite.registrar("ana");
        limite.registrar("ana");
        for (int i = 0; i < 5; i++) {
            assertThatThrownBy(() -> limite.registrar("ana")).isInstanceOf(LimiteDeUso.LimiteExcedidoException.class);
        }

        relogio.avancar(Duration.ofSeconds(61));
        limite.registrar("ana");
    }

    @Test
    void cadaUsuarioTemOSeuLimite() {
        limite.registrar("ana");
        limite.registrar("ana");
        limite.registrar("ana");

        limite.registrar("bruno");
    }

    @Test
    void limiteExcedidoViraRespostaHttp429ComRetryAfter() {
        limite.registrar("ana");
        limite.registrar("ana");
        limite.registrar("ana");
        LimiteDeUso.LimiteExcedidoException erro = null;
        try {
            limite.registrar("ana");
        }
        catch (LimiteDeUso.LimiteExcedidoException e) {
            erro = e;
        }

        ResponseEntity<ProblemDetail> resposta = new TratamentoDeErros(mock(ProvedorDoModelo.class)).limiteExcedido(erro);

        assertThat(resposta.getStatusCode()).isEqualTo(HttpStatus.TOO_MANY_REQUESTS);
        assertThat(resposta.getHeaders().getFirst(HttpHeaders.RETRY_AFTER)).isEqualTo("60");
    }
}
