# 05. 분산 락 + DB 쿠폰 발급 흐름

관련 테스트: `CouponIssueTest`, `CouponIssueConcurrencyTest`

## 전체 흐름

```mermaid
sequenceDiagram
    participant T as 테스트 / Controller
    participant P as 프록시
    participant A as DistributedLockAspect
    participant R as Redis
    participant F as CouponIssueFacade
    participant S as CouponService (@Transactional)
    participant DB as MySQL

    T->>P: issueCoupon(requestDto)
    P->>A: lock(joinPoint, distributedLock)
    A->>A: SpEL 로 couponId 추출 → "COUPON:4"
    A->>R: tryLock(waitTime=10, leaseTime=3)
    R-->>A: true (획득)
    A->>F: joinPoint.proceed()
    F->>S: couponIssue(couponId, userId)
    S->>DB: 쿠폰 조회 / 중복 확인 / 수량 차감 / 이력 저장
    S-->>F: 커밋 완료
    F-->>A: 반환
    A->>R: unlock()
    A-->>T: 결과 반환
```

---

## 쿠폰 저장

`CouponService.saveCoupon()` → DB `tb_coupon` 에 저장 (`current_quantity = 100`)

---

## 쿠폰 발급 6단계

### 1. AOP가 메서드 호출을 가로챔

`CouponIssueFacade.issueCoupon()` 에 `@DistributedLock` 이 선언되어 있습니다.

```java
@DistributedLock(
        keyPrefix = "COUPON",
        key = "#couponIssueRequestDto.couponId",
        waitTime = 10,
        leaseTime = 3
)
public void issueCoupon(CouponIssueRequestDto couponIssueRequestDto) {
```

