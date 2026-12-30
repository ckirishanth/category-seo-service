package com.krishlab.categoryseo.config;

import java.util.Map;
import org.apache.kafka.common.header.Headers;
import org.apache.kafka.common.serialization.Serializer;
import org.springframework.kafka.support.serializer.JacksonJsonSerializer;

/**
 * Serializes domain events as JSON while passing raw {@code byte[]} payloads (such as
 * deserialization poison pills forwarded by {@code DeadLetterPublishingRecoverer}) through
 * unchanged without adding a {@code __TypeId__: [B} header.
 */
public class DltAwareValueSerializer implements Serializer<Object> {

  private final JacksonJsonSerializer<Object> delegate = new JacksonJsonSerializer<>();

  @Override
  public void configure(Map<String, ?> configs, boolean isKey) {
    delegate.configure(configs, isKey);
  }

  @Override
  public byte[] serialize(String topic, Object data) {
    if (data instanceof byte[] rawBytes) {
      return rawBytes;
    }
    return delegate.serialize(topic, data);
  }

  @Override
  public byte[] serialize(String topic, Headers headers, Object data) {
    if (data instanceof byte[] rawBytes) {
      return rawBytes;
    }
    return delegate.serialize(topic, headers, data);
  }

  @Override
  public void close() {
    delegate.close();
  }
}
