package com.exemplo.agente.agente;

/**
 * Quem está sendo atendido, já resolvido pela camada web a partir do login. O agente recebe valores
 * simples e não depende do Spring Security: poderia ser chamado de um teste, de uma fila ou de outro canal.
 *
 * @param usuario   login, usado para separar as conversas de cada usuário
 * @param clienteId cliente da loja, entregue às ferramentas
 */
public record ClienteAtendido(String usuario, Long clienteId) {}
