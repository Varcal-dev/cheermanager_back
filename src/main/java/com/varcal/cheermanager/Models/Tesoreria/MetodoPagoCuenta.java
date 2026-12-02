package com.varcal.cheermanager.Models.Tesoreria;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.Data;
import lombok.NoArgsConstructor;

/** A que cuenta entra el dinero de cada metodo de pago (uno por club y metodo). */
@Data
@NoArgsConstructor
@Entity
@Table(name = "metodo_pago_cuenta")
public class MetodoPagoCuenta {
    @org.hibernate.annotations.TenantId
    @Column(name = "club_id", nullable = false, updatable = false)
    @com.fasterxml.jackson.annotation.JsonIgnore
    private Integer clubId;

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Integer id;

    @Column(name = "metodo_pago_id", nullable = false)
    private Integer metodoPagoId;

    @Column(name = "cuenta_id", nullable = false)
    private Integer cuentaId;
}
