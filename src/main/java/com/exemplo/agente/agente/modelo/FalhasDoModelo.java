package com.exemplo.agente.agente.modelo;

import java.io.InterruptedIOException;

import com.google.genai.errors.ApiException;
import com.google.genai.errors.GenAiIOException;

import org.springframework.ai.retry.TransientAiException;

/**
 * Separa as falhas passageiras do modelo (vale tentar outro modelo) das definitivas (chave inválida,
 * modelo inexistente, requisição malformada: outro modelo falharia igual, e o problema precisa aparecer).
 * O Spring AI embrulha o erro do SDK em outras exceções, por isso a causa é procurada na cadeia inteira.
 */
public final class FalhasDoModelo {

    private FalhasDoModelo() {
    }

    public static boolean passageira(Throwable erro) {
        for (Throwable t = erro; t != null; t = t.getCause()) {
            if (t instanceof ApiException api) {
                return api.code() == 429 || api.code() >= 500;   // cota esgotada ou instabilidade do provedor
            }
            if (t instanceof InterruptedIOException          // inclui o SocketTimeoutException do tempo máximo
                    || t instanceof GenAiIOException
                    || t instanceof TransientAiException) {
                return true;
            }
        }
        return false;
    }
}
