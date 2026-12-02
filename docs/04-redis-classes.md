# 04. Redis 관련 클래스 역할

## 전체 구조

Redis를 쓰는 클래스는 **두 갈래**로 나뉩니다.

- **락 갈래**: `DistributedLockAspect` → `RedisLockManager` → `RedissonClient` (Redis = 자물쇠)
- **값 저장 갈래**: `RedisUtil` → `RedisTemplate` (Redis = 저장소 / 계산기)
- `RedisConfig` 는 두 갈래가 쓰는 도구(`RedissonClient`, `RedisTemplate`)를 만듭니다.

```
                      ┌──────────── RedisConfig (도구 제작소) ────────────┐
                      │   RedissonClient 빈 생성     RedisTemplate 빈 생성  │
                      └────────┬─────────────────────────────┬──────────┘
                               │                             │
 [락 갈래]                      ▼               [값 저장 갈래]  ▼
 @DistributedLock 메서드      RedisLockManager              RedisUtil
        │                   (자물쇠 꺼내기/풀기)           (저장/조회/증감/삭제)
        ▼                          ▲                         ▲
 DistributedLockAspect ────────────┘          UserService(캐시), ProductService(조회수),
 (언제, 어떤 키로 잠글지 결정)                 CouponRedisIssueService(수량), CouponController(연타 방지)
                               │                             │
                               └──────────► Redis ◄──────────┘
                                   (같은 Redis 서버, 쓰는 방식만 다름)
```

---

## 1. RedisConfig: 도구를 만드는 설정 클래스

`global/config/RedisConfig.java`

`@Configuration` + `@Bean` 으로 Redis 접속 도구 두 개를 만들어 빈으로 등록합니다. 다른 클래스는 주입받아 쓰기만 합니다.

| 메서드 | 반환 | 용도 |
|---|---|---|
| `redisTemplate()` | `RedisTemplate<String, Object>` | 데이터 저장, 조회 (캐시, 수량) |
| `redissonClient()` | `RedissonClient` | 분산 락 (`RedisLockManager` 에서 사용) |

- **RedisTemplate**: 직렬화 규칙을 여기서 정합니다. key는 문자열(`"user:1"`), value는 JSON(`{"@class":"...","id":1}`)
- **RedissonClient**: 분산 락처럼 Redis 명령 몇 개로 만들기 까다로운 기능을 완성품으로 제공
- 접속 정보(host, port, password)는 `application.yml` 에서 `@Value` 로 읽어옵니다.
- 비밀번호가 비어 있으면 `setPassword` 를 호출하지 않습니다. (비밀번호 없는 Redis 환경 대응)

```java
SingleServerConfig serverConfig = config.useSingleServer()
        .setAddress(address)
        .setDatabase(0);

if (password != null && !password.isEmpty()) {
    serverConfig.setPassword(password);
}
```

---

## 2. RedisUtil: 값 저장용 리모컨

`global/utils/RedisUtil.java`

`RedisTemplate` 을 감싸서 자주 쓰는 기능만 짧게 쓸 수 있게 만든 유틸입니다.

```java
// 매번 이렇게 쓰는 대신
redisTemplate.opsForValue().set(key, value, ttl, TimeUnit.SECONDS);
// 이렇게
redisUtil.set(key, value, ttl);
```

| 메서드 | Redis 명령 | 사용하는 곳 |
|---|---|---|
| `set(key, value, ttl)` | `SET` (ttl > 0 이면 `EX`) | `UserService` 캐시, `CouponRedisIssueService.initStock` |
| `get(key)` | `GET` | `UserService.getUser`, `CouponRedisIssueService.getStock` |
| `hasKey(key)` | `EXISTS` | - |
| `decrement(key, n)` | `DECRBY` | `CouponRedisIssueService.issueByRedis` |
| `increment(key, n)` | `INCRBY` | `ProductService.increaseViewCount`, 수량 되돌리기 |
| `delete(key)` | `DEL` | `CouponRedisIssueService.deleteStock` |
| `expire(key, ttl)` | `EXPIRE` | - |
| `setIfAbsent(key, value, ttl)` | `SET NX EX` | `CouponController` 연타 방지 |

