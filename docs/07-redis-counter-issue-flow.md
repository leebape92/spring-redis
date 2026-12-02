# 07. Redis 수량(DECR) 쿠폰 발급 흐름

관련 코드: `CouponRedisIssueService` / 관련 테스트: `CouponRedisIssueConcurrencyTest`

분산 락 없이 Redis 의 **원자적 감소(DECR)** 만으로 선착순을 처리합니다.

---

## DECR / INCR 이란

| 명령 | 동작 | 반환 |
|---|---|---|
| `DECR key` | 숫자를 1 줄임 | 줄어든 값 |
| `DECRBY key n` | 숫자를 n 줄임 | 줄어든 값 |
| `INCR key` / `INCRBY key n` | 숫자를 1 / n 늘림 | 늘어난 값 |

"읽기 → 빼기 → 저장" 이 Redis 안에서 **명령 하나로** 처리되므로, 동시에 1000명이 요청해도 중간에 끼어들 틈이 없습니다.

---

## 전체 흐름

```mermaid
sequenceDiagram
    participant T as 테스트
    participant S as CouponRedisIssueService
    participant R as Redis
    participant DB as MySQL

    Note over T,DB: 쿠폰 저장
    T->>DB: saveCoupon() → tb_coupon
    T->>S: initStock(couponId, 100)
    S->>R: SET coupon:stock:4 100

    Note over T,DB: 쿠폰 발급 (락 없음, 동시에 실행)
    T->>S: issueByRedis(couponId, userId)
    S->>R: DECR coupon:stock:4
    R-->>S: 99
    alt 남은 수량 < 0
        S->>R: INCR (되돌림)
        S-->>T: 예외: 남은 쿠폰 수량이 없습니다
    else 남은 수량 >= 0
        S->>DB: INSERT tb_coupon_issue
        alt 유니크 제약 위반 (이미 받은 유저)
            S->>R: INCR (되돌림)
            S-->>T: 예외: 이미 발급받은 쿠폰입니다
        else 저장 성공
            S-->>T: 발급 성공
        end
    end
```

---

## 쿠폰 저장

```java
couponId = couponService.saveCoupon(couponSaveRequestDto);   // ① DB tb_coupon 저장 (쿠폰 ID 발급용)
couponRedisIssueService.initStock(couponId, 100);            // ② Redis 에 수량 올리기
```

`initStock` → `RedisUtil.set()` → `redisTemplate.opsForValue().set(key, value)`

1. 커넥션 얻기: `RedisConnectionFactory` (Lettuce)
2. 네트워크 전송: Redis 프로토콜(RESP) 로 변환해서 TCP 로 보냄
3. Redis 서버: `SET coupon:stock:4 100` 실행 → 메모리에 저장 → `+OK`

> **initStock 을 꼭 먼저 호출해야 합니다.**
> 키가 없는 상태에서 `DECR` 을 하면 Redis 는 0에서 시작해 `-1` 을 만들고, 수량이 있어도 "남은 수량 없음" 으로 처리됩니다.

---

## 쿠폰 발급: issueByRedis

```java
public void issueByRedis(Long couponId, Long userId) {
    String stockKey = createStockKey(couponId);              // "coupon:stock:4"

    // 1. Redis 수량 차감 (락 없이도 정확)
    Long remain = redisUtil.decrement(stockKey, 1);
    if (remain < 0) {
        redisUtil.increment(stockKey, 1);                    // 0 아래로 내려간 만큼 되돌림
        throw new IllegalStateException("남은 쿠폰 수량이 없습니다.");
    }

    // 2. 수량 차감에 성공한 요청만 발급 이력 저장
    CouponIssueEntity couponIssueEntity = CouponIssueEntity.builder()
            .couponId(couponId)
            .userId(userId)
            .build();
    try {
        couponIssueRepository.save(couponIssueEntity);
    } catch (DataIntegrityViolationException e) {
        redisUtil.increment(stockKey, 1);                    // 이미 받은 유저 → 수량 되돌림
        throw new IllegalStateException("이미 발급받은 쿠폰입니다.");
    }
}
```

### 성공 기준

두 가지를 **모두** 통과해야 성공입니다.

1. `DECR` 결과가 0 이상
2. `tb_coupon_issue` 저장 성공

### 실패 시 INCR 로 되돌리는 경우

| 상황 | 이유 |
|---|---|
| `DECR` 결과가 음수 | 이미 0개인데 빼버렸으므로 원래대로 |
| 이력 저장 시 유니크 제약 위반 | 이미 받은 유저라 발급하면 안 되는데 수량은 빠졌으므로 원래대로 |

### couponIssueRepository 가 필요한 이유

- **발급 기록**: Redis 수량은 숫자일 뿐이라 "누가 받았는지"는 DB 이력 테이블에 남깁니다.
- **중복 발급 차단**: 락이 없어서 "먼저 조회해서 확인" 하는 방식은 동시 요청이 빠져나갈 수 있습니다. 대신 **DB 유니크 제약**에 걸리면 수량을 되돌립니다.

---

## 락 + DB 방식과의 차이

| | 락 + DB | Redis 수량 |
|---|---|---|
| 수량 차감 위치 | DB `tb_coupon.current_quantity` | Redis `coupon:stock:{id}` |
| 동시 처리 | 락으로 한 줄로 세움 | 대기 없이 동시에 |
| 중복 확인 | 락 안에서 이력 **조회** | 이력 **저장 시 유니크 제약** |
| 실패 시 복구 | 트랜잭션 롤백 | `INCR` 로 직접 되돌림 |
| 검증 기준 (테스트) | DB 수량 + 이력 건수 | **Redis 수량** + 이력 건수 |

> 이 방식은 **DB 의 `tb_coupon.current_quantity` 를 줄이지 않습니다.** Redis 수량과 DB 수량이 따로 놉니다.

---

## 주의할 점

| 위험 | 내용 | 대응 |
|---|---|---|
| 서버 장애 | `DECR` 직후 서버가 죽으면 수량은 줄었는데 이력이 없는 쿠폰 발생 | 주기적으로 이력 건수와 Redis 수량 대조 |
| Redis 데이터 유실 | Redis 재시작 시 수량 정보 사라짐 | AOF/RDB 영속화 설정, 이벤트 시작 전 재적재 |
| DB 수량 불일치 | `tb_coupon.current_quantity` 가 갱신되지 않음 | 이벤트 종료 후 이력 건수로 DB 수량 동기화 |
| 초기화 누락 | `initStock` 없이 발급하면 -1 부터 시작 | 쿠폰 등록 로직에서 함께 호출 |

선택 기준은 [08. 두 방식 비교](08-lock-vs-redis.md) 참고
