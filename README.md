# spring-redis

Redis를 이용한 **동시성 제어** 학습 프로젝트입니다.
쿠폰 선착순 발급을 예제로, 같은 문제를 두 가지 방식으로 풀어보고 비교합니다.

| 방식 | 핵심 | 수량의 기준 |
|---|---|---|
| 분산 락 + DB | Redis를 **자물쇠**로 사용해서 요청을 한 줄로 세움 | DB `tb_coupon.current_quantity` |
| Redis 수량 | Redis를 **계산기**로 사용해서 `DECR`로 수량을 바로 차감 | Redis `coupon:stock:{couponId}` |

---

## 기술 스택

| 구분 | 사용 기술 |
|---|---|
| Language | Java 17 |
| Framework | Spring Boot 3.5.7, Spring Data JPA, Spring AOP |
| DB | MySQL 8 |
| Cache / Lock | Redis 7.2 (Docker), Redisson 3.27.0, Spring Data Redis (Lettuce) |
| Test | JUnit 5, AssertJ |

---

## 실행 방법

```bash
# 1. Redis 실행
docker-compose up -d

# 2. MySQL 에 스키마 생성 (application.yml 의 url 과 이름을 맞춤)
CREATE DATABASE redis;

# 3. 테스트 실행 (Gradle 사용 시 -parameters 옵션이 자동 적용됨)
./gradlew test --tests "*CouponIssueConcurrencyTest"
```

> Eclipse 에서 JUnit 을 직접 실행한다면
> `Preferences > Java > Compiler > Store information about method parameters (usable via reflection)` 를 체크해야 합니다.
> 자세한 내용은 [트러블슈팅](docs/11-troubleshooting.md#1-parameternames-is-null) 참고

---

## 패키지 구조

```
com.example.demo
├─ domain
│  ├─ coupon
│  │  ├─ controller   CouponController
│  │  ├─ dto          CouponIssueRequestDto, CouponSaveRequestDto
│  │  ├─ entity       CouponEntity, CouponIssueEntity(발급 이력)
│  │  ├─ facade       CouponIssueFacade           ← 분산 락을 거는 곳
│  │  ├─ repository   CouponRepository, CouponIssueRepository
│  │  └─ service      CouponService(락 + DB), CouponRedisIssueService(Redis 수량)
│  ├─ order           주문 (상품 여러 개 → MultiLock)
│  ├─ product         상품 등록, 조회수(Redis INCR)
│  ├─ stock           재고
│  └─ user            회원 저장, 회원 캐시(RedisTemplate)
└─ global
   ├─ config          RedisConfig (RedisTemplate, RedissonClient 빈 생성)
   ├─ exception       GlobalExceptionHandler
   ├─ lock            DistributedLock, DistributedLockAspect, RedisLockManager,
   │                  CustomSpringELParser, LockAcquisitionFailedException
   └─ utils           RedisUtil (RedisTemplate 래퍼)
```

---

## 문서 (docs)

### 1. 기본 개념
| 문서 | 내용 |
|---|---|
| [01. Redis 기본 개념](docs/01-redis-basics.md) | Redis란, 왜 빠른가, 원자성, RedisTemplate vs RedissonClient |
| [02. 스프링 빈 등록 어노테이션](docs/02-spring-bean-annotations.md) | `@Configuration` / `@Bean` / `@Component` / `@Aspect` 차이 |
| [03. AOP](docs/03-aop.md) | Aspect, Advice, Pointcut, JoinPoint, 프록시, `proceed()` |

### 2. 프로젝트 구조
| 문서 | 내용 |
|---|---|
| [04. Redis 관련 클래스 역할](docs/04-redis-classes.md) | RedisConfig, RedisUtil, RedisLockManager, DistributedLockAspect, CustomSpringELParser |

### 3. 쿠폰 발급 두 가지 방식
| 문서 | 내용 |
|---|---|
| [05. 분산 락 + DB 발급 흐름](docs/05-lock-db-issue-flow.md) | `@DistributedLock` → SpEL → 락 키 → tryLock → 비즈니스 로직 → 해제 |
| [06. MultiLock 과 교착 상태](docs/06-multilock.md) | getLock / getMultiLock / tryLock, 키 정렬 이유 |
| [07. Redis 수량(DECR) 발급 흐름](docs/07-redis-counter-issue-flow.md) | initStock → DECR → 이력 저장 → 실패 시 INCR 되돌림 |
| [08. 두 방식 비교와 선택 기준](docs/08-lock-vs-redis.md) | 쓰임새, 장단점, 실무 조합 |
| [09. 중복 발급 방지](docs/09-duplicate-issue-prevention.md) | 발급 이력 테이블, 유니크 제약, 연타 방지(SETNX) |

### 4. 테스트 / 운영
| 문서 | 내용 |
|---|---|
| [10. 테스트 구성](docs/10-tests.md) | 단계별 테스트 파일, 동시성 테스트 구조, `@Order` |
| [11. 트러블슈팅](docs/11-troubleshooting.md) | 실제로 겪은 오류와 해결 방법 |
| [12. 자주 헷갈리는 포인트](docs/12-faq.md) | 학습하면서 헷갈렸던 개념 정리 |
| [13. 알려진 이슈와 TODO](docs/13-known-issues-todo.md) | 남은 문제, 다음 리팩토링 계획 |
