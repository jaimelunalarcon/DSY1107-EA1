package cl.duoc.dsy1107.kadmin.api;

import cl.duoc.dsy1107.kadmin.dto.GrupoDetalle;
import cl.duoc.dsy1107.kadmin.dto.GrupoResumen;
import cl.duoc.dsy1107.kadmin.dto.ResetOffsetsRequest;
import cl.duoc.dsy1107.kadmin.servicio.GrupoAdminService;

import jakarta.validation.Valid;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/grupos")
public class GrupoAdminController {

    private final GrupoAdminService servicio;

    public GrupoAdminController(GrupoAdminService servicio) {
        this.servicio = servicio;
    }

    @GetMapping
    public List<GrupoResumen> listar() {
        return servicio.listar();
    }

    @GetMapping("/{id}")
    public GrupoDetalle obtener(@PathVariable("id") String groupId) {
        return servicio.obtener(groupId);
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void eliminar(@PathVariable("id") String groupId) {
        servicio.eliminar(groupId);
    }

    /**
     * Reset de offsets vía {@code alterConsumerGroupOffsets}.
     * El grupo no debe tener miembros activos.
     */
    @PostMapping("/{id}/offsets/reset")
    public Map<String, Long> resetOffsets(
            @PathVariable("id") String groupId,
            @Valid @RequestBody ResetOffsetsRequest req) {
        return servicio.resetOffsets(groupId, req);
    }
}
