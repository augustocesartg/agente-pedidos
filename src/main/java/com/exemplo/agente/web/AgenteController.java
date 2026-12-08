package com.exemplo.agente.web;

import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import org.springframework.http.MediaType;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.exemplo.agente.agente.AgenteService;
import com.exemplo.agente.agente.ClienteAtendido;
import com.exemplo.agente.agente.RespostaAgente;
import com.exemplo.agente.seguranca.UsuarioDaLoja;

import reactor.core.publisher.Flux;

@RestController
@RequestMapping("/agente")
public class AgenteController {

    private final AgenteService agente;
    private final LimiteDeUso limiteDeUso;

    public AgenteController(AgenteService agente, LimiteDeUso limiteDeUso) {
        this.agente = agente;
        this.limiteDeUso = limiteDeUso;
    }

    public record Pergunta(
        @Size(max = 64) @Pattern(regexp = "[A-Za-z0-9_-]*") String conversaId,
        @NotBlank @Size(max = 2000) String mensagem) {}

    /** Resposta completa em JSON: para outros sistemas ou para um front-end que monta a tela com os campos. */
    @PostMapping
    public RespostaAgente perguntar(@Valid @RequestBody Pergunta pergunta, @AuthenticationPrincipal UsuarioDaLoja usuario) {
        limiteDeUso.registrar(usuario.getUsername());
        return agente.perguntar(pergunta.conversaId(), pergunta.mensagem(), clienteAtendido(usuario));
    }

    /** Texto em streaming (Server-Sent Events): o cliente recebe a resposta aos pedaços, como num chat. */
    @PostMapping(path = "/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public Flux<String> perguntarEmStreaming(@Valid @RequestBody Pergunta pergunta,
                                             @AuthenticationPrincipal UsuarioDaLoja usuario,
                                             HttpServletResponse resposta) {
        limiteDeUso.registrar(usuario.getUsername());
        // O Spring tira o charset do produces no SSE; sem ele, clientes como o da IDE leem o UTF-8 como Latin-1
        resposta.setContentType("text/event-stream;charset=UTF-8");
        return agente.perguntarEmStreaming(pergunta.conversaId(), pergunta.mensagem(), clienteAtendido(usuario));
    }

    // O controller traduz o login em valores simples; o agente não conhece o Spring Security
    private static ClienteAtendido clienteAtendido(UsuarioDaLoja usuario) {
        return new ClienteAtendido(usuario.getUsername(), usuario.clienteId());
    }
}
