package cl.duoc.dsy1107.kadmin.dto;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;

public record OffsetParticion(
        @NotBlank String topic,
        @Min(0) int partition,
        @Min(0) long offset) {
}
