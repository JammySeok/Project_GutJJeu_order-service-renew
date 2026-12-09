package jammy.orderrenew.domain.order.service.impl;

import jakarta.annotation.PostConstruct;
import jammy.orderrenew.global.exception.BusinessException;
import jammy.orderrenew.global.exception.ErrorCode;
import jammy.orderrenew.domain.order.model.dto.ProductInfo;
import jammy.orderrenew.domain.order.model.dto.RemainStockInfo;
import jammy.orderrenew.domain.order.service.DeductStockService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Service;

import java.util.*;
import java.util.stream.Collectors;

@Slf4j
@Service
@RequiredArgsConstructor
// 부하 테스트용 어노테이션
@ConditionalOnProperty(name = "custom.stock.strategy", havingValue = "redis", matchIfMissing = true)
public class DeductStockServiceImpl implements DeductStockService {

    private final StringRedisTemplate redisTemplate;
    private final static String STOCK_KEY = "product:stock:";

    /*
     * 단일 차감 로직:
     * 1. 현재 재고 조회 (KEYS[1])
     * 2. 재고가 없으면(nil) -1 반환
     * 3. 현재 재고 >= 요청 수량(ARGV[1]) 이면 차감 수행 후 남은 재고 반환
     * 4. 아니면(재고 부족) -1 반환
     */
    private static final String DECREASE_STOCK_SCRIPT =
            "local stock = tonumber(redis.call('get', KEYS[1])) " +
                    "if stock == nil then return -1 end " +
                    "if stock >= tonumber(ARGV[1]) then " +
                    "    return redis.call('decrby', KEYS[1], ARGV[1]) " +
                    "else " +
                    "    return -1 " +
                    "end";

    /*
     * 다중 차감 로직:
     * 1. 모든 상품의 재고를 먼저 검증 → 하나라도 부족하면 {-1, 순번} 반환 (차감 없음)
     * 2. 전부 통과하면 일괄 차감 후 남은 재고 배열 반환
     */
    private static final String DECREASE_STOCKS_SCRIPT =
            "for i = 1, #KEYS do " +
                    "    local stock = tonumber(redis.call('GET', KEYS[i])) " +
                    "    if stock == nil or stock < tonumber(ARGV[i]) then " +
                    "        return {-1, i} " +
                    "    end " +
                    "end " +
                    "local remains = {} " +
                    "for i = 1, #KEYS do " +
                    "    remains[i] = redis.call('DECRBY', KEYS[i], ARGV[i]) " +
                    "end " +
                    "return remains";

    // 스크립트 실행 객체 (싱글톤으로 관리하여 성능 최적화)
    private DefaultRedisScript<Long> redisScript;
    private DefaultRedisScript<List> redisScripts;

    /*
     * 빈 생성 시 Lua Script 초기화
     * 매 요청마다 스크립트 객체를 생성하지 않고 재사용
     */
    @PostConstruct
    public void init() {
        // 단건 차감 스크립트
        redisScript = new DefaultRedisScript<>();
        redisScript.setScriptText(DECREASE_STOCK_SCRIPT);
        redisScript.setResultType(Long.class);

        // 다건 차감 스크립트
        redisScripts = new DefaultRedisScript<>();
        redisScripts.setScriptText(DECREASE_STOCKS_SCRIPT);
        redisScripts.setResultType(List.class);

        log.info("Redis Script Initialized");
    }

    /**
     * 단일 상품 재고 차감
     * @param optionCode: 주문한 상품 옵션 코드
     * @param quantity: 주문 개수
     */
    @Override
    public Long decreaseStock(String optionCode, int quantity) {

        // 재고 Key 세팅
        String key = STOCK_KEY + optionCode;

        // execute()를 통해 스크립트 실행 (Key List, ARGV List 전달)
        Long stock = redisTemplate.execute(
                redisScript,
                Collections.singletonList(key),  // KEYS[1]
                String.valueOf(quantity)  // ARGV[1]
        );

        // -1이면 재고 부족
        if (stock < 0) {
            // 재고 부족하면 OutOfStockException
            log.info("재고가 부족, code: {}", optionCode);
            throw new BusinessException(ErrorCode.OUT_OF_STOCK);
        }

        // 남은 재고 return
        return stock;
    }

