package cl.duoc.dsy1107.fx.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

import java.time.Instant;
import java.time.LocalDate;

/** Evento de cotización publicado en Kafka (USD/CLP o EUR/CLP). */
public record CotizacionMensaje(
        @NotNull MonedaFx moneda,
        @Positive double tasaClp,
        @NotNull LocalDate fecha,
        @NotBlank String fuente,
        @NotNull Instant publicadoEn) {
}
