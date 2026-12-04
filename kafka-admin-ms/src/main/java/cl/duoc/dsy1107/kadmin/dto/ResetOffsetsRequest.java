package cl.duoc.dsy1107.kadmin.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;

import java.util.List;

public record ResetOffsetsRequest(
        @NotEmpty @Valid List<OffsetParticion> offsets) {
}
