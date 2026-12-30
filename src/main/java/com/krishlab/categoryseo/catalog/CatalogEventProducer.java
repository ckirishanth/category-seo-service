package com.krishlab.categoryseo.catalog;

import com.krishlab.categoryseo.config.CorrelationIdFilter;
import com.krishlab.categoryseo.config.KafkaTopicProperties;
import com.krishlab.categoryseo.config.SeoMetrics;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.slf4j.MDC;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.support.SendResult;
import org.springframework.stereotype.Service;

@Slf4j
@RequiredArgsConstructor
@Service
public class CatalogEventProducer {

  private final KafkaTemplate<String, ProductUpdatedEvent> kafkaTemplate;
  private final KafkaTopicProperties topicProperties;
  private final SeoMetrics seoMetrics;

  public CompletableFuture<SendResult<String, ProductUpdatedEvent>> publish(
      ProductUpdatedEvent event, String correlationId) {

    final String resolvedCorrelationId = CorrelationIdFilter.resolveOrGenerate(correlationId);
    final String locale = event.locale();

    ProducerRecord<String, ProductUpdatedEvent> record =
        new ProducerRecord<>(topicProperties.catalogTopic(), null, event.productId(), event);
    record
        .headers()
        .add(
            CorrelationIdFilter.HEADER_NAME,
            resolvedCorrelationId.getBytes(StandardCharsets.UTF_8));

    return kafkaTemplate
        .send(record)
        .whenComplete((result, ex) -> {
          String previousCid = MDC.get(CorrelationIdFilter.MDC_KEY);
          MDC.put(CorrelationIdFilter.MDC_KEY, resolvedCorrelationId);
          try {
            if (ex != null) {
              seoMetrics.recordEventPublished(locale, "failure");
              log.error(
                  "Failed to publish eventId={} productId={}",
                  event.eventId(),
                  event.productId(),
                  ex);
              return;
            }

            seoMetrics.recordEventPublished(locale, "success");
            log.debug(
                "Published eventId={} productId={} partition={} offset={}",
                event.eventId(),
                event.productId(),
                result.getRecordMetadata().partition(),
                result.getRecordMetadata().offset());
          } finally {
            if (previousCid != null) {
              MDC.put(CorrelationIdFilter.MDC_KEY, previousCid);
            } else {
              MDC.remove(CorrelationIdFilter.MDC_KEY);
            }
          }
        })
        .exceptionally(ex -> {
          throw new CompletionException(
              new CatalogEventPublishException("Could not publish catalog event", ex));
        });
  }
}
