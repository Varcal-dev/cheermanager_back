package com.varcal.cheermanager.repository.Clubes;

import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;

import com.varcal.cheermanager.Models.Clubes.Interesado;

public interface InteresadoRepository extends JpaRepository<Interesado, Integer> {
    List<Interesado> findAllByOrderByFechaCreacionDescIdDesc();
    boolean existsByContactoCorreoIgnoreCaseAndDeportistaNombreIgnoreCase(String correo, String deportista);

    /** Repetido solo si el caso anterior sigue abierto: uno cerrado (inscrito o descartado) permite volver a escribir. */
    boolean existsByContactoCorreoIgnoreCaseAndDeportistaNombreIgnoreCaseAndEstadoNotIn(String correo, String deportista,
            java.util.Collection<com.varcal.cheermanager.Models.Clubes.Interesado.Estado> cerrados);
}
