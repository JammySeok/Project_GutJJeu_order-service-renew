package jammy.orderrenew.domain.order.service.impl;

import jammy.orderrenew.domain.order.service.KafkaService;
import lombok.RequiredArgsConstructor;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Service;

import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

@Service
@RequiredArgsConstructor
public class KafkaServiceImpl implements KafkaService {

    private final KafkaTemplate<String, Object> kafkaTemplate;

    private static final long SEND_TIMEOUT_SECONDS = 5;

    @Override
    public void send(String topic, String key, Object message) {
        try {
            kafkaTemplate.send(topic, key, message).get(SEND_TIMEOUT_SECONDS, TimeUnit.SECONDS);

        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Kafka 발행 중단. topic=" + topic, e);

        } catch (ExecutionException | TimeoutException e) {
            throw new IllegalStateException("Kafka 발행 실패. topic=" + topic, e);

        }
    }
}
