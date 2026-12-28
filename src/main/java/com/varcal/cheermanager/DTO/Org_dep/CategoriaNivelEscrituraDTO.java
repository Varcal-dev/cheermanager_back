package com.varcal.cheermanager.DTO.Org_dep;

import jakarta.validation.constraints.*;
import lombok.Data;

/** Alta y edicion de una categoria de nivel (nivel + division + rangos de año de nacimiento y de cantidad). */
@Data
public class CategoriaNivelEscrituraDTO {
    @NotBlank(message = "El nombre de la categoría es obligatorio")
    @Size(max = 255, message = "El nombre de la categoría no puede superar 255 caracteres")
    private String nombre;
    @NotNull(message = "Indica el nivel")
    private Integer nivelId;
    @NotNull(message = "Indica la división")
    private Integer divisionId;
    @Min(value = 1900, message = "El año de nacimiento mínimo no es válido")
    @Max(value = 2100, message = "El año de nacimiento mínimo no es válido")
    private Integer añoNacimientoMin;
    @Min(value = 1900, message = "El año de nacimiento máximo no es válido")
    @Max(value = 2100, message = "El año de nacimiento máximo no es válido")
    private Integer añoNacimientoMax;
    @Min(value = 1, message = "La cantidad mínima debe ser al menos 1")
    private Integer cantidadMin;
    @Min(value = 1, message = "La cantidad máxima debe ser al menos 1")
    private Integer cantidadMax;
    /** false = categoria inactiva (no se ofrece para grupos nuevos). Por defecto activa. */
    private Boolean activa;
}
