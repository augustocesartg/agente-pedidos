package com.exemplo.agente.transportadora;

/** A transportadora não respondeu ou respondeu com erro. */
public class TransportadoraIndisponivelException extends RuntimeException {

    TransportadoraIndisponivelException(String mensagem, Throwable causa) {
        super(mensagem, causa);
    }
}
