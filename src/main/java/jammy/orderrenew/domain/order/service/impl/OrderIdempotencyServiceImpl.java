package jammy.orderrenew.domain.order.service.impl;

import jammy.orderrenew.domain.order.model.dto.response.OrderRes;
import jammy.orderrenew.domain.order.service.OrderIdempotencyService;
import jammy.orderrenew.global.exception.BusinessException;
import jammy.orderrenew.global.exception.ErrorCode;
import lombok.RequiredArgsConstructor;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;
import tools.jackson.databind.ObjectMapper;

import java.time.Duration;
import java.util.Optional;

/*
 * Redis 기반 멱등키 처리
 * Key   : idempotency:order:{userIdx}:{멱등키}
 * Value : "PROCESSING"(처리 중) → 주문 성공 시 응답(OrderRes) JSON으로 덮어씀
 */
@Service
@RequiredArgsConstructor
public class OrderIdempotencyServiceImpl implements OrderIdempotencyService {

    private final StringRedisTemplate redisTemplate;
    private final ObjectMapper objectMapper;

    private static final String KEY_PREFIX = "idempotency:order:";
    private static final String PROCESSING = "PROCESSING";

    private static final Duration PROCESSING_TTL = Duration.ofSeconds(30);  // 처리 중 표시 유지 시간
    private static final Duration COMPLETED_TTL = Duration.ofHours(24);  // 완료 응답 보관 시간

    /*
     * 멱등키 선점 (주문 생성 전 호출)
     * @return empty: 처음 온 요청 → 주문 진행
     *         값 있음: 이미 완료된 요청 → 저장된 응답 재반환 (주문 생성 X)
     * @throws ORDER_REQUEST_IN_PROGRESS: 같은 키 요청이 아직 처리 중 (409)
     */
    @Override
    public Optional<OrderRes> start(Long userIdx, String idempotencyKey) {

        String redisKey = createKey(userIdx, idempotencyKey);

        // 키가 없을 때만 저장 (원자적) → 동시에 와도 하나만 true
        Boolean acquired = redisTemplate.opsForValue()
                .setIfAbsent(redisKey, PROCESSING, PROCESSING_TTL);

        // 처음 온 요청 -> 주문 진행
        if (Boolean.TRUE.equals(acquired)) {
            return Optional.empty();
        }

        // 이미 키가 있음 -> 현재 값으로 상태 판단
        String saved = redisTemplate.opsForValue().get(redisKey);

        // 처리 중 (null: 조회 직전 실패로 삭제됐거나 만료됨) -> 409, 재시도 유도
        if (saved == null || PROCESSING.equals(saved)) {
            throw new BusinessException(ErrorCode.ORDER_REQUEST_IN_PROGRESS);
        }

        // 완료된 요청 -> complete()가 저장한 JSON을 OrderRes로 복원해서 반환
        return Optional.of(objectMapper.readValue(saved, OrderRes.class));
    }

    /*
     * 주문 성공 -> 값을 응답 JSON으로 덮어씀 (PROCESSING 대체, TTL 24시간)
     * 이후 같은 키 요청은 start()에서 이 응답을 그대로 받음
     */
    @Override
    public void complete(Long userIdx, String idempotencyKey, OrderRes response) {
        String json = objectMapper.writeValueAsString(response);
        redisTemplate.opsForValue().set(createKey(userIdx, idempotencyKey), json, COMPLETED_TTL);
    }

    /*
     * 주문 실패 -> 키 삭제
     * 삭제하지 않으면 PROCESSING TTL(30초) 동안 같은 키 재시도가 계속 409
     */
    @Override
    public void release(Long userIdx, String idempotencyKey) {
        redisTemplate.delete(createKey(userIdx, idempotencyKey));
    }

    // 사용자별로 키를 분리 (다른 사용자가 같은 키를 보내도 충돌 방지)
    private String createKey(Long userIdx, String idempotencyKey) {
        return KEY_PREFIX + userIdx + ":" + idempotencyKey;
    }
}