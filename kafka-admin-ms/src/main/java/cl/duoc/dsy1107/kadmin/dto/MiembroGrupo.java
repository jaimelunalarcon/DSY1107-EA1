package cl.duoc.dsy1107.kadmin.dto;

import java.util.List;

public record MiembroGrupo(
        String memberId,
        String clientId,
        String host,
        List<String> assignment) {
}
