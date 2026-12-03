package com.varcal.cheermanager.repository.Gastos;

import java.util.Optional;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import com.varcal.cheermanager.Models.Gastos.Tercero;

public interface TerceroRepository extends JpaRepository<Tercero, Integer> {
    Optional<Tercero> findByTipoDocumentoAndNumeroDocumento(String tipoDocumento, String numeroDocumento);

    @Query("select t from Tercero t where (:activo is null or t.activo = :activo) "
            + "and (:clase = '' or t.clase = :clase) "
            + "and (:q = '' or lower(t.nombre) like concat('%', :q, '%') or t.numeroDocumento like concat('%', :q, '%')) "
            + "order by t.nombre asc, t.id asc")
    Page<Tercero> buscar(@Param("q") String q, @Param("clase") String clase, @Param("activo") Boolean activo,
                         Pageable pageable);
}
