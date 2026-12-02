# 03. AOP (관점 지향 프로그래밍)

## AOP란?

여러 메서드에 **공통으로 들어가는 코드**를 따로 빼서, 필요한 곳에 **자동으로 끼워 넣는** 방식입니다.

락 코드를 쿠폰, 주문, 회원 메서드마다 직접 쓰면 중복이 생기고 비즈니스 로직이 묻힙니다.
락 코드는 `DistributedLockAspect` 한 곳에만 작성하고, `@DistributedLock` 이 붙은 메서드가 호출될 때 스프링이 자동으로 실행합니다.

```java
// 비즈니스 코드에는 락 코드가 한 줄도 없음
@DistributedLock(keyPrefix = "COUPON", key = "#couponIssueRequestDto.couponId", waitTime = 10, leaseTime = 3)
public void issueCoupon(CouponIssueRequestDto couponIssueRequestDto) {
    couponService.couponIssue(...);
}
```

---

## 용어

| 용어 | 의미 | 이 프로젝트 |
|---|---|---|
| **Aspect** | 공통 기능을 모아 둔 클래스 | `DistributedLockAspect` |
| **Advice** | 실제로 끼워 넣는 코드 + 실행 시점 | `@Around` 가 붙은 `lock()` 메서드 |
| **Pointcut** | 어디에 적용할지 정하는 조건 | `@annotation(distributedLock)` |
| **JoinPoint** | 적용되는 실제 메서드 (실행 지점) | `ProceedingJoinPoint` → `proceed()` 로 실행 |

### Advice 종류

| 어노테이션 | 실행 시점 |
|---|---|
| `@Before` | 메서드 실행 전 |
| `@After` | 메서드 실행 후 (성공/실패 무관) |
| `@AfterReturning` | 정상 종료 후 |
| `@AfterThrowing` | 예외 발생 후 |
| `@Around` | **실행 전후 모두** (실행 여부도 결정 가능) |

락은 **실행 전에 잠그고, 실행 후에 풀어야** 하므로 `@Around` 를 씁니다.

---

## 직접 만든 어노테이션: @DistributedLock

```java
@Target(ElementType.METHOD)            // 메서드에만 붙일 수 있음
@Retention(RetentionPolicy.RUNTIME)    // 실행 중에도 어노테이션 정보가 남아 있어야 AOP가 찾을 수 있음
public @interface DistributedLock {
    String key();                                   // 락 키 (SpEL). 단일 값 또는 List
    String keyPrefix() default "";                  // 도메인 구분용 접두사 (COUPON, STOCK, USER)
    TimeUnit timeUnit() default TimeUnit.SECONDS;
    long waitTime() default 5L;                     // 락이 선점되어 있으면 최대 얼마나 기다릴지
    long leaseTime() default 3L;                    // 락을 획득한 뒤 최대 몇 초 동안 가지고 있을지
}
```

> `@interface` 는 인터페이스가 아니라 **어노테이션 정의**입니다.
> `RetentionPolicy.RUNTIME` 이 아니면 컴파일 후 정보가 사라져서 AOP가 감지하지 못합니다.

---

## Pointcut 이 어노테이션을 감지하는 방법

```java
@Around("@annotation(distributedLock)")
public Object lock(ProceedingJoinPoint joinPoint, DistributedLock distributedLock) throws Throwable {
```

1. `@annotation(distributedLock)` 의 `distributedLock` 은 **변수 이름**입니다.
2. 같은 이름의 메서드 파라미터 `DistributedLock distributedLock` 을 찾습니다.
3. 그 파라미터의 **타입(`DistributedLock`)** 이 붙은 메서드를 대상으로 삼습니다.
4. 덕분에 `distributedLock.key()`, `distributedLock.waitTime()` 처럼 어노테이션 값을 바로 꺼내 쓸 수 있습니다.

---

## 프록시: AOP가 동작하는 원리

`@Autowired CouponIssueFacade couponIssueFacade` 에 주입되는 것은 **진짜 Facade가 아니라 스프링이 만든 프록시(가짜 객체)** 입니다.

```
테스트 코드
  couponIssueFacade.issueCoupon(requestDto)
        │
        ▼
① 프록시 (Spring 이 만든 가짜 CouponIssueFacade)
  - 인자 requestDto 를 받아서 ProceedingJoinPoint 에 담음
        │
        ▼
② DistributedLockAspect.lock(joinPoint, distributedLock)
  - joinPoint.getArgs() → [requestDto]   (SpEL 로 couponId 만 "읽음")
  - 락 획득
  - joinPoint.proceed()
        │
        ▼
③ 진짜 CouponIssueFacade.issueCoupon(requestDto)
  - 처음 넘어온 "그" requestDto 가 그대로 전달됨
```

### proceed() 에 데이터가 다시 담기는 이유

**다시 담기는 것이 아니라 처음부터 같은 객체를 들고 가는 것**입니다.

- 프록시가 받은 인자 배열을 `ProceedingJoinPoint` 가 보관합니다.
- Aspect 는 `getArgs()` 로 인자를 **읽기만** 합니다 (SpEL 로 `getCouponId()` 호출).
- `proceed()` 는 보관해 둔 인자 배열로 진짜 메서드를 호출합니다. (리플렉션 `method.invoke(target, args)` 와 같음)
- 자바는 객체를 **참조**로 넘기므로, 모든 단계의 `requestDto` 는 메모리상 **같은 객체 하나**를 가리킵니다.

```java
Object result = joinPoint.proceed();         // 원래 인자 그대로
Object result = joinPoint.proceed(newArgs);  // 인자를 바꿔서 호출할 수도 있음
```

---

## 주의: 같은 클래스 안에서 호출하면 AOP가 동작하지 않음

```java
public class CouponIssueFacade {
    public void a() {
        issueCoupon(dto);   // this.issueCoupon() → 프록시를 거치지 않음 → 락 안 걸림
    }

    @DistributedLock(...)
    public void issueCoupon(...) { }
}
```

AOP는 **프록시를 통해 호출될 때만** 동작합니다. `@Transactional` 도 같은 원리입니다.
그래서 락(Facade)과 트랜잭션(Service)을 **서로 다른 클래스**로 나눴습니다.
→ [05. 분산 락 + DB 발급 흐름](05-lock-db-issue-flow.md#facade-를-따로-두는-이유)
