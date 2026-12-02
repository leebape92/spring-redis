# 09. 중복 발급 방지

관련 코드: `CouponIssueEntity`, `CouponIssueRepository`, `CouponService.validateNotIssued()`, `CouponController`

## 문제

초기 발급 로직은 **수량만 줄이고 누가 받았는지 기록하지 않았습니다.** (`userId` 는 로그에만 찍힘)
그래서 1번 유저가 발급 버튼을 100번 누르면 쿠폰 100개를 혼자 가져갈 수 있었습니다.

---

## 해결: 발급 이력 테이블 + 3중 장치

### 발급 이력 테이블 `tb_coupon_issue`

```java
@Entity
@Table(
        name = "tb_coupon_issue",
        uniqueConstraints = {
                @UniqueConstraint(name = "uk_coupon_issue_coupon_user", columnNames = {"coupon_id", "user_id"})
        }
)
public class CouponIssueEntity {
    private Long couponIssueId;
    private Long couponId;
    private Long userId;
    private LocalDateTime issuedAt;
}
```

| 속성 | 의미 |
|---|---|
| `uniqueConstraints` | 테이블에 걸 유니크 제약 목록 |
| `name` | DB 에 생성될 제약 이름. 중복 오류 시 어떤 제약이 위반됐는지 식별하기 쉬움 |
| `columnNames` | 유니크를 걸 **DB 컬럼명** (자바 필드명이 아님) |

> `ddl-auto: update` 설정이라 앱 실행 시 테이블과 제약이 자동 생성됩니다.

### 장치 1. 코드에서 확인 (락 + DB 방식)

```java
// CouponService.couponIssue() - 분산 락 안에서 실행됨
validateNotIssued(couponId, userId);   // existsByCouponIdAndUserId → 이미 있으면 예외
```

락 키가 **쿠폰 ID 기준**이라 같은 쿠폰에 대한 요청은 한 번에 하나씩만 들어옵니다.
같은 유저가 동시에 여러 번 눌러도, 두 번째 요청은 **첫 번째 요청이 커밋된 뒤에** 이력을 조회하므로 중복이 걸러집니다.

### 장치 2. DB 유니크 제약 (최종 방어선)

코드 실수, leaseTime 만료 등으로 장치 1이 뚫려도 DB 가 `(coupon_id, user_id)` 중복 INSERT 를 막습니다.
`DataIntegrityViolationException` → `GlobalExceptionHandler` 에서 **409** 응답

Redis 수량 방식은 락이 없으므로 **이 장치가 주 방어선**입니다. ([07 참고](07-redis-counter-issue-flow.md#couponissuerepository-가-필요한-이유))

### 장치 3. 연타 방지 (Controller, SETNX)

```java
// CouponController - Facade(락) 호출 전에 실행
String key = "coupon:request:" + couponId + ":" + userId;
boolean firstRequest = redisUtil.setIfAbsent(key, "1", 3);   // 3초 동안 같은 요청 차단
if (!firstRequest) {
    throw new IllegalStateException("잠시 후 다시 시도해주세요.");
}
```

락을 기다리기 전에 **같은 유저의 반복 요청을 미리 걸러내서** 락 대기열과 DB 부하를 줄입니다.

#### hasKey + set 이 아니라 setIfAbsent 를 쓰는 이유

```java
// ❌ 두 요청이 동시에 hasKey 를 통과하면 둘 다 set 까지 감
if (redisUtil.hasKey(key)) { throw ...; }
redisUtil.set(key, "1", 3);

// ✅ "없을 때만 저장" 이 명령 하나(SET NX EX)로 처리됨 → 첫 요청만 true
boolean firstRequest = redisUtil.setIfAbsent(key, "1", 3);
```

#### Facade 가 아니라 Controller 에 넣은 이유

- `issueCoupon()` 에는 `@DistributedLock` 이 있어서 **메서드 안의 코드는 이미 락을 잡은 뒤** 실행됩니다. 락 전에 거르려면 Facade 호출 **전**이어야 합니다.
- 테스트는 Facade 를 직접 호출하므로, 기존 중복 발급 테스트 결과에 영향을 주지 않습니다.

---

## 처리 순서

```
[요청] → Controller: SETNX 연타 방지 (3초)
           → Facade: 분산 락 COUPON:{id}
               → Service: 쿠폰 조회 → 중복 확인 → 수량 차감 → 이력 저장 → 커밋
                                                        └─ DB 유니크 제약 (최종 방어)
```

## 테스트

| 테스트 | 기대 결과 |
|---|---|
| `CouponIssueTest.issue_duplicate_same_user` | 같은 유저 두 번 → 두 번째 실패, 수량 9, 이력 1건 |
| `CouponIssueConcurrencyTest.concurrency_same_user_10_requests` | 같은 유저 동시 10번 → 성공 1, 수량 99, 이력 1건 |
| `CouponRedisIssueConcurrencyTest.redis_concurrency_same_user_10_requests` | Redis 방식 동일 조건 → 성공 1, Redis 수량 99, 이력 1건 |

> 기능 추가 이전에 발급된 쿠폰은 이력이 없어서 같은 유저가 한 번 더 받을 수 있습니다.
