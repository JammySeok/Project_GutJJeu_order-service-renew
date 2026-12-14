import http from 'k6/http';
import { check } from 'k6';
import { Counter } from 'k6/metrics';
import { uuidv4 } from 'https://jslib.k6.io/k6-utils/1.4.0/index.js';

// 실행 옵션 (-e 로 전달)
const BASE_URL = __ENV.BASE_URL || 'http://localhost:8080';
const CALLS = Number(__ENV.CALLS || 10);       // 동시에 보낼 요청 수
const KEY_MODE = __ENV.KEY_MODE || 'same';     // same: 전부 같은 키 / unique: 요청마다 다른 키

// 결과 집계용 카운터
const created = new Counter('order_created');          // 201 (첫 처리 또는 저장된 응답 재반환)
const inProgress = new Counter('order_in_progress');   // 409 ORDER_REQUEST_IN_PROGRESS
const otherError = new Counter('order_error');         // 그 외

// 201과 409(처리 중)은 "예상된 응답"
http.setResponseCallback(http.expectedStatuses(201, 409));

export const options = {
    scenarios: {
        duplicate: {
            executor: 'per-vu-iterations',  // VU마다 1번씩 → 총 CALLS번 동시 요청
            vus: CALLS,
            iterations: 1,
            maxDuration: '1m',
        },
    },
};

const payload = JSON.stringify({
    orderType: 'DIRECT',
    productInfo: { productCode: 'P001', optionCode: 'OPT001', quantity: 1 },
});

// 테스트 시작 전 1번만 실행: 모든 VU가 쓸 공통 키 생성
export function setup() {
    return { sharedKey: uuidv4() };
}

export default function (data) {
    const key = KEY_MODE === 'same' ? data.sharedKey : uuidv4();

    const res = http.post(`${BASE_URL}/orders`, payload, {
        headers: { 'Content-Type': 'application/json', 'Idempotency-Key': key },
    });

    if (res.status === 201) {
        created.add(1);
        console.log(`201 orderCode=${res.json('data.orderCode')}`);
    } else if (res.status === 409 && res.body.includes('ORDER_REQUEST_IN_PROGRESS')) {
        inProgress.add(1);
    } else {
        otherError.add(1);
        console.log(`status=${res.status} body=${res.body}`);
    }

    check(res, {
        '201 또는 처리 중 409': (r) =>
            r.status === 201 || (r.status === 409 && r.body.includes('ORDER_REQUEST_IN_PROGRESS')),
    });
}