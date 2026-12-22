package com.varcal.cheermanager;

import java.util.TimeZone;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

@SpringBootApplication
@org.springframework.scheduling.annotation.EnableScheduling

public class CheermanagerApplication {

	/** Zona del club. Se puede cambiar con la variable de entorno APP_ZONA_HORARIA (por defecto, Colombia). */
	static final String ZONA_POR_DEFECTO = "America/Bogota";

	public static void main(String[] args) {
		fijarZonaHoraria(System.getenv("APP_ZONA_HORARIA"));
		SpringApplication.run(CheermanagerApplication.class, args);
	}

	/**
	 * Fija la zona horaria de la JVM antes de arrancar. Todo el sistema usa LocalDate.now(), YearMonth.now() y
	 * LocalDateTime.now() (facturacion mensual, mora, periodos contables, cierres de caja...): con la JVM en UTC,
	 * entre las 7 pm y la medianoche de Colombia "hoy" seria manana y el "mes actual" podria ser el siguiente.
	 * Antes dependia de -Duser.timezone en el Dockerfile; asi tambien vale con otro arranque o con JAVA_OPTS sobreescrito.
	 */
	static void fijarZonaHoraria(String zona) {
		String id = (zona == null || zona.isBlank()) ? ZONA_POR_DEFECTO : zona.trim();
		TimeZone tz = TimeZone.getTimeZone(id);
		// getTimeZone devuelve GMT si el id no existe: mejor caer en la zona del club que en UTC sin avisar.
		if ("GMT".equals(tz.getID()) && !"GMT".equalsIgnoreCase(id)) {
			tz = TimeZone.getTimeZone(ZONA_POR_DEFECTO);
		}
		TimeZone.setDefault(tz);
	}

}
