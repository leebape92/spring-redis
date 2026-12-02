# 01. Redis 기본 개념

## Redis란?

**Redis(REmote DIctionary Server)** 는 데이터를 **메모리(RAM)** 에 저장하는 **키-값(Key-Value) 저장소**입니다.

Java의 `HashMap`이 별도 서버로 떨어져 나와 있고, 여러 애플리케이션이 네트워크로 같이 쓴다고 생각하면 이해하기 쉽습니다.

```
[앱 서버 A] ──┐
              ├──► [Redis 서버]  "coupon:stock:4" → 100
[앱 서버 B] ──┘                  "user:5"         → {"id":5,"name":"홍길동"}
```

---

## 왜 빠른가?

### ① 메모리에 저장
MySQL 같은 DB는 디스크에 저장하지만 Redis는 RAM에 저장합니다.
메모리 접근은 디스크보다 훨씬 빨라서 보통 1ms 이내로 응답합니다.

### ② 명령을 한 번에 하나씩 처리 (싱글 스레드)
Redis는 명령을 **순서대로 하나씩** 실행합니다.
그래서 명령 하나는 중간에 다른 명령이 끼어들 수 없는 **원자적(atomic)** 동작이 됩니다.

> Redis 6 이후로 네트워크 입출력은 여러 스레드로 처리할 수 있지만, **명령 실행 자체는 여전히 하나씩** 처리됩니다.

이 특성 때문에 **동시성 문제를 풀 때 자주 사용**합니다.

| 상황 | DB만 쓸 때 | Redis를 쓸 때 |
|---|---|---|
| 100명이 동시에 수량 100 을 읽고 1씩 빼기 | 둘이 동시에 100을 읽고 둘 다 99로 저장 → **갱신 손실** | `DECR` 은 읽기+빼기+저장이 한 번에 처리 → 정확히 0 |

---

## 이 프로젝트에서 Redis를 쓰는 세 가지 용도

| 용도 | 사용 클래스 | 예 |
|---|---|---|
| **분산 락** (자물쇠) | `RedissonClient` → `RedisLockManager` | `COUPON:4` 키로 쿠폰 발급을 한 줄로 세움 |
| **수량 관리** (계산기) | `RedisTemplate` → `RedisUtil.decrement` | `coupon:stock:4` 를 DECR 로 차감 |
| **캐시** (빠른 저장소) | `RedisTemplate` → `RedisUtil.set/get` | `user:5` 에 회원 정보 5분 저장 |

같은 Redis 서버를 쓰지만 **키 이름**으로 용도가 구분됩니다.

---

## Redis 클라이언트 두 가지: RedisTemplate vs RedissonClient

`RedisConfig` 에서 두 개의 빈을 만듭니다.

| | `RedisTemplate` | `RedissonClient` |
|---|---|---|
| 제공 | Spring Data Redis (내부 연결: Lettuce) | Redisson 라이브러리 (내부 연결: Netty) |
| 용도 | 값 저장, 조회, 증감 (캐시, 수량) | 분산 락, MultiLock 같은 고수준 기능 |
| 이 프로젝트에서 | `RedisUtil` 이 감싸서 사용 | `RedisLockManager` 가 감싸서 사용 |
| 연결 시점 | 실제 명령을 보낼 때 | **빈이 생성되는 순간** (앱 시작 시) |

> `Redisson.create(config)` 는 생성 즉시 Redis에 연결합니다.
> 그래서 `@SpringBootTest` 를 쓰는 테스트는 Redis를 안 쓰더라도 **Redis가 꺼져 있으면 시작 단계에서 실패**합니다.

---

## RedisTemplate 이 값을 저장하는 과정

`redisUtil.set("coupon:stock:4", 100, 0)` 을 호출하면

1. **커넥션 얻기**: `RedisConnectionFactory` (Spring Boot 기본은 Lettuce)
2. **직렬화**: `RedisConfig` 에 정한 규칙대로 변환
   - key → `StringRedisSerializer` → `"coupon:stock:4"`
   - value → `GenericJackson2JsonRedisSerializer` → `100`
3. **네트워크 전송**: Redis 프로토콜(RESP)로 TCP 전송
4. **Redis 서버**: `SET` 실행 → 메모리에 저장 → `+OK` 응답

> 직렬화 설정이 없으면 Java 기본 직렬화가 적용되어 Redis에 `\xac\xed\x00...` 같은 깨진 바이트로 저장됩니다.

---

## 자주 쓰는 명령어

| 명령 | 의미 | RedisUtil 메서드 |
|---|---|---|
| `SET key value [EX 초]` | 저장 (만료 시간 선택) | `set` |
| `GET key` | 조회 | `get` |
| `DEL key` | 삭제 | `delete` |
| `EXISTS key` | 존재 여부 | `hasKey` |
| `INCR` / `INCRBY key n` | n 증가 후 결과 반환 (원자적) | `increment` |
| `DECR` / `DECRBY key n` | n 감소 후 결과 반환 (원자적) | `decrement` |
| `EXPIRE key 초` | 만료 시간 설정 | `expire` |
| `SET key value NX EX 초` | **없을 때만** 저장 (SETNX) | `setIfAbsent` |

> 키가 없는 상태에서 `DECR` 을 하면 Redis는 0에서 시작해 `-1` 을 만듭니다.
> 그래서 Redis 수량 방식은 반드시 `initStock` 으로 수량을 먼저 올려둬야 합니다.

---

## 분산 락이란?

여러 서버(또는 스레드)가 **같은 자원에 동시에 접근할 때, 한 번에 하나의 작업만** 수행하도록 제어하는 방법입니다.

- Java의 `synchronized` 는 **서버 한 대 안에서만** 동작합니다.
- 락 정보를 **Redis에 저장**하면, 서버가 여러 대여도 모두 같은 락을 보게 됩니다. 그래서 "분산" 락이라고 부릅니다.

```
[앱 서버 A]                          [Redis 서버]
RedissonClient ── "COUPON:4 잠가줘" ──►  COUPON:4 = { "A서버ID:스레드13" : 1 }  (3초 후 만료)
                                         ▲
[앱 서버 B]                               │
RedissonClient ── "COUPON:4 잠가줘" ──────┘  → 이미 있음 → 대기
```

> **락을 획득한다 = 해당 자원에 대한 처리 우선권을 얻는다**

자세한 흐름은 [05. 분산 락 + DB 발급 흐름](05-lock-db-issue-flow.md) 참고
