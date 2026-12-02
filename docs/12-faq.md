# 12. 자주 헷갈리는 포인트

학습하면서 헷갈렸던 개념을 질문 형식으로 정리했습니다.

---

### Q1. `@AOP` 어노테이션이 있나요?

없습니다. AOP 는 **개념**(관점 지향 프로그래밍)이고, AOP 클래스를 표시하는 어노테이션은 **`@Aspect`** 입니다.
`@Aspect` 만으로는 빈 등록이 안 되므로 `@Component` 와 함께 씁니다. → [02](02-spring-bean-annotations.md)

---

### Q2. `getLock()` 을 호출하면 락이 걸리나요?

아닙니다. `getLock()`, `getMultiLock()` 은 **자물쇠 객체를 준비만** 합니다. Redis 에 아무 명령도 보내지 않습니다.
실제 잠금은 **`tryLock()`** 에서 일어납니다. → [06](06-multilock.md#getlock--getmultilock--trylock)

---

### Q3. MultiLock 이 실패하면 `true` 인가요 `false` 인가요?

**`false`** 입니다.

| 결과 | 의미 | finally |
|---|---|---|
| `true` | 모든 락 획득 → 나중에 직접 풀어야 함 | `unlock()` 호출 |
| `false` | 획득 실패 + MultiLock 이 이미 잡은 락을 **스스로 정리** | `unlock()` 호출 안 함 |

`if (acquired)` 조건은 잡지도 않은 락을 풀려다 예외가 나는 것을 막습니다.

---

### Q4. `proceed()` 를 호출하면 DTO 에 데이터가 어떻게 다시 담기나요?

다시 담기는 것이 아니라 **처음부터 같은 객체**를 들고 갑니다.
프록시가 받은 인자를 `ProceedingJoinPoint` 가 보관하고, `proceed()` 가 그 인자 그대로 진짜 메서드를 호출합니다.
자바는 객체를 참조로 넘기므로 모든 단계의 DTO 는 같은 객체입니다. → [03](03-aop.md#proceed-에-데이터가-다시-담기는-이유)

---

### Q5. 락은 어디에 걸리나요? 앱 서버? Redis?

**Redis 서버**에 걸립니다. `RedissonClient` 는 Redis 에 명령을 보내는 클라이언트일 뿐이고, 락의 실체는 Redis 에 저장되는 키(`COUPON:4`)입니다.
그래서 앱 서버가 여러 대여도 같은 락을 공유합니다. (`synchronized` 는 서버 한 대 안에서만 동작)

---

### Q6. 쿠폰 락 키가 `[COUPON:1, COUPON:2]` 처럼 여러 개가 되나요?

쿠폰 발급 요청 하나에는 쿠폰 ID 가 하나라서 **항상 `[COUPON:4]` 하나**입니다.
키가 여러 개가 되는 건 주문처럼 SpEL 결과가 List 일 때입니다. → `[STOCK:1, STOCK:3]`

---

### Q7. Facade 메서드 안에서 검사하면 "락 걸기 전"에 걸러지나요?

아닙니다. `@DistributedLock` 이 붙은 메서드는 **본문 전체가 락 안에서** 실행됩니다.
락 전에 거르려면 Facade 를 호출하기 전(Controller 등)에 둬야 합니다. → [09](09-duplicate-issue-prevention.md#facade-가-아니라-controller-에-넣은-이유)

---

### Q8. RedisConfig 에서 만든 빈은 테스트에서 다 쓰이나요?

| 빈 | 테스트에서 |
|---|---|
| `RedissonClient` | 쿠폰 발급, 주문 테스트에서 **사용** (락) |
| `RedisTemplate` | Redis 수량 테스트(`CouponRedisIssueConcurrencyTest`)에서 **사용**. 그 외 테스트에서는 생성만 됨 |

`@SpringBootTest` 는 필요 여부와 관계없이 **모든 빈을 생성**하고, Redisson 은 생성 즉시 Redis 에 연결합니다.

---

### Q9. 락 + DB 방식과 Redis 수량 방식, 둘 다 Redis 를 쓰는데 뭐가 다른가요?

Redis 를 **쓰는 목적**이 다릅니다.
- 락 + DB: Redis = **자물쇠** (순서 정리), 수량 기준은 DB
- Redis 수량: Redis = **계산기** (수량 자체를 보관), DB 는 이력만 기록

→ [08](08-lock-vs-redis.md)

---

### Q10. Redis 에서 꺼낸 캐시 값은 `LinkedHashMap` 인가요?

이 프로젝트는 `GenericJackson2JsonRedisSerializer` 를 써서 JSON 안에 `@class` 정보가 함께 저장되므로 **원래 클래스(`UserEntity`)로 복원**됩니다.
`LinkedHashMap` 이 되는 건 타입 정보 없이 저장하는 직렬화기를 쓸 때입니다.
대신 클래스 패키지나 이름을 바꾸면 기존 캐시를 읽지 못하는 문제가 생길 수 있습니다. → [13](13-known-issues-todo.md)

---

### Q11. Redis 가 싱글 스레드면 느리지 않나요?

명령 하나하나가 메모리 연산이라 매우 짧고(마이크로초 단위), 스레드 전환 비용이 없어서 빠릅니다.
오히려 한 번에 하나씩 처리하기 때문에 **원자성**이 보장되어 동시성 제어에 유리합니다.
