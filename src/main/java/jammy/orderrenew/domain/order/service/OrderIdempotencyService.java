package jammy.orderrenew.domain.order.service;

import jammy.orderrenew.domain.order.model.dto.response.OrderRes;

import java.util.Optional;

/*
 * 주문 생성 멱등성 처리 (같은 Idempotency-Key 요청의 중복 주문 방지)
 * 흐름: start() → 주문 생성 → 성공 시 complete() / 실패 시 release()
 * 주문 트랜잭션 커밋 이후에 기록해야 하므로 트랜잭션 밖(Controller)에서 호출
 */
public interface OrderIdempotencyService {

    Optional<OrderRes> start(Long userIdx, String idempotencyKey);
    void complete(Long userIdx, String idempotencyKey, OrderRes response);
    void release(Long userIdx, String idempotencyKey);
}
