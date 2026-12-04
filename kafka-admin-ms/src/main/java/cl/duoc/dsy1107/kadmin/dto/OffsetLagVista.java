package cl.duoc.dsy1107.kadmin.dto;

public record OffsetLagVista(
        String topic,
        int partition,
        long committedOffset,
        long endOffset,
        long lag) {
}
