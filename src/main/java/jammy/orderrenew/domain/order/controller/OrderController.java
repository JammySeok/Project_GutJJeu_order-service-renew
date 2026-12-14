package jammy.orderrenew.domain.order.controller;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jammy.orderrenew.domain.common.model.dto.BaseResponse;
import jammy.orderrenew.domain.order.model.dto.request.OrderReq;
import jammy.orderrenew.domain.order.model.dto.response.OrderRes;
import jammy.orderrenew.domain.order.service.OrderIdempotencyService;
import jammy.orderrenew.domain.order.service.OrderService;
import jammy.orderrenew.global.exception.BusinessException;
import jammy.orderrenew.global.exception.ErrorCode;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.Optional;
import java.util.UUID;

@Slf4j
@RestController
@RequiredArgsConstructor
@RequestMapping("/orders")
public class OrderController {

    private final OrderService orderService;
    private final OrderIdempotencyService orderIdempotencyService;

    /*
     * 주문 요청 (POST)
     * @param request: 주문 요청 정보
     */
    @PostMapping
    public ResponseEntity<BaseResponse<OrderRes>> createOrder (
            HttpServletRequest servletRequest,
            @Valid @RequestBody OrderReq request
    ) {

        // 해더의 Key가 "X-USERS-IDX"인 Value 가져오기
//        String headerValue = servletRequest.getHeader("X-USERS-IDX");
//        Long userIdx = (headerValue != null) ? Long.parseLong(headerValue) : null;

        // 테스트용 유저
        Long userIdx = 1L;

        // 멱등키 가져오기
        String idempotencyKey = servletRequest.getHeader("Idempotency-Key");

        // 멱등키 검증 (없거나 UUID 형식이 아니면 400)
        if (idempotencyKey == null || idempotencyKey.isBlank()) {
            throw new BusinessException(ErrorCode.INVALID_IDEMPOTENCY_KEY);
        }

        try {
            UUID.fromString(idempotencyKey);
        } catch (IllegalArgumentException e) {
            throw new BusinessException(ErrorCode.INVALID_IDEMPOTENCY_KEY);
        }

        // 멱등키 선점 (처리 중이면 409, 이미 완료된 요청이면 저장된 응답 반환)
        Optional<OrderRes> replay = orderIdempotencyService.start(userIdx, idempotencyKey);
        if (replay.isPresent()) {
            return ResponseEntity.status(HttpStatus.CREATED).body(new BaseResponse<>("ok", replay.get()));
        }

        // 주문 생성 (실패 시 키 삭제 -> 같은 키로 재시도 가능)
        OrderRes info;
        try {
            info = orderService.createOrder(userIdx, request);
        } catch (Exception e) {
            orderIdempotencyService.release(userIdx, idempotencyKey);
            throw e;
        }

        // 주문 성공 -> 응답 저장 (기록에 실패해도 주문은 이미 커밋됐으므로 201 응답, 로그만 남김)
        try {
            orderIdempotencyService.complete(userIdx, idempotencyKey, info);
        } catch (Exception e) {
            log.warn("멱등키 완료 기록 실패. 주문은 생성됨. orderCode={}", info.orderCode(), e);
        }

        BaseResponse<OrderRes> body = new BaseResponse<>("ok", info);

        // 주문 정보 응답 (CREATED)
        return ResponseEntity.status(HttpStatus.CREATED).body(body);
    }

    /*
     * 주문 리스트 정보 요청 (GET)
     * @param pageable: 페이징
     */
    @GetMapping
    public ResponseEntity<BaseResponse<Page<OrderRes>>> getOrderList (
            HttpServletRequest servletRequest,
            @PageableDefault(
                    size = 10,  // 10개씩
                    sort = "createdAt",  // 생성일 기준으로
                    direction = Sort.Direction.DESC) Pageable pageable  // 내림차순
    ) {

        // 해더의 Key가 "X-USERS-IDX"인 Value 가져오기
//        String headerValue = servletRequest.getHeader("X-USERS-IDX");
//        Long userIdx = (headerValue != null) ? Long.parseLong(headerValue) : null;

        // 테스트용 유저
        Long userIdx = 1L;

        // 상품 리스트 조회
        Page<OrderRes> info = orderService.findOrderList(userIdx, pageable);
        BaseResponse<Page<OrderRes>> body = new BaseResponse<>("ok", info);

        // 상품 리스트 정보 응답 (OK)
        return ResponseEntity.ok(body);
    }

    /*
     * 주문 상세정보 요청 (GET)
     * @param orderCode: 주문 코드
     */
    @GetMapping("/{orderCode}")
    public ResponseEntity<BaseResponse<OrderRes>> getOrderDetails (
            @PathVariable("orderCode") String orderCode,
            HttpServletRequest servletRequest
    ) {

        // 해더의 Key가 "X-USERS-IDX"인 Value 가져오기
        String headerValue = servletRequest.getHeader("X-USERS-IDX");
        Long userIdx = (headerValue != null) ? Long.parseLong(headerValue) : null;

        // 주문 정보 조회
        OrderRes info = orderService.findOrder(userIdx, orderCode);
        BaseResponse<OrderRes> body = new BaseResponse<>("ok", info);

        // 상품 정보 응답 (OK)
        return ResponseEntity.ok(body);
    }
}
