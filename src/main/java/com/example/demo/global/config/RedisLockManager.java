package com.example.demo.global.config;

import org.redisson.api.RLock;
import org.redisson.api.RedissonClient;
import org.springframework.stereotype.Component;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

@Slf4j
@Component
@RequiredArgsConstructor
public class RedisLockManager {

    private final RedissonClient redissonClient;

    // Aspect에서 호출: Redisson의 RLock 객체를 반환
    public RLock getLock(String key) {
        RLock lock = redissonClient.getLock(key);
        return lock;
    }

    // 여러 락을 하나로 묶는 MultiLock 생성
    public RLock getMultiLock(RLock[] locks) {
        RLock multiLock = redissonClient.getMultiLock(locks);
        return multiLock;
    }

    // 락 해제
    public void unlock(RLock lock) {
        if (lock == null) {
            return;
        }

        try {
            // MultiLock은 isHeldByCurrentThread()를 지원하지 않기 때문에 바로 unlock() 호출
            // (Aspect에서 락을 획득한 경우에만 이 메서드를 호출함)
            lock.unlock();
        } catch (IllegalMonitorStateException e) {
            // leaseTime이 지나 락이 이미 자동 해제된 경우
            // -> 트랜잭션이 leaseTime보다 오래 걸렸다는 뜻이므로 leaseTime을 늘려야 함
            log.warn("이미 해제된 락입니다. leaseTime 설정을 확인하세요. {}", e.getMessage());
        }
    }
}
