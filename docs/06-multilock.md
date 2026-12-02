# 06. MultiLock 과 교착 상태(Deadlock)

관련 코드: `DistributedLockAspect.createLockKeys()`, `createMultiLock()` / 관련 테스트: `OrderSaveTest`

## 왜 락이 여러 개 필요한가

주문 하나에 상품이 여러 개면, **상품마다 재고 락**이 필요합니다.

```java
@DistributedLock(
        keyPrefix = "STOCK",
        key = "#orderCreateRequestDto.orderItemRequests.![productId]",   // → [3, 1]
        waitTime = 10,
        leaseTime = 5
)
public Long createOrder(OrderCreateRequestDto orderCreateRequestDto) {
```

`![productId]` 는 주문 상품 목록에서 `productId` 만 뽑아 List 로 만듭니다. → `[STOCK:1, STOCK:3]`

---

## getLock / getMultiLock / tryLock

**`getLock` 과 `getMultiLock` 은 잠그지 않습니다.** 자물쇠 객체를 준비할 뿐입니다.

| 단계 | 코드 | Redis 명령 전송 |
|---|---|---|
| 자물쇠 객체 준비 | `redissonClient.getLock("STOCK:1")` | ❌ |
| 여러 개를 하나로 묶기 | `redissonClient.getMultiLock(locks)` | ❌ |
| **실제 잠금** | `multiLock.tryLock(10, 5, SECONDS)` | ✅ |
| 해제 | `multiLock.unlock()` | ✅ |

```java
private RLock createMultiLock(List<String> lockKeys) {
    List<RLock> lockList = new ArrayList<>();
    for (String key : lockKeys) {
        RLock lock = redisLockManager.getLock(key);   // 1. 개별 자물쇠 준비
        lockList.add(lock);
    }
    RLock[] locks = lockList.toArray(new RLock[0]);
    RLock multiLock = redisLockManager.getMultiLock(locks);   // 2. 하나로 묶기
    return multiLock;
}
// 3. 실제 잠금은 Aspect 의 tryLock 한 줄
```

---

## MultiLock 으로 묶는 이유: 전부 잡거나, 하나도 안 잡거나

### MultiLock 없이 직접 잡는다면

```java
lock1.tryLock(...);   // STOCK:1 성공
lock3.tryLock(...);   // STOCK:3 실패
// → lock1 을 직접 풀어줘야 함 (안 풀면 남들이 STOCK:1 을 못 씀)
// → 상품이 5개면? 몇 번째까지 잡았는지 기억해서 그만큼 풀어야 함
```

### MultiLock 을 쓰면

| 상황 | MultiLock 동작 | 반환 |
|---|---|---|
| 모든 락 획득 | - | `true` → 나중에 `unlock()` 한 번으로 전부 해제 |
| 하나라도 실패 | 이미 잡은 락을 **내부에서 스스로 해제** | `false` → 우리 쪽에서 풀 락이 없음 |

---

## 키 정렬(Collections.sort)이 필요한 이유: 교착 상태 방지

```
주문 A: [STOCK:1, STOCK:3] 순서로 잡음 → STOCK:1 잡음, STOCK:3 기다림
주문 B: [STOCK:3, STOCK:1] 순서로 잡음 → STOCK:3 잡음, STOCK:1 기다림
→ 서로 상대가 가진 걸 기다림 = 교착 상태(Deadlock)
```

```java
if (keyBase instanceof List<?> keys) {
    for (Object key : keys) {
        lockKeys.add(prefix + ":" + String.valueOf(key));
    }
    Collections.sort(lockKeys);   // 모든 요청이 항상 STOCK:1 → STOCK:3 순서로 잡음
}
```

정렬해 두면 모든 요청이 **같은 순서**로 락을 잡으므로 서로 엇갈려 기다리는 상황이 생기지 않습니다.
(waitTime 이 있어서 영원히 멈추진 않지만, 둘 다 실패하는 일을 막아줍니다.)

> 문자열 정렬이므로 `STOCK:10` 이 `STOCK:2` 보다 앞에 옵니다. 순서가 "항상 같기만" 하면 되므로 문제없습니다.

---

## 쿠폰은 락이 하나인데 왜 MultiLock?

쿠폰은 `COUPON:4` 하나라서 MultiLock 이 꼭 필요하지는 않습니다.
**단일 / 다건을 같은 코드 한 줄로 처리**하려고 통일한 설계입니다.

대신 작은 비용이 있습니다.
- MultiLock 내부 처리가 조금 더 붙음
- MultiLock 은 `isHeldByCurrentThread()` 를 지원하지 않아서, "내가 잡은 락인지" 확인하지 못하고 바로 `unlock()` 을 호출하는 구조가 됨

→ 개선 아이디어: 키가 1개면 일반 락, 2개 이상이면 MultiLock ([13. TODO](13-known-issues-todo.md))
