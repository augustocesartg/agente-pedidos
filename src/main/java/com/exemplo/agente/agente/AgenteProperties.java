package com.exemplo.agente.agente;

import java.time.Duration;

import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.validation.annotation.Validated;

import com.exemplo.agente.agente.rag.ModoRag;

/**
 * Todas as propriedades "agente.*" num lugar só, com tipo, valor padrão e validação. Um valor inválido
 * (modo de RAG digitado errado, limite zero) derruba a subida com uma mensagem clara, em vez de o
 * código cair num padrão sem avisar.
 */
@Validated
@ConfigurationProperties("agente")
public record AgenteProperties(
    @Valid @DefaultValue Modelo modelo,
    @Valid @DefaultValue Rag rag,
    @Valid @DefaultValue Limite limite) {

    /**
     * @param timeout tempo máximo de cada chamada ao modelo
     * @param reserva modelo usado quando o principal falha de forma passageira; vazio desliga a reserva
     */
    public record Modelo(@NotNull @DefaultValue("30s") Duration timeout, @DefaultValue("") String reserva) {

        public boolean temReserva() {
            return reserva != null && !reserva.isBlank();
        }
    }

    /**
     * @param modeloTransformacao modelo mais barato usado pelo modo avançado para reescrever a pergunta
     * @param documentos          pasta (padrão de recursos do Spring) com os documentos indexados
     */
    public record Rag(
        @NotNull @DefaultValue("ferramenta") ModoRag modo,
        @DefaultValue("gemini-3.1-flash-lite") String modeloTransformacao,
        @DefaultValue("classpath:documentos/*") String documentos,
        @Valid @DefaultValue Busca busca) {}

    /**
     * @param topK   quantos trechos a busca devolve, no máximo
     * @param limiar similaridade mínima (0 a 1) para um trecho ser considerado relacionado
     */
    public record Busca(
        @Min(1) @DefaultValue("3") int topK,
        @DecimalMin("0.0") @DecimalMax("1.0") @DefaultValue("0.5") double limiar) {}

    public record Limite(@Min(1) @DefaultValue("10") int perguntasPorMinuto) {}
}
