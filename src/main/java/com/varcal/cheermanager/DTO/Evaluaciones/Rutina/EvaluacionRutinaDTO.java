package com.varcal.cheermanager.DTO.Evaluaciones.Rutina;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

import lombok.Data;

@Data
public class EvaluacionRutinaDTO {
    @NotNull(message = "Indica el grupo")
    private Integer grupoId;
    @NotNull(message = "Indica el nivel de competencia")
    private Integer nivelId;
    @NotNull(message = "Indica la fecha")
    private LocalDate fecha;
    @Size(max = 200, message = "El evento admite maximo 200 caracteres")
    private String evento;
    @NotNull(message = "Indica la cantidad de atletas")
    @Min(value = 1, message = "La cantidad de atletas debe ser al menos 1")
    private Integer cantidadAtletas;
    @Size(max = 1000, message = "Las observaciones admiten maximo 1000 caracteres")
    private String observaciones;
    @NotNull(message = "Indica los registros de la rubrica")
    private List<RegistroSubCriterioDTO> registros;
    // Caidas, seguridad y tiempo: se restan sobre 100 al cerrar (no aplica a niveles con banda).
    @Valid
    private List<DeduccionRutinaDTO> deducciones;

    @Data
    public static class DeduccionRutinaDTO {
        // CAIDA | SEGURIDAD | TIEMPO | OTRA
        @NotNull(message = "Indica el tipo de deduccion")
        private String tipo;
        @Size(max = 200, message = "La descripcion admite maximo 200 caracteres")
        private String descripcion;
        @NotNull(message = "Indica la cantidad de la deduccion")
        @Min(value = 1, message = "La cantidad de la deduccion debe ser al menos 1")
        @Max(value = 50, message = "La cantidad de la deduccion es demasiado alta")
        private Integer cantidad;
        // Puntos que resta cada vez (positivo), sobre la escala de 100.
        @NotNull(message = "Indica los puntos de la deduccion")
        @DecimalMin(value = "0.01", message = "Los puntos de la deduccion deben ser mayores a 0")
        @DecimalMax(value = "100", message = "Los puntos de la deduccion no pueden superar 100")
        private BigDecimal puntosUnitarios;
    }

    @Data
    public static class RegistroSubCriterioDTO {
        private Integer subCriterioId;

        // Para tipos ESCALON_*
        private Integer habilidadesDiferentes;
        // De las habilidades diferentes, cuantas se hicieron sincronizadas/en canon.
        private Integer habilidadesSincronizadas;
        private String grupoMinimoAlcanzado; // MAYORIA | GRAN_PARTE | MAXIMO

        // Para tipo RANGO_DIRECTO_JUEZ
        private BigDecimal puntajeFinalManual;

        // Para RANGO_DIRECTO_JUEZ con varios jueces (Creatividad y Showmanship: promedio de los
        // jueces de Construccion, Gimnasia y General). Si viene con valores, se promedia y se
        // ignora puntajeFinalManual.
        private List<BigDecimal> puntajesJueces;

        // Para tipo VALOR_INICIAL_MENOS_DRIVERS
        private List<DeduccionDriverDTO> deducciones;

        // Para Construcciones: Grado de Dificultad + Participación Máxima
        private List<DriverConstruccionDTO> driversConstruccion;
    }

    @Data
    public static class DeduccionDriverDTO {
        private String nombreDriver;
        private Integer nivelDeduccion; // 0,1,2,3
    }

    @Data
    public static class DriverConstruccionDTO {
        private Integer driverId;
        private Integer numeroHabilidad; // para Grado de Dificultad
        private Boolean esNivelAlto;     // para Grado de Dificultad
        private Integer escalonSeleccionadoId; // para Participación Máxima
    }
}
