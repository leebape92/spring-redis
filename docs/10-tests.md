# 10. 테스트 구성

## 실행 전 준비

| 필요한 것 | 이유 |
|---|---|
| MySQL (`localhost:3306/redis`) | 쿠폰, 이력, 상품, 주문 저장 |
| Redis (`docker-compose up -d`) | 분산 락, Redis 수량. **`@SpringBootTest` 는 Redis 를 안 써도 시작 시 연결함** |
| `-parameters` 컴파일 옵션 | 락 키 SpEL 해석. Eclipse 는 설정 필요 → [트러블슈팅](11-troubleshooting.md#1-parameternames-is-null) |

---

## 테스트 파일 (단계별)

`src/test/java/com/example/demo/domain/`

| 단계 | 파일 | 확인하는 것 | 필요 환경 |
|---|---|---|---|
| 1 | `coupon/CouponEntityTest` | 차감 로직 단위 테스트 | 없음 (스프링 없이 실행) |
| 2 | `coupon/save/CouponSaveTest` | 쿠폰 DB 저장 | MySQL |
| 3 | `coupon/issue/CouponIssueTest` | 순차 발급, 중복, 소진, 없는 쿠폰 | MySQL, Redis |
| 4 | `coupon/issue/CouponIssueConcurrencyTest` | 분산 락 방식 동시성 | MySQL, Redis |
| 5 | `coupon/issue/redis/CouponRedisIssueConcurrencyTest` | Redis 수량 방식 동시성 | MySQL, Redis |
| - | `order/OrderSaveTest` | 상품 2종 주문 → MultiLock, 재고 차감 | MySQL, Redis |
| - | `product/ProductSaveTest` | 상품 + 재고 저장 | MySQL |

---

## 1단계: CouponEntityTest

스프링, DB, Redis 없이 **자바 객체만으로** 실행합니다.

| 테스트 | 내용 |
|---|---|
| `decrease_success` | 수량 10개 쿠폰을 **1번 차감** → 9개 |
| `decrease_fail` | 수량 0개 쿠폰 차감 → `IllegalStateException`, 수량 0 유지 |

> 메시지의 `(ID: null)` 은 정상입니다. DB 에 저장하지 않아 쿠폰 ID 가 없기 때문입니다.

## 2단계: CouponSaveTest

쿠폰을 DB 에 등록합니다. **데이터를 지우지 않습니다.** (`index.html` 로 직접 발급해 볼 쿠폰을 만드는 용도)

## 3단계: CouponIssueTest

각 테스트가 **자기 쿠폰을 만들고, 끝나면 이력과 쿠폰을 삭제**합니다. 다른 테스트나 기존 데이터에 영향이 없습니다.

| 순서 | 테스트 | 기대 결과 |
|---|---|---|
| 1 | `issue_decrease_one` | 1건 발급 → 수량 9, 이력 존재 |
| 2 | `issue_decrease_three` | 유저 3명 발급 → 수량 7, 이력 3건 |
| 3 | `issue_duplicate_same_user` | 같은 유저 2번 → 두 번째 실패, 수량 9 |
| 4 | `issue_sold_out` | 수량 1개 쿠폰에 2명 → 두 번째 실패, 수량 0 |
| 5 | `issue_not_found` | 없는 쿠폰 ID(`Long.MAX_VALUE`) → `EntityNotFoundException` |

> 로그의 `락 획득 시도: [COUPON:9223372036854775807]` 은 5번 테스트의 `Long.MAX_VALUE` 입니다.
> 락은 DB 조회보다 **먼저** 잡히므로, 없는 쿠폰이어도 락 획득 → 예외 → 락 해제 순서로 찍힙니다.

## 4단계: CouponIssueConcurrencyTest (분산 락 방식)

테스트마다 수량 100개 쿠폰을 새로 만듭니다.

| 순서 | 테스트 | 기대 결과 |
|---|---|---|
| 1 | `concurrency_100_users` | 성공 100, 수량 0, 이력 100 |
| 2 | `concurrency_150_users_over_quantity` | 성공 100, 실패 50, 수량 0 |
| 3 | `concurrency_same_user_10_requests` | 성공 1, 실패 9, 수량 99, 이력 1 |

## 5단계: CouponRedisIssueConcurrencyTest (Redis 수량 방식)

4단계와 같은 세 가지 상황을 `couponRedisIssueService.issueByRedis()` 로 실행합니다.

- 준비 단계에서 `initStock()` 으로 Redis 에 수량 100 을 올림
- 검증은 **Redis 남은 수량 + 이력 건수** (DB `current_quantity` 는 줄지 않음)
- 로그에 `소요 시간 ○○ms` 출력 → 4단계와 속도 비교
- 정리 시 Redis 키 `coupon:stock:{id}` 도 삭제

---

## 동시성 테스트 구조

```java
ExecutorService executorService = Executors.newFixedThreadPool(32);   // 32개 스레드가 동시에 요청
CountDownLatch latch = new CountDownLatch(requests.size());           // 모든 요청이 끝날 때까지 대기
AtomicInteger successCount = new AtomicInteger();                     // 여러 스레드가 동시에 +1

for (CouponIssueRequestDto requestDto : requests) {
    Runnable issueTask = new Runnable() {          // 람다 대신 익명 클래스
        @Override
        public void run() {
            try {
                couponIssueFacade.issueCoupon(requestDto);
                successCount.incrementAndGet();
            } catch (Exception e) {
                failCount.incrementAndGet();
            } finally {
                latch.countDown();                 // 성공/실패 무관하게 1 감소
            }
        }
    };
    executorService.submit(issueTask);
}

latch.await();                                     // 0 이 될 때까지 메인 스레드 대기
```

| 도구 | 쓰는 이유 |
|---|---|
| `ExecutorService` | for 문으로 호출하면 **순차 실행**이라 동시성 테스트가 안 됨 |
| `CountDownLatch` | 메인 스레드가 먼저 끝나서 검증이 실행되는 것을 막음 |
| `AtomicInteger` | 일반 `int++` 는 여러 스레드가 동시에 실행하면 값이 틀어짐 |

### 핵심 검증

```java
// 성공한 건수만큼 정확히 차감되었는지 = 갱신 손실(Lost Update)이 없는지
assertThat(coupon.getCurrentQuantity()).isEqualTo(COUPON_QUANTITY - issueResult.successCount());
```

---

## 테스트 실행 순서: @Order

JUnit 5 는 기본적으로 **메서드 이름의 해시값** 기준으로 실행 순서를 정합니다. (코드에 적힌 순서가 아님)

```java
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)   // ← 클래스에 반드시 필요
class CouponEntityTest {

    @Test
    @Order(1)                                            // org.junit.jupiter.api.Order
    void decrease_success() { }
}
```

| 주의 | 내용 |
|---|---|
| `@Order` 만 붙이면 | 동작하지 않음. 클래스에 `@TestMethodOrder` 가 있어야 함 |
| import | `org.junit.jupiter.api.Order` (Spring 의 `org.springframework.core.annotation.Order` 아님) |
| 데이터 전달 | `@Order` 는 순서만 바꿀 뿐, 앞 테스트의 결과를 넘겨주지 않음 → 각 테스트는 **독립적**이어야 함 |

### 왜 CouponSaveTest 에서 만든 쿠폰을 CouponIssueTest 에서 쓰지 않나

- 실행할 때마다 수량이 줄어서 **결과가 달라짐** (결국 수량이 바닥나 실패)
- JUnit 은 파일 간 실행 순서도 보장하지 않음 → 단독 실행 시 쿠폰이 없어 실패
- 쿠폰 ID 가 매번 달라서(AUTO_INCREMENT) 찾을 방법이 마땅치 않음
- 테스트마다 필요한 수량이 다름 (소진 테스트는 1개, 정상 발급은 10개)

---

## 실행 방법

| 방법 | 방법 |
|---|---|
| Eclipse 파일 단위 | 파일 우클릭 → Run As → JUnit Test |
| Eclipse 메서드 단위 | 메서드 이름 우클릭 → Run As → JUnit Test |
| Gradle | `./gradlew test --tests "*CouponIssueTest"` |

> 메서드 하나씩 실행하면 흐름을 이해하기 더 쉽습니다.
