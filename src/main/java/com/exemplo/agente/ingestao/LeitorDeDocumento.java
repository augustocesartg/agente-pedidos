package com.exemplo.agente.ingestao;

import java.util.List;

import org.springframework.ai.document.Document;
import org.springframework.core.io.Resource;

/**
 * Strategy: um leitor por formato de arquivo. A IngestaoDocumentos pergunta a cada leitor se ele
 * suporta o arquivo; um formato novo (HTML, DOCX) é um leitor novo, sem mexer na ingestão.
 */
interface LeitorDeDocumento {

    boolean suporta(String arquivo);

    List<Document> ler(Resource documento);

    /** Nome da seção de origem do trecho, para a resposta poder citar: cada leitor grava isso de um jeito. */
    String secao(Document trecho);
}
