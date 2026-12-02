# 11. 트러블슈팅

실제로 겪은 오류와 해결 방법입니다.

---

## 1. "parameterNames" is null

### 증상
```
발급 실패 userId 13: Cannot read the array length because "parameterNames" is null
=== [Then] 요청 100건 -> 성공 0건, 실패 100건, 남은 수량 100개 ===
```
락을 잡기도 전에 모든 요청이 실패합니다. 로그에 `락 획득 시도` 가 한 줄도 없습니다.

### 원인
락 키 `#couponIssueRequestDto.couponId` 는 **파라미터 이름**으로 값을 찾습니다.
자바는 기본적으로 컴파일할 때 파라미터 이름을 지우므로(`arg0`), `-parameters` 옵션이 있어야 이름이 남습니다.

| 빌드 방식 | `-parameters` |
|---|---|
| Gradle (Spring Boot 플러그인) | 자동 적용 |
| Eclipse 자체 컴파일러 | **설정을 켜야 함** (새 워크스페이스는 기본값 꺼짐) |

### 해결
1. `Window → Preferences → Java → Compiler`
2. `Classfile Generation` 의 마지막 항목 **"Store information about method parameters (usable via reflection)"** 체크
3. `Apply and Close` → `Project → Clean...`

또는 Gradle 로 테스트 실행: `./gradlew test --tests "*CouponIssueConcurrencyTest"`

> `CustomSpringELParser` 에서 `parameterNames == null` 이면 원인과 해결 방법을 담은 메시지로 예외를 던지도록 보강했습니다.

---

## 2. ConflictingBeanDefinitionException (빈 이름 충돌)

### 증상
```
Annotation-specified bean name 'distributedLockAspect' for bean class [...global.redis.DistributedLockAspect]
conflicts with existing, non-compatible bean definition of same name and class [...global.aop.DistributedLockAspect]
```

### 원인
같은 이름의 클래스가 **다른 패키지에 두 개** 있었습니다. 스프링은 클래스 이름 첫 글자를 소문자로 바꿔 빈 이름을 만들기 때문에 충돌합니다.

### 해결
- 소스 폴더에 옛 패키지가 남아 있으면 삭제
- 소스는 없는데 오류가 나면 **예전에 컴파일된 `.class`** 가 남은 것
  1. `bin`, `build` 폴더 삭제
  2. `Project → Clean...`
  3. Gradle → Refresh Gradle Project

> 패키지를 옮긴 뒤에는 항상 Clean 까지 해야 합니다.

---

## 3. Redis 비밀번호 설정

### 상황
환경에 따라 Redis 비밀번호가 있을 수도, 없을 수도 있습니다. 빈 문자열로 `setPassword("")` 를 호출하면 인증 오류가 날 수 있습니다.

### 해결
```java
SingleServerConfig serverConfig = config.useSingleServer()
        .setAddress(address)
        .setDatabase(0);

if (password != null && !password.isEmpty()) {
    serverConfig.setPassword(password);
}
```

> `docker-compose.yml` 의 `--requirepass` 값과 `application.yml` 의 `spring.data.redis.password` 가 같아야 합니다.

---

## 4. @Order 를 붙였는데 순서가 그대로

### 원인
메서드에 `@Order` 만 붙이고 클래스에 `@TestMethodOrder` 가 없었습니다.

### 해결
```java
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class CouponEntityTest {
```
import 도 `org.junit.jupiter.api.Order` 인지 확인합니다. (Eclipse 자동 import 시 Spring 의 `@Order` 가 잡히는 경우가 있음)

---

## 5. 처음 넣은 데이터인데 ID 가 4

### 원인
MySQL `AUTO_INCREMENT` 는 **한 번 쓴 번호를 재사용하지 않습니다.**
- 이전에 넣었다가 지운 데이터
- 테스트가 만들고 삭제한 쿠폰 (`CouponIssueTest` 등)
- INSERT 실패나 롤백

### 확인 / 초기화
```sql
-- 다음 번호 확인
SELECT AUTO_INCREMENT FROM information_schema.tables
WHERE table_schema = 'redis' AND table_name = 'tb_coupon';

-- 데이터 삭제 + 번호 1부터 (데이터 모두 삭제됨)
TRUNCATE TABLE tb_coupon;
```

> ID 숫자에 의미를 두지 말고, 저장 시 반환받은 ID 를 사용합니다. (테스트도 `saveCoupon()` 반환값 사용)

---

## 6. 락 키에 접두사가 없음 (`:email`)

### 원인
`@DistributedLock` 의 `keyPrefix` 기본값이 `""` 이라, 접두사를 안 쓰면 키가 `:test@email.com` 처럼 만들어졌습니다.

### 해결
도메인마다 접두사를 지정합니다. (`COUPON`, `STOCK`, `USER`)

---

## 7. 락 획득 실패인데 200 OK

### 원인 (초기 코드)
락 획득에 실패하면 Aspect 가 `false` 를 반환했습니다.
- void 메서드 → 실패해도 컨트롤러가 200 OK 응답
- 반환 타입이 있는 메서드 → `ClassCastException`

### 해결
`LockAcquisitionFailedException` 을 던지고, `GlobalExceptionHandler` 에서 429 로 응답합니다.
