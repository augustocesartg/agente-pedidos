package com.exemplo.agente;

import java.math.BigDecimal;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

@Entity
@Table(name = "pedido")
public class Pedido {

    public static final String PENDENTE = "PENDENTE";
    public static final String ENTREGUE = "ENTREGUE";
    public static final String CANCELADO = "CANCELADO";

    @Id
    private Long id;

    @Column(nullable = false)
    private Long clienteId;

    @Column(nullable = false, length = 20)
    private String status;

    @Column(nullable = false, precision = 12, scale = 2)
    private BigDecimal valor;

    protected Pedido() {
        // exigido pelo JPA
    }

    public Pedido(Long id, Long clienteId, String status, BigDecimal valor) {
        this.id = id;
        this.clienteId = clienteId;
        this.status = status;
        this.valor = valor;
    }

    public Long getId() {
        return id;
    }

    public Long getClienteId() {
        return clienteId;
    }

    public String getStatus() {
        return status;
    }

    public BigDecimal getValor() {
        return valor;
    }
}
