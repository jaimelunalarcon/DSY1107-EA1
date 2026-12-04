package cl.duoc.dsy1107.kadmin.servicio;

import cl.duoc.dsy1107.kadmin.dto.CrearTopicoRequest;
import cl.duoc.dsy1107.kadmin.dto.ExpandirParticionesRequest;
import cl.duoc.dsy1107.kadmin.dto.TopicoVista;
import cl.duoc.dsy1107.kadmin.error.RecursoNoEncontradoException;

import org.apache.kafka.clients.admin.AdminClient;
import org.apache.kafka.clients.admin.Config;
import org.apache.kafka.clients.admin.ConfigEntry;
import org.apache.kafka.clients.admin.NewPartitions;
import org.apache.kafka.clients.admin.NewTopic;
import org.apache.kafka.clients.admin.TopicDescription;
import org.apache.kafka.common.KafkaFuture;
import org.apache.kafka.common.config.ConfigResource;
import org.apache.kafka.common.config.TopicConfig;
import org.apache.kafka.common.errors.UnknownTopicOrPartitionException;
import org.springframework.kafka.core.KafkaAdmin;
import org.springframework.stereotype.Service;

import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutionException;
import java.util.stream.Collectors;

@Service
public class TopicoAdminService {

    private final KafkaAdmin kafkaAdmin;

    public TopicoAdminService(KafkaAdmin kafkaAdmin) {
        this.kafkaAdmin = kafkaAdmin;
    }

    public List<TopicoVista> listar() {
        try (AdminClient client = AdminClient.create(kafkaAdmin.getConfigurationProperties())) {
            Set<String> nombres = client.listTopics().names().get().stream()
                    .filter(n -> !n.startsWith("__"))
                    .collect(Collectors.toSet());
            if (nombres.isEmpty()) {
                return List.of();
            }
            return construirVistas(client, nombres);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrumpido al listar tópicos", e);
        } catch (ExecutionException e) {
            throw new IllegalStateException("Error al listar tópicos: " + causa(e), e);
        }
    }

    public TopicoVista obtener(String nombre) {
        try (AdminClient client = AdminClient.create(kafkaAdmin.getConfigurationProperties())) {
            exigirExiste(client, nombre);
            return construirVistas(client, Set.of(nombre)).getFirst();
        } catch (RecursoNoEncontradoException e) {
            throw e;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrumpido al obtener tópico", e);
        } catch (ExecutionException e) {
            if (esTopicDesconocido(e)) {
                throw new RecursoNoEncontradoException("Tópico no encontrado: " + nombre);
            }
            throw new IllegalStateException("Error al obtener tópico: " + causa(e), e);
        }
    }

    public TopicoVista crear(CrearTopicoRequest req) {
        Map<String, String> configs = new HashMap<>();
        if (req.retentionMs() != null) {
            configs.put(TopicConfig.RETENTION_MS_CONFIG, String.valueOf(req.retentionMs()));
        }
        NewTopic topic = new NewTopic(req.nombre(), req.particiones(), req.replicas());
        if (!configs.isEmpty()) {
            topic.configs(configs);
        }
        try (AdminClient client = AdminClient.create(kafkaAdmin.getConfigurationProperties())) {
            client.createTopics(List.of(topic)).all().get();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrumpido al crear tópico", e);
        } catch (ExecutionException e) {
            throw new IllegalStateException("No se pudo crear tópico: " + causa(e), e);
        }
        return obtener(req.nombre());
    }

    public void eliminar(String nombre) {
        try (AdminClient client = AdminClient.create(kafkaAdmin.getConfigurationProperties())) {
            exigirExiste(client, nombre);
            client.deleteTopics(List.of(nombre)).all().get();
        } catch (RecursoNoEncontradoException e) {
            throw e;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrumpido al eliminar tópico", e);
        } catch (ExecutionException e) {
            if (esTopicDesconocido(e)) {
                throw new RecursoNoEncontradoException("Tópico no encontrado: " + nombre);
            }
            throw new IllegalStateException("No se pudo eliminar tópico: " + causa(e), e);
        }
    }