    /**
     * 다중 상품 재고 차감 (장바구니) - Lua Script 버전
     * @param request: 주문한 상품들 정보
     */
    @Override
    public List<RemainStockInfo> decreaseStocks(List<ProductInfo> request) {

        // 같은 옵션이 여러 번 들어온 경우 수량 합산 (합계 기준으로 검증하기 위함), 순서 유지
        Map<String, Integer> merged = request.stream()
                .collect(Collectors.toMap(
                        ProductInfo::optionCode,
                        ProductInfo::quantity,
                        Integer::sum,
                        LinkedHashMap::new
                ));

        // KEYS / ARGV 세팅 (순서 일치)
        List<String> optionCodes = new ArrayList<>(merged.keySet());
        List<String> keys = optionCodes.stream()
                .map(code -> STOCK_KEY + code)
                .toList();
        Object[] quantities = merged.values().stream()
                .map(String::valueOf)
                .toArray();

        // 스크립트 1회 실행
        List<Long> result = redisTemplate.execute(
                redisScripts,
                keys,
                quantities
        );

        // 알 수 없는 오류 (결과가 없을 일은 없음)
        if (result == null || result.isEmpty()) {
            throw new RuntimeException("재고 차감 스크립트 결과 없음");
        }

        // 재고 부족: {-1, 실패 순번(1부터 시작)} → 아무것도 차감되지 않은 상태
        if (result.get(0) == -1L) {
            String failedCode = optionCodes.get(result.get(1).intValue() - 1);
            log.info("재고 부족, code: {}", failedCode);
            throw new BusinessException(ErrorCode.OUT_OF_STOCK);
        }

        // 성공: 상품별 남은 재고 세팅 (남은 재고는 음수가 될 수 없으므로 -1과 구분됨)
        List<RemainStockInfo> remainStock = new ArrayList<>();
        for (int i = 0; i < optionCodes.size(); i++) {
            remainStock.add(new RemainStockInfo(optionCodes.get(i), result.get(i)));
        }

        return remainStock;
    }

    /*
     * 단일 상품 롤백 (결제 실패 시)
     * @param optionCode: 상품 옵션 코드
     * @param quantity: 상품 주문 개수
     */
    @Override
    public void rollBackStock(String optionCode, int quantity) {
        String key = STOCK_KEY + optionCode;
        ValueOperations<String, String> ops = redisTemplate.opsForValue();
        ops.increment(key, quantity);
    }

    /*
     * 상품 리스트 롤백 (결제 실패 시)
     * @param request: 주문 상품 정보
     */
    @Override
    public void rollBackStocks(List<ProductInfo> request) {

        log.error("결제 실패로 인한 재고 복구");

        // redis에 저장된 상품 재고
        ValueOperations<String, String> ops = redisTemplate.opsForValue();

        try {
            // 반복문 돌리면서 rollback
            for (ProductInfo item : request) {
                String key = STOCK_KEY + item.optionCode();
                // 직접 increment
                ops.increment(key, item.quantity());
            }
        } catch (RuntimeException rollback) {

            // 만약 위의 try 작업중 한번더 터지면 정말 문제. 관리자가 직접 처리해야함
            log.info("RollBack 중 오류. 관리자 호출 요망 (정말 심각함): {}", rollback.getMessage());
        }
    }


    /**
     * 아래 코드는 리뉴얼 전 코드입니다.
     * -> 다중 상품 재고 차감 (장바구니) - DECR + 보상 롤백
     */
    public List<RemainStockInfo> decreaseStocksLegacy(List<ProductInfo> request) {

        // 상품 별 남은 재고량 저장 (return 용)
        List<RemainStockInfo> remainStock = new ArrayList<>();

        // 재고 감소에 성공한 상품
        List<ProductInfo> success = new ArrayList<>();
        // redis에 저장된 상품 재고
        ValueOperations<String, String> ops = redisTemplate.opsForValue();

        try {
            // 반복문 돌면서 재고 차감 진행
            for (ProductInfo item : request) {

                // 재고 Key 세팅
                String key = STOCK_KEY + item.optionCode();

                // 상품 재고 주문 개수만큼 감소
                Long stock = ops.decrement(key, item.quantity());

                // 알 수 없는 오류 (null이 될일이 없음)
                if (stock == null) {
                    throw new RuntimeException("재고 감소 중 알수없는 오류");
                }

                // 재고 부족 시
                if (stock < 0) {

                    // 재고 감소에 성공한 상품 다시 롤백(직접 increment) 후 OutOfStockException
                    log.info("재고 부족 발생. 즉시 복구 후 롤백 진입. Item: {}", item.optionCode());
                    ops.increment(key, item.quantity());

                    throw new BusinessException(ErrorCode.OUT_OF_STOCK);
                }

                // 성공한 상품 재고 세팅
                success.add(item);
                remainStock.add(
                        new RemainStockInfo (
                                item.optionCode(),
                                stock
                        )
                );
            }
        } catch (RuntimeException e) {

            // 재고 차감 중 오류 발생 시
            log.error("재고 차감 중 오류 발생! 전체 롤백 수행. Error: {}", e.getMessage());

            try {
                // 재고 차감이 진행된 (성공한) 상품 다시 rollback
                for (ProductInfo item : success) {
                    String key = STOCK_KEY + item.optionCode();
                    // 직접 increment
                    ops.increment(key, item.quantity());
                }
            } catch (RuntimeException rollback) {
                // 만약 위의 try 작업중 한번더 터지면 정말 문제. 리자가 직접 처리해야함
                log.error("CRITICAL: 롤백 중 2차 오류. 관리자 개입 필요: {}", rollback.getMessage());
            }

            throw e;
        }

        return remainStock;
    }
}