package jammy.orderrenew.domain.order.scheduler;

import jammy.orderrenew.domain.order.model.dto.event.StockUpdateMsg;
import jammy.orderrenew.domain.common.model.entity.OutboxEventEntity;
import jammy.orderrenew.domain.common.model.enums.OutboxStatus;
import jammy.orderrenew.domain.common.repository.OutboxEventRepository;
import jammy.orderrenew.domain.order.service.KafkaService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

import java.util.List;

@Slf4j
@Component
@RequiredArgsConstructor
public class OutboxScheduler {

    private final OutboxEventRepository outboxEventRepository;
    private final KafkaService kafkaService;
    private final ObjectMapper objectMapper;

    @Scheduled(fixedDelay = 1000)
    public void publish() {

        List<OutboxEventEntity> events = outboxEventRepository.findTop100ByStatusOrderByIdAsc(OutboxStatus.PENDING);

        for (OutboxEventEntity event : events) {
            try {
                // payload(JSON)를 객체로 (JsonSerializer가 문자열을 한 번 더 감싸지 않도록)
                StockUpdateMsg msg = objectMapper.readValue(event.getPayload(), StockUpdateMsg.class);
                kafkaService.send(event.getTopic(), event.getMsgKey(), msg);

            } catch (Exception e) {
                // 순서 유지를 위해 이후 이벤트는 보내지 않고 다음 주기에 다시 시도
                log.warn("Outbox 이벤트 발행 실패. 다음 주기에 재시도. msgCode={}", event.getMsgCode(), e);
                return;
            }

            event.markSent();
            outboxEventRepository.save(event);
        }
    }
}
