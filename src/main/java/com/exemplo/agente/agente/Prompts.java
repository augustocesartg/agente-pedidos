package com.exemplo.agente.agente;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;

import org.springframework.ai.chat.prompt.PromptTemplate;
import org.springframework.core.io.Resource;
import org.springframework.core.io.ResourceLoader;
import org.springframework.stereotype.Component;

/**
 * Carrega os prompts de src/main/resources/prompts (arquivos .st, com variáveis entre chaves).
 * Ficam fora do código para poder ajustar o texto sem mexer no Java. Um arquivo que falte
 * derruba a subida da aplicação, e não uma conversa no meio.
 */
@Component
public class Prompts {

    private final ResourceLoader recursos;

    public Prompts(ResourceLoader recursos) {
        this.recursos = recursos;
    }

    /** O texto do prompt, por exemplo texto("rag/compressao") lê prompts/rag/compressao.st. */
    public String texto(String nome) {
        Resource arquivo = recursos.getResource("classpath:prompts/" + nome + ".st");
        if (!arquivo.exists()) {
            throw new IllegalStateException("Prompt não encontrado: prompts/" + nome + ".st");
        }
        try {
            return arquivo.getContentAsString(StandardCharsets.UTF_8);
        }
        catch (IOException e) {
            throw new UncheckedIOException("Não foi possível ler o prompt " + nome, e);
        }
    }

    public PromptTemplate template(String nome) {
        return new PromptTemplate(texto(nome));
    }
}
