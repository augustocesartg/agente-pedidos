package com.exemplo.agente.seguranca;

import java.util.List;

import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.userdetails.User;

/** Usuário autenticado que sabe a qual cliente da loja corresponde. */
public class UsuarioDaLoja extends User {

    private final Long clienteId;

    UsuarioDaLoja(String usuario, String senhaCodificada, Long clienteId) {
        super(usuario, senhaCodificada, List.of(new SimpleGrantedAuthority("ROLE_CLIENTE")));
        this.clienteId = clienteId;
    }

    public Long clienteId() {
        return clienteId;
    }
}
