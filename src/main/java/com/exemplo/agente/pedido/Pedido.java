package com.exemplo.agente.pedido;

import java.math.BigDecimal;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

@Entity
@Table(name = "pedido")
public class Pedido {

    @Id
    private Long id;

    @Column(nullable = false)
    private Long clienteId;

    // Gravado pelo nome (PENDENTE, ENTREGUE...), não pela posição: reordenar o enum não corrompe o banco
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private StatusPedido status;

    @Column(nullable = false, precision = 12, scale = 2)
    private BigDecimal valor;

    protected Pedido() {
        // exigido pelo JPA
    }

    public Pedido(Long id, Long clienteId, StatusPedido status, BigDecimal valor) {
        this.id = id;
        this.clienteId = clienteId;
        this.status = status;
        this.valor = valor;
    }

    public boolean pertenceA(Long cliente) {
        return clienteId.equals(cliente);
    }

    public boolean podeSerCancelado() {
        return status == StatusPedido.PENDENTE;
    }

    public Long getId() {
        return id;
    }

    public Long getClienteId() {
        return clienteId;
    }

    public StatusPedido getStatus() {
        return status;
    }

    public BigDecimal getValor() {
        return valor;
    }
}
