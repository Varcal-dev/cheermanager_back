package com.varcal.cheermanager.repository.Contabilidad;

import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;

import com.varcal.cheermanager.Models.Contabilidad.PeriodoEvento;

public interface PeriodoEventoRepository extends JpaRepository<PeriodoEvento, Integer> {
    List<PeriodoEvento> findByPeriodoOrderByIdDesc(String periodo);
}
