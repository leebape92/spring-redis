# 13. 알려진 이슈와 TODO

## 🔴 바로 확인이 필요한 것

### 1. CouponController 에 `@PostMapping("/issue")` 누락

`CouponController.issueCoupon()` 에서 `@PostMapping("/issue")` 와 import 가 빠져 있습니다.

- JUnit 테스트는 Facade 를 직접 호출하므로 **테스트는 통과**합니다.
- 실제 API `POST /api/v1/coupons/issue` 는 매핑이 없어서 **`index.html` 발급 버튼이 동작하지 않습니다.**

```java
import org.springframework.web.bind.annotation.PostMapping;

@PostMapping("/issue")
public ResponseEntity<Void> issueCoupon(@RequestBody CouponIssueRequestDto couponIssueRequestDto) {
```

### 2. 비밀번호가 git 에 올라감

`application.yml` 이 git 에 추적되고 있어서 **DB 비밀번호, Redis 비밀번호**가 저장소에 그대로 올라갑니다. (`docker-compose.yml` 의 `--requirepass` 도 마찬가지)

```yaml
# application.yml - 환경 변수로 분리 (값이 없으면 : 뒤의 기본값 사용)
spring:
  datasource:
    password: ${DB_PASSWORD:}
  data:
    redis:
      password: ${REDIS_PASSWORD:}
```

- 또는 `application-local.yml` 을 만들어 `.gitignore` 에 추가하고, 공개 저장소에는 `application-example.yml` 만 올립니다.
- **이미 커밋된 비밀번호는 기록에 남으므로**, 공개 저장소라면 비밀번호 자체를 바꾸는 것이 안전합니다.

---

## 🟡 동작은 하지만 개선이 필요한 것

| # | 이슈 | 내용 | 개선 방향 |
|---|---|---|---|
| 3 | leaseTime 고정 | 트랜잭션이 3초를 넘기면 커밋 전에 락이 풀려 갱신 손실 가능 | leaseTime 을 `-1` 로 두고 Redisson watchdog(자동 연장) 사용 검토 |
| 4 | 단일 락도 MultiLock | 쿠폰처럼 키가 1개여도 MultiLock 사용 → 소유자 확인(`isHeldByCurrentThread`) 불가 | 키 1개면 일반 락, 2개 이상이면 MultiLock |
| 5 | 캐시 저장 실패 시 가입 실패 | `saveUser` 에 트랜잭션이 없어 DB 는 커밋된 뒤 Redis 저장이 실패하면 500 → 재시도 시 "이미 존재" | 캐시 저장을 try-catch 로 감싸 실패해도 가입은 성공 처리 |
| 6 | 캐시 갱신 없음 | 회원 수정 기능이 생기면 5분간 예전 정보가 보임 | 수정/삭제 시 `redisUtil.delete(cacheKey)` |
| 7 | 캐시 역직렬화 | 엔티티 패키지/필드를 바꾸면 기존 캐시(`@class`)를 못 읽음 | 캐시 전용 DTO 저장, 키에 버전 (`user:v2:5`) |
| 8 | Redis/DB 수량 불일치 | Redis 수량 방식은 `tb_coupon.current_quantity` 를 줄이지 않음 | 이벤트 종료 후 이력 건수로 동기화 |
| 9 | `initStock` 수동 호출 | Redis 수량 방식은 쿠폰 등록 후 별도 호출이 필요 | 쿠폰 등록 로직에서 함께 호출 |
| 10 | 엔티티를 요청/응답에 직접 사용 | `UserController` 가 `UserEntity` 를 그대로 받고 반환, `@Data` 사용 | 요청/응답 DTO 분리, 엔티티는 `@Getter` + 필요한 변경 메서드만 |
| 11 | 쿠폰 유효 기간 미검사 | `CouponEntity.isValidDate()` 가 있지만 발급 시 호출하지 않음 | 발급 로직에서 기간 검사 추가 |
| 12 | Cache Stampede | 인기 캐시가 만료되는 순간 요청이 DB 로 몰릴 수 있음 | 캐시 재생성 시 분산 락 적용 |

---

## 🟢 테스트 관련

| # | 내용 |
|---|---|
| 13 | `CouponIssueTest`, `CouponIssueConcurrencyTest`, `CouponRedisIssueConcurrencyTest` 의 일부 테스트가 **주석 처리**되어 있음 (하나씩 실행하며 학습하기 위함). 커밋 전에 주석을 풀어 전체 테스트가 통과하는지 확인 |
| 14 | `CouponIssueConcurrencyTest` 에 소요 시간 측정이 없어 Redis 방식과 비교 불가 → [08](08-lock-vs-redis.md#속도-비교-방법) |
| 15 | `UserService` (캐시) 테스트 없음 → 첫 조회는 DB, 두 번째는 Redis 에서 가져오는지 확인하는 테스트 추가 |

---

## 다음 리팩토링 계획

쿠폰 기준으로 만든 두 방식을 **쓰임새에 맞게 공통화**합니다.

| 쓰임새 | 방식 | 적용 대상 (예정) |
|---|---|---|
| 정확성 최우선 | 분산 락 + DB | 일반 재고, 주문(상품 여러 개), 포인트 |
| 순간 트래픽 폭발 | Redis 수량 | 대규모 선착순 쿠폰, 티켓 오픈 |
| 조금 틀려도 되는 숫자 | Redis `INCR` | 조회수, 좋아요 수 |

공통화 후보
- Redis 수량 관리 (`initStock`, `getStock`, `issueByRedis` 의 차감/되돌림) → 쿠폰 외 도메인에서도 쓰는 공통 컴포넌트
- 연타 방지 (`setIfAbsent`) → 어노테이션 + AOP 로 분리 (`@PreventDuplicateRequest` 등)
- Redis 키 이름 → 상수 또는 키 생성 클래스로 한 곳에서 관리 (`coupon:stock:`, `coupon:request:`, `user:`)
- 동시성 테스트의 `issueConcurrently()` → 테스트 공통 유틸
