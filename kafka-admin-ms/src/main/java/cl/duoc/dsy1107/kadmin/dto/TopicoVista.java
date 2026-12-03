package cl.duoc.dsy1107.kadmin.dto;

import java.util.Map;

public record TopicoVista(
        String nombre,
        int particiones,
        short replicas,
        Map<String, String> configs) {
}
