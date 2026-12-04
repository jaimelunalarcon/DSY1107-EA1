package cl.duoc.dsy1107.kadmin.api;

import cl.duoc.dsy1107.kadmin.dto.CrearTopicoRequest;
import cl.duoc.dsy1107.kadmin.dto.ExpandirParticionesRequest;
import cl.duoc.dsy1107.kadmin.dto.TopicoVista;
import cl.duoc.dsy1107.kadmin.servicio.TopicoAdminService;

import jakarta.validation.Valid;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/topicos")
public class TopicoAdminController {

    private final TopicoAdminService servicio;

    public TopicoAdminController(TopicoAdminService servicio) {
        this.servicio = servicio;
    }

    @GetMapping
    public List<TopicoVista> listar() {
        return servicio.listar();
    }

    @GetMapping("/{nombre}")
    public TopicoVista obtener(@PathVariable String nombre) {
        return servicio.obtener(nombre);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public TopicoVista crear(@Valid @RequestBody CrearTopicoRequest req) {
        return servicio.crear(req);
    }

    @PostMapping("/{nombre}/particiones")
    public TopicoVista expandirParticiones(
            @PathVariable String nombre,
            @Valid @RequestBody ExpandirParticionesRequest req) {
        return servicio.expandirParticiones(nombre, req);
    }

    @DeleteMapping("/{nombre}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void eliminar(@PathVariable String nombre) {
        servicio.eliminar(nombre);
    }

    @PutMapping("/{nombre}/config")
    public Map<String, String> config(
            @PathVariable String nombre,
            @RequestBody Map<String, String> cambios) {
        return servicio.actualizarConfig(nombre, cambios);
    }
}
