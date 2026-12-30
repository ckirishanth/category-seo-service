package com.krishlab.categoryseo.config;

import java.nio.charset.StandardCharsets;
import java.util.Map;
import lombok.extern.slf4j.Slf4j;
import org.apache.kafka.common.header.Headers;
import org.apache.kafka.common.serialization.Deserializer;
import org.springframework.kafka.support.serializer.ErrorHandlingDeserializer;
import org.springframework.kafka.support.serializer.JacksonJsonDeserializer;

/**
 * Delegates normal and retry topics to {@link ErrorHandlingDeserializer} wrapping {@link
 * JacksonJsonDeserializer}. For {@code .dlt} topics, attempts JSON deserialization and falls back
 * to raw UTF-8 text so poison pills reach {@code @DltHandler} cleanly.
 */
@Slf4j
public class DltSafeValueDeserializer implements Deserializer<Object> {

  private final ErrorHandlingDeserializer<Object> standardDelegate =
      new ErrorHandlingDeserializer<>();
  private final JacksonJsonDeserializer<Object> dltJsonDelegate = new JacksonJsonDeserializer<>();

  @Override
  public void configure(Map<String, ?> configs, boolean isKey) {
    standardDelegate.configure(configs, isKey);
    dltJsonDelegate.configure(configs, isKey);
  }

  @Override
  public Object deserialize(String topic, byte[] data) {
    return deserialize(topic, null, data);
  }

  @Override
  public Object deserialize(String topic, Headers headers, byte[] data) {
    if (data == null) {
      return null;
    }
    if (topic != null && topic.endsWith(".dlt")) {
      try {
        return headers != null
            ? dltJsonDelegate.deserialize(topic, headers, data)
            : dltJsonDelegate.deserialize(topic, data);
      } catch (Exception ex) {
        log.warn(
            "Could not deserialize DLT message from topic={}. Falling back to raw UTF-8 payload",
            topic,
            ex);
        return new String(data, StandardCharsets.UTF_8);
      }
    }
    return headers != null
        ? standardDelegate.deserialize(topic, headers, data)
        : standardDelegate.deserialize(topic, data);
  }

  @Override
  public void close() {
    standardDelegate.close();
    dltJsonDelegate.close();
  }
}