`DistributedLockAspect` 의 `@Around("@annotation(distributedLock)")` 가 이 호출을 가로챕니다.
→ 원리는 [03. AOP](03-aop.md#프록시-aop가-동작하는-원리)

### 2. SpEL로 키 값을 꺼냄

```java
Object keyBase = CustomSpringELParser.getDynamicValue(
        signature.getParameterNames(), joinPoint.getArgs(), distributedLock.key());
```

- `signature.getParameterNames()` → `["couponIssueRequestDto"]`
- `joinPoint.getArgs()` → `[requestDto 객체]`
- `"#couponIssueRequestDto.couponId"` → `requestDto.getCouponId()` 호출 → `4`

### 3. 락 키를 만듦

```java
List<String> lockKeys = createLockKeys(distributedLock.keyPrefix(), keyBase);
// 쿠폰: [COUPON:4]          (단일 값)
// 주문: [STOCK:1, STOCK:3]  (List → 정렬)
```

> 쿠폰은 요청 하나에 쿠폰 ID가 하나라서 키도 항상 하나입니다.
> 키가 여러 개가 되는 건 주문처럼 SpEL 결과가 List 인 경우입니다. → [06. MultiLock](06-multilock.md)

### 4. Redisson이 Redis에 락을 기록

```java
acquired = multiLock.tryLock(waitTime, leaseTime, timeUnit);
```

Redisson 이 Redis에 **Lua 스크립트**를 보내 아래 작업을 한 번에(원자적으로) 처리합니다.

| 상황 | 동작 |
|---|---|
| 키가 없음 | `COUPON:4` 키(Hash)를 만들고 `{ "Redisson클라이언트ID:스레드ID" : 1 }` 기록, 3초(leaseTime) 만료 설정 → **획득 성공, true** |
| 키가 있음 (다른 스레드가 보유) | 계속 재시도하지 않고 Redis **pub/sub 채널을 구독**해서 "해제" 알림이 올 때까지 대기 |
| 10초(waitTime) 안에 못 잡음 | **false** 반환 → `LockAcquisitionFailedException` 발생 |

> Redis 는 명령을 하나씩 처리하므로, 여러 서버가 동시에 요청해도 키를 만드는 데 성공하는 쪽은 **딱 하나**입니다.

> `leaseTime` 을 지정하면 Redisson 의 자동 연장(watchdog) 기능이 꺼집니다.
> 비즈니스 로직이 3초보다 오래 걸리면 **커밋 전에 락이 풀릴 수 있으니** 주의합니다.

### 5. 비즈니스 로직 실행

```java
Object result = joinPoint.proceed();
```

진짜 `CouponIssueFacade.issueCoupon()` 이 실행되고, 그 안에서 `CouponService.couponIssue()` (트랜잭션)가 호출됩니다.

```
CouponService.couponIssue()  @Transactional
 ① 쿠폰 조회           findCoupon()               없으면 EntityNotFoundException (404)
 ② 중복 발급 확인       validateNotIssued()        이미 받았으면 IllegalStateException (409)
 ③ 수량 차감           couponEntity.decreaseQuantity()   0개면 IllegalStateException (409)
 ④ 발급 이력 저장       couponIssueRepository.save()
 ⑤ 커밋               수량 변경(Dirty Checking) + 이력 INSERT 가 함께 반영
```

**성공 기준**: `tb_coupon.current_quantity` 1 차감 + `tb_coupon_issue` 1건 저장이 **함께 커밋**
(둘 중 하나라도 실패하면 둘 다 롤백)

### 6. 락 해제

```java
} finally {
    if (acquired) {
        redisLockManager.unlock(multiLock);
    }
}
```

- `finally` 이므로 **성공하든 예외가 나든** 실행됩니다.
- 락을 **획득한 경우(`acquired == true`)에만** 해제합니다. 획득하지 못한 락을 풀려고 하면 `IllegalMonitorStateException` 이 발생합니다.
- 해제 시 Redis 의 `COUPON:4` 키가 삭제되고, 기다리던 스레드들에게 pub/sub 으로 해제 알림이 전달됩니다.
- leaseTime 이 지나 이미 풀린 경우는 `RedisLockManager.unlock()` 에서 경고 로그만 남깁니다.

---

## tryLock 결과에 따른 처리

| `tryLock` 결과 | 의미 | 이후 처리 |
|---|---|---|
| `true` | 모든 락 획득 성공 | 비즈니스 로직 실행 → `finally` 에서 **직접 해제** |
| `false` | 획득 실패 (MultiLock 이 일부 잡은 락은 **내부에서 이미 정리**) | 예외 발생 → `finally` 에서 **해제하지 않음** |

---

## Facade 를 따로 두는 이유

**락 시작 → 트랜잭션 시작 → 커밋 → 락 해제** 순서를 보장하기 위해서입니다.

```
❌ 같은 메서드에 @DistributedLock + @Transactional 을 같이 붙이면

  트랜잭션 시작 ─┐
    락 획득     │
    수량 차감    │
    락 해제  ◄───┼── 이 시점에 다음 요청이 락을 잡고 "커밋 전 수량"을 읽음
  커밋  ────────┘

✅ Facade(락) 와 Service(트랜잭션) 를 분리하면

  락 획득 ─────────────┐
    트랜잭션 시작        │
      수량 차감         │
    커밋 (DB 반영 완료)  │
  락 해제 ◄─────────────┘  다음 요청은 이미 줄어든 수량을 읽음
```

---

## waitTime / leaseTime 설정 기준

| 값 | 의미 | 너무 짧으면 | 너무 길면 |
|---|---|---|---|
| `waitTime` (10초) | 락을 기다리는 최대 시간 | 요청이 몰릴 때 대기 중 실패 증가 | 사용자가 오래 기다림 |
| `leaseTime` (3초) | 락을 보유하는 최대 시간 | 커밋 전에 락이 풀려 갱신 손실 위험 | 서버가 죽으면 그만큼 락이 안 풀림 |

> 동시성 테스트(100~150건)에서 대기 시간 초과가 나지 않도록 쿠폰 발급은 `waitTime` 을 5초 → 10초로 늘렸습니다.
