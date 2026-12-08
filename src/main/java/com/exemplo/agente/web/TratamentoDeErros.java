package com.exemplo.agente.web;

import java.util.Map;
import java.util.stream.Collectors;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.retry.NonTransientAiException;
import org.springframework.ai.retry.TransientAiException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.client.ResourceAccessException;

import com.exemplo.agente.agente.RespostaVaziaException;
import com.exemplo.agente.agente.modelo.ProvedorDoModelo;

/**
 * Transforma as falhas em respostas claras (RFC 9457, application/problem+json) em vez do 500 genérico.
 * Detalhes técnicos vão para o log, não para o cliente.
 */
@RestControllerAdvice
public class TratamentoDeErros {

    private static final Logger log = LoggerFactory.getLogger(TratamentoDeErros.class);

    private final ProvedorDoModelo provedor;

    public TratamentoDeErros(ProvedorDoModelo provedor) {
        this.provedor = provedor;
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    ProblemDetail requisicaoInvalida(MethodArgumentNotValidException e) {
        Map<String, String> campos = e.getBindingResult().getFieldErrors().stream()
            .collect(Collectors.toMap(f -> f.getField(), f -> String.valueOf(f.getDefaultMessage()), (a, b) -> a));
        ProblemDetail problema = ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, "Requisição inválida.");
        problema.setProperty("campos", campos);
        return problema;
    }

    // Retry-After diz ao cliente quantos segundos esperar, em vez de ele tentar de novo em seguida
    @ExceptionHandler(LimiteDeUso.LimiteExcedidoException.class)
    ResponseEntity<ProblemDetail> limiteExcedido(LimiteDeUso.LimiteExcedidoException e) {
        long segundos = e.segundosParaTentarDeNovo();
        return ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS)
            .header(HttpHeaders.RETRY_AFTER, String.valueOf(segundos))
            .body(ProblemDetail.forStatusAndDetail(HttpStatus.TOO_MANY_REQUESTS,
                "Você enviou muitas perguntas em pouco tempo. Tente de novo em %d segundos.".formatted(segundos)));
    }

    // A API do modelo não está acessível: conexão recusada, timeout etc.
    @ExceptionHandler(ResourceAccessException.class)
    ProblemDetail modeloIndisponivel(ResourceAccessException e) {
        log.error("Modelo indisponível", e);
        return ProblemDetail.forStatusAndDetail(HttpStatus.SERVICE_UNAVAILABLE,
            "O assistente está indisponível no momento. Tente novamente em instantes.");
    }

    // Erro devolvido pelo provedor do modelo
    @ExceptionHandler({TransientAiException.class, NonTransientAiException.class})
    ProblemDetail erroDoModelo(RuntimeException e) {
        log.error("Erro do provedor do modelo", e);
        return ProblemDetail.forStatusAndDetail(HttpStatus.BAD_GATEWAY,
            "O assistente não conseguiu processar a pergunta. Tente novamente.");
    }

    @ExceptionHandler(RespostaVaziaException.class)
    ProblemDetail respostaVazia(RespostaVaziaException e) {
        log.warn("O modelo não gerou resposta utilizável após nova tentativa");
        return ProblemDetail.forStatusAndDetail(HttpStatus.BAD_GATEWAY,
            "O assistente não conseguiu gerar uma resposta. Envie a pergunta novamente.");
    }

    @ExceptionHandler(Exception.class)
    ProblemDetail erroInesperado(Exception e) {
        // O modelo principal e o reserva falharam por cota, instabilidade ou tempo esgotado
        if (provedor.falhaPassageira(e)) {
            log.warn("Modelos indisponíveis: {}", e.getMessage());
            return ProblemDetail.forStatusAndDetail(HttpStatus.SERVICE_UNAVAILABLE,
                "O assistente está indisponível no momento. Tente novamente em instantes.");
        }
        log.error("Erro inesperado no agente", e);
        return ProblemDetail.forStatusAndDetail(HttpStatus.INTERNAL_SERVER_ERROR,
            "Erro inesperado. Tente novamente.");
    }
}
