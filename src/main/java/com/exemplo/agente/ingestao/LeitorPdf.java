package com.exemplo.agente.ingestao;

import java.util.List;

import org.springframework.ai.document.Document;
import org.springframework.ai.reader.pdf.PagePdfDocumentReader;
import org.springframework.core.io.Resource;
import org.springframework.stereotype.Component;

/** Quebra o PDF por página; o número da página vai para o metadado "page_number". */
@Component
class LeitorPdf implements LeitorDeDocumento {

    @Override
    public boolean suporta(String arquivo) {
        return arquivo.endsWith(".pdf");
    }

    @Override
    public List<Document> ler(Resource documento) {
        return new PagePdfDocumentReader(documento).get();
    }

    @Override
    public String secao(Document trecho) {
        Object pagina = trecho.getMetadata().get("page_number");
        return pagina != null ? "página " + pagina : "introdução";
    }
}
