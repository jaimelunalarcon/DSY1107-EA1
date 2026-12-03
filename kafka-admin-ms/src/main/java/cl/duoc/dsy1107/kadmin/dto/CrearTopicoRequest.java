package cl.duoc.dsy1107.kadmin.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;

public record CrearTopicoRequest(
        @NotBlank
        @Pattern(regexp = "[a-zA-Z0-9._-]+", message = "nombre de tópico inválido")
        String nombre,
        @Min(1) @Max(64) int particiones,
        @Min(1) @Max(10) short replicas,
        Long retentionMs) {
}
