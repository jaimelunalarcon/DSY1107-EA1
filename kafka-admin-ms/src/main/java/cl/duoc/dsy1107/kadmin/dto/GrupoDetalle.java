package cl.duoc.dsy1107.kadmin.dto;

import java.util.List;

public record GrupoDetalle(
        String groupId,
        String state,
        String partitionAssignor,
        List<MiembroGrupo> miembros,
        List<OffsetLagVista> offsets,
        long lagTotal) {
}
