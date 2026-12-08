package com.exemplo.agente.pedido;

import java.util.Arrays;
import java.util.Locale;
import java.util.Optional;

public enum StatusPedido {
    PENDENTE, ENTREGUE, CANCELADO;

    /** Converte texto livre ("pendente", " ENTREGUE "); vazio ou desconhecido não é status nenhum. */
    public static Optional<StatusPedido> doTexto(String texto) {
        if (texto == null || texto.isBlank()) {
            return Optional.empty();
        }
        String nome = texto.strip().toUpperCase(Locale.ROOT);
        return Arrays.stream(values()).filter(s -> s.name().equals(nome)).findFirst();
    }
}
