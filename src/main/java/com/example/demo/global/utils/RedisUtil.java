package com.example.demo.global.utils;

import java.util.concurrent.TimeUnit;

import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.stereotype.Component;

import lombok.RequiredArgsConstructor;

// RedisTemplate을 감싸서 자주 쓰는 기능만 제공하는 유틸
// key > user:1
// value > User(id=2, name=test21, age=21)
// RedisConfig 에서 지정한 직렬화 규칙을 따라서 저장
//   key   : StringRedisSerializer           > "user:1"
//   value : GenericJackson2JsonRedisSerializer > { "id":1, "name":"test", "age":11 }
@Component
@RequiredArgsConstructor
public class RedisUtil {

    private final RedisTemplate<String, Object> redisTemplate;

    // 1. 저장 (ttlSeconds가 0 이하면 만료 없이 저장)
    public void set(String key, Object value, long ttlSeconds) {
        if (ttlSeconds > 0) {
            redisTemplate.opsForValue().set(key, value, ttlSeconds, TimeUnit.SECONDS);
        } else {
            redisTemplate.opsForValue().set(key, value);
        }
    }

    // 2. 단건 조회
    public Object get(String key) {
        Object value = redisTemplate.opsForValue().get(key);
        return value;
    }

    // 3. 존재 여부
    public boolean hasKey(String key) {
        boolean exists = Boolean.TRUE.equals(redisTemplate.hasKey(key));
        return exists;
    }

    // 4. 원자적 감소 (재고/쿠폰)
    public Long decrement(String key, long delta) {
        Long result = redisTemplate.opsForValue().decrement(key, delta);
        return result;
    }

    // 5. 원자적 증가 (조회수/재고 복구)
    public Long increment(String key, long delta) {
        Long result = redisTemplate.opsForValue().increment(key, delta);
        return result;
    }

    // 6. 삭제
    public boolean delete(String key) {
        boolean deleted = Boolean.TRUE.equals(redisTemplate.delete(key));
        return deleted;
    }

    // 7. 유효시간 설정/갱신
    public boolean expire(String key, long ttlSeconds) {
        boolean updated = Boolean.TRUE.equals(redisTemplate.expire(key, ttlSeconds, TimeUnit.SECONDS));
        return updated;
    }
    
    public boolean setIfAbsent(String key, Object value, long ttlSeconds) {
        boolean saved = Boolean.TRUE.equals(
                redisTemplate.opsForValue().setIfAbsent(key, value, ttlSeconds, TimeUnit.SECONDS));
        return saved;
    }
    
}
