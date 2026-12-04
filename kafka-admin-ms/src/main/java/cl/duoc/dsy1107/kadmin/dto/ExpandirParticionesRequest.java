package cl.duoc.dsy1107.kadmin.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;

/** Total de particiones deseado (debe ser mayor al actual). */
public record ExpandirParticionesRequest(
        @Min(2) @Max(64) int totalCount) {
}
