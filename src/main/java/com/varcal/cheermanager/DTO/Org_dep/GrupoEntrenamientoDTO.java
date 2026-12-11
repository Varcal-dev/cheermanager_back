package com.varcal.cheermanager.DTO.Org_dep;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import lombok.AllArgsConstructor;
import lombok.Data;

@Data
@AllArgsConstructor
public class GrupoEntrenamientoDTO {
    @NotBlank(message = "El nombre del grupo es obligatorio")
    @Size(max = 255, message = "El nombre no puede superar 255 caracteres")
    private String nombre;
    @NotNull(message = "El tipo de grupo es obligatorio")
    private Integer tipoGrupoId;
    @NotNull(message = "La categoría de nivel es obligatoria")
    private Integer categoriaNivelId;
    // Obligatorio al CREAR (lo exige el controlador); al editar, si no llega se conserva el actual.
    @Min(value = 1, message = "El cupo máximo debe ser al menos 1")
    @Max(value = 500, message = "El cupo máximo no puede superar 500")
    private Integer cupoMaximo;

    // Getters y setters
}