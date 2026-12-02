# 02. 스프링 빈 등록 어노테이션

`@Configuration`, `@Component`, `@Aspect` 는 모두 **스프링 빈으로 등록**된다는 점은 같지만,
**클래스의 용도**를 드러내는 역할이 다릅니다.

> `@AOP` 라는 어노테이션은 없습니다. AOP는 **개념(관점 지향 프로그래밍)** 이고,
> AOP 클래스임을 표시하는 어노테이션은 `@Aspect` 입니다.

---

## 한눈에 보기

| 어노테이션 | 붙이는 곳 | 용도 | 이 프로젝트 예 |
|---|---|---|---|
| `@Configuration` | 클래스 | **설정 클래스**. 안에서 `@Bean` 으로 빈을 직접 만들어 등록 | `RedisConfig` |
| `@Bean` | 메서드 | 메서드가 반환한 객체를 빈으로 등록. **외부 라이브러리 객체**를 등록할 때 사용 | `redisTemplate()`, `redissonClient()` |
| `@Component` | 클래스 | 내가 만든 클래스를 **그대로 빈으로 등록** (컴포넌트 스캔) | `RedisLockManager`, `RedisUtil`, Facade |
| `@Service` | 클래스 | `@Component` + "비즈니스 로직" 이라는 의미 | `CouponService` |
| `@Repository` | 클래스 | `@Component` + "DB 접근" 이라는 의미 (예외 변환) | JPA Repository 인터페이스는 생략 가능 |
| `@RestController` | 클래스 | `@Controller` + `@ResponseBody`. JSON 응답 API | `CouponController` |
| `@RestControllerAdvice` | 클래스 | 컨트롤러 전역 예외 처리 | `GlobalExceptionHandler` |
| `@Aspect` | 클래스 | **AOP 클래스** 표시. 단독으로는 빈 등록이 안 되므로 `@Component` 와 같이 사용 | `DistributedLockAspect` |

---

## @Configuration + @Bean vs @Component

### @Component: 내가 만든 클래스
```java
@Component
@RequiredArgsConstructor
public class RedisLockManager {
    private final RedissonClient redissonClient;
    ...
}
```
클래스 자체를 스프링이 생성합니다. 소스 코드를 수정할 수 있는 **내 클래스**에 씁니다.

### @Configuration + @Bean: 외부 라이브러리 객체
```java
@Configuration
public class RedisConfig {

    @Bean
    public RedissonClient redissonClient() {
        Config config = new Config();
        ...
        RedissonClient redissonClient = Redisson.create(config);
        return redissonClient;
    }
}
```
`RedissonClient` 는 Redisson 라이브러리 클래스라서 `@Component` 를 붙일 수 없습니다.
**어떻게 만들지(주소, 비밀번호, 직렬화 규칙)** 를 직접 정해야 할 때 `@Bean` 메서드로 만들어 등록합니다.

> `@Configuration` 클래스는 프록시로 감싸져서, 안에서 `@Bean` 메서드를 여러 번 호출해도 **같은 객체(싱글톤)** 가 반환됩니다.

---

## 정리 기준 (이 프로젝트)

| 질문 | 답 | 위치 |
|---|---|---|
| 외부 라이브러리 객체를 설정해서 등록하나? | `@Configuration` + `@Bean` | `global/config` |
| 내가 만든 공통 도구인가? | `@Component` | `global/lock`, `global/utils` |
| 비즈니스 로직인가? | `@Service` | `domain/*/service` |
| 여러 메서드 앞뒤에 공통 로직을 끼워 넣나? | `@Aspect` + `@Component` | `global/lock` |

AOP 동작 원리는 [03. AOP](03-aop.md) 참고