> **RedisUtil 은 락과 관계가 없습니다.** 락은 `RedissonClient` 갈래가 담당합니다.

---

## 3. RedisLockManager: 자물쇠 창고 관리인

`global/lock/RedisLockManager.java`

`RedissonClient` 를 감싸서 **락 객체를 꺼내 주고 풀어 주는 역할만** 합니다.

| 메서드 | 하는 일 | Redis 명령 전송 |
|---|---|---|
| `getLock("COUPON:4")` | 그 이름의 자물쇠 객체(`RLock`) 반환 | **안 함** (아직 잠그지 않음) |
| `getMultiLock(locks)` | 자물쇠 여러 개를 하나로 묶음 | **안 함** |
| `unlock(lock)` | 잠금 해제. leaseTime 이 지나 이미 풀린 경우의 예외도 처리 | 함 |

"언제 잠글지", "어떤 키로 잠글지"는 모르고 **시키는 대로만** 합니다.

---

## 4. DistributedLockAspect: 문지기 (락 갈래의 두뇌)

`global/lock/DistributedLockAspect.java`

`@DistributedLock` 이 붙은 메서드가 호출되면 실행을 가로채서 **앞뒤로 잠금/해제**를 끼워 넣습니다.

1. 어노테이션의 `key`(SpEL) 를 해석해서 실제 값(쿠폰 ID 등)을 얻음
2. `keyPrefix` 와 합쳐 락 키(`COUPON:4`)를 만듦
3. `RedisLockManager` 에게 자물쇠를 받아 `tryLock` 으로 잠금
4. `joinPoint.proceed()` 로 원래 메서드 실행
5. `finally` 에서 (획득한 경우에만) 잠금 해제

---

## 5. CustomSpringELParser: 락 키 해석기

`global/lock/CustomSpringELParser.java`

`"#couponIssueRequestDto.couponId"` 같은 **문자열 표현식**을 실제 값으로 바꿔줍니다.

```
key = "#orderCreateRequestDto.orderItemRequests.![productId]"

#       : 변수 (메서드 파라미터 이름)
.       : 필드 접근 (getter 호출)
![...]  : 리스트의 각 요소에서 특정 값만 모아 새 리스트 생성 (Projection)
→ 결과: [1, 3]
```

동작 순서
1. 메서드 파라미터 이름과 실제 인자를 짝지어 `context` 에 등록
2. 표현식을 파싱해서 리플렉션으로 getter 호출
3. 결과값(단일 값 또는 List) 반환

> 파라미터 이름은 `-parameters` 컴파일 옵션이 있어야 읽을 수 있습니다.
> 없으면 `parameterNames` 가 `null` → [트러블슈팅](11-troubleshooting.md#1-parameternames-is-null)

---

## 6. LockAcquisitionFailedException

`global/lock/LockAcquisitionFailedException.java`

`waitTime` 안에 락을 못 잡았을 때 발생하는 예외입니다. `GlobalExceptionHandler` 에서 **429 (Too Many Requests)** 로 응답합니다.

> 초기 코드는 락 획득 실패 시 `false` 를 반환했는데, void 메서드는 실패해도 성공처럼 보이고(200 OK),
> 반환 타입이 있는 메서드는 `ClassCastException` 이 나서 예외로 변경했습니다.

---

## 왜 이렇게 나눴나

| 클래스 | 아는 것 | 모르는 것 |
|---|---|---|
| `DistributedLockAspect` | 언제, 어떤 키로 잠글지 | Redisson 사용법 |
| `RedisLockManager` | Redisson 으로 잠그고 푸는 법 | 쿠폰인지 주문인지 |
| `RedisUtil` | 값 저장, 조회, 증감 | 락 |
| `RedisConfig` | 접속 정보, 직렬화 규칙 | 누가 어떻게 쓰는지 |

- Redisson 을 다른 라이브러리로 바꿔도 `RedisLockManager` 만 고치면 됩니다.
- 어떤 도메인이든 `@DistributedLock` 한 줄로 같은 락 기능을 쓸 수 있습니다.