    public Map<String, String> actualizarConfig(String nombre, Map<String, String> cambios) {
        ConfigResource resource = new ConfigResource(ConfigResource.Type.TOPIC, nombre);
        Collection<org.apache.kafka.clients.admin.AlterConfigOp> ops = cambios.entrySet().stream()
                .map(e -> new org.apache.kafka.clients.admin.AlterConfigOp(
                        new ConfigEntry(e.getKey(), e.getValue()),
                        org.apache.kafka.clients.admin.AlterConfigOp.OpType.SET))
                .toList();
        try (AdminClient client = AdminClient.create(kafkaAdmin.getConfigurationProperties())) {
            exigirExiste(client, nombre);
            client.incrementalAlterConfigs(Map.of(resource, ops)).all().get();
            Config cfg = client.describeConfigs(List.of(resource)).all().get().get(resource);
            Map<String, String> out = new HashMap<>();
            for (ConfigEntry e : cfg.entries()) {
                if (!e.isDefault()) {
                    out.put(e.name(), e.value());
                }
            }
            return out;
        } catch (RecursoNoEncontradoException e) {
            throw e;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrumpido al actualizar config", e);
        } catch (ExecutionException e) {
            if (esTopicDesconocido(e)) {
                throw new RecursoNoEncontradoException("Tópico no encontrado: " + nombre);
            }
            throw new IllegalStateException("No se pudo actualizar config: " + causa(e), e);
        }
    }

    /** createPartitions: aumenta el total de particiones (no se pueden reducir). */
    public TopicoVista expandirParticiones(String nombre, ExpandirParticionesRequest req) {
        try (AdminClient client = AdminClient.create(kafkaAdmin.getConfigurationProperties())) {
            TopicDescription actual = describirO404(client, nombre);
            int actuales = actual.partitions().size();
            if (req.totalCount() <= actuales) {
                throw new IllegalArgumentException(
                        "totalCount (" + req.totalCount() + ") debe ser mayor que las particiones actuales ("
                                + actuales + ")");
            }
            client.createPartitions(Map.of(nombre, NewPartitions.increaseTo(req.totalCount()))).all().get();
            return construirVistas(client, Set.of(nombre)).getFirst();
        } catch (RecursoNoEncontradoException | IllegalArgumentException e) {
            throw e;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrumpido al expandir particiones", e);
        } catch (ExecutionException e) {
            if (esTopicDesconocido(e)) {
                throw new RecursoNoEncontradoException("Tópico no encontrado: " + nombre);
            }
            throw new IllegalStateException("No se pudo expandir particiones: " + causa(e), e);
        }
    }

    private void exigirExiste(AdminClient client, String nombre)
            throws InterruptedException, ExecutionException {
        describirO404(client, nombre);
    }

    private TopicDescription describirO404(AdminClient client, String nombre)
            throws InterruptedException, ExecutionException {
        try {
            KafkaFuture<TopicDescription> future =
                    client.describeTopics(List.of(nombre)).topicNameValues().get(nombre);
            if (future == null) {
                throw new RecursoNoEncontradoException("Tópico no encontrado: " + nombre);
            }
            return future.get();
        } catch (ExecutionException e) {
            if (esTopicDesconocido(e)) {
                throw new RecursoNoEncontradoException("Tópico no encontrado: " + nombre);
            }
            throw e;
        }
    }

    private List<TopicoVista> construirVistas(AdminClient client, Set<String> nombres)
            throws InterruptedException, ExecutionException {
        Map<String, TopicDescription> desc = client.describeTopics(nombres).allTopicNames().get();
        Map<ConfigResource, Config> configs = client.describeConfigs(
                nombres.stream().map(n -> new ConfigResource(ConfigResource.Type.TOPIC, n)).toList()
        ).all().get();

        return nombres.stream().sorted().map(n -> {
            TopicDescription d = desc.get(n);
            short replicas = d.partitions().isEmpty()
                    ? 0
                    : (short) d.partitions().getFirst().replicas().size();
            Config cfg = configs.get(new ConfigResource(ConfigResource.Type.TOPIC, n));
            Map<String, String> interes = new HashMap<>();
            if (cfg != null) {
                for (ConfigEntry e : cfg.entries()) {
                    if (e.name().equals(TopicConfig.RETENTION_MS_CONFIG)
                            || e.name().equals(TopicConfig.CLEANUP_POLICY_CONFIG)
                            || e.name().equals(TopicConfig.SEGMENT_BYTES_CONFIG)
                            || e.name().equals(TopicConfig.MIN_IN_SYNC_REPLICAS_CONFIG)
                            || e.name().equals(TopicConfig.SEGMENT_MS_CONFIG)
                            || e.name().equals(TopicConfig.MIN_CLEANABLE_DIRTY_RATIO_CONFIG)) {
                        interes.put(e.name(), e.value());
                    }
                }
            }
            return new TopicoVista(n, d.partitions().size(), replicas, interes);
        }).toList();
    }

    private static boolean esTopicDesconocido(ExecutionException e) {
        Throwable c = e.getCause();
        return c instanceof UnknownTopicOrPartitionException
                || (c != null && c.getMessage() != null
                && c.getMessage().toLowerCase().contains("unknown topic"));
    }

    private static String causa(ExecutionException e) {
        return e.getCause() != null ? e.getCause().getMessage() : e.getMessage();
    }
}
