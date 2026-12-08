package com.exemplo.agente.ingestao;

import java.util.List;

import org.springframework.ai.document.Document;
import org.springframework.ai.reader.markdown.MarkdownDocumentReader;
import org.springframework.ai.reader.markdown.config.MarkdownDocumentReaderConfig;
import org.springframework.core.io.Resource;
import org.springframework.stereotype.Component;

/** Quebra o Markdown por seção; o título da seção vai para o metadado "title". */
@Component
class LeitorMarkdown implements LeitorDeDocumento {

    @Override
    public boolean suporta(String arquivo) {
        return arquivo.endsWith(".md");
    }

    @Override
    public List<Document> ler(Resource documento) {
        return new MarkdownDocumentReader(documento, MarkdownDocumentReaderConfig.builder().build()).get();
    }

    @Override
    public String secao(Document trecho) {
        Object titulo = trecho.getMetadata().get("title");
        return titulo != null && !titulo.toString().isBlank() ? titulo.toString() : "introdução";
    }
}
