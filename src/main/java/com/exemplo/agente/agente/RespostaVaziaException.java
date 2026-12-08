package com.exemplo.agente.agente;

/** O modelo não gerou uma resposta utilizável (texto vazio ou JSON inválido), nem na nova tentativa. */
public class RespostaVaziaException extends RuntimeException {

    RespostaVaziaException() {
        super("O modelo não gerou uma resposta.");
    }
}
