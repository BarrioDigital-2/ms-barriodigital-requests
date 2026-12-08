package cl.duoc.ms_barriodigital_requests.messaging;

import cl.duoc.ms_barriodigital_requests.dto.SolicitudKafkaEvent;
import lombok.extern.slf4j.Slf4j;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;

@Slf4j
@Component
public class SolicitudKafkaPublisher {

    private final KafkaTemplate<String, SolicitudKafkaEvent> kafkaTemplate;
    private final String topic;

    public SolicitudKafkaPublisher(KafkaTemplate<String, SolicitudKafkaEvent> kafkaTemplate,
                                   @Value("${requests.kafka.topic}") String topic) {
        this.kafkaTemplate = kafkaTemplate;
        this.topic = topic;
    }

    public void publicar(SolicitudKafkaEvent evento) {
        // Key = id de la solicitud: todos los eventos de un mismo trámite van a la misma partición
        // y se leen en orden (CREADA → ADMITIDO → RESUELTO)
        String key = String.valueOf(evento.getId());
        ProducerRecord<String, SolicitudKafkaEvent> record = new ProducerRecord<>(topic, key, evento);

        // Metadatos también como headers de Kafka (se ven en Kafka UI → Headers)
        agregarHeader(record, "eventId", evento.getEventId());
        agregarHeader(record, "eventType", evento.getEventType());
        agregarHeader(record, "correlationId", evento.getCorrelationId());
        agregarHeader(record, "source", evento.getSource());

        kafkaTemplate.send(record);
        log.info("📤 [Kafka] Evento publicado en {}: eventType={}, id={}, eventId={}, correlationId={}",
                topic, evento.getEventType(), evento.getId(), evento.getEventId(), evento.getCorrelationId());
    }

    private void agregarHeader(ProducerRecord<String, SolicitudKafkaEvent> record, String nombre, String valor) {
        if (valor != null) {
            record.headers().add(nombre, valor.getBytes(StandardCharsets.UTF_8));
        }
    }
}
