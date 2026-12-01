package com.example.demo.global.annotation;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import java.util.concurrent.TimeUnit;

// Distribution 분산하다

@Target(ElementType.METHOD) // 메서드에만 붙일 수 있다는 뜻
@Retention(RetentionPolicy.RUNTIME) // Spring AOP가 애플리케이션이 실행되는 중에 "이 메서드에 @DistributedLock이 붙어 있나?"를 확인하고 락 로직을 끼워 넣어요.
public @interface DistributedLock {
    String key(); // 락을 식별하는 키 단일, 다건 처리가능하도록
    String keyPrefix() default ""; // 새로 추가: 락의 접두사 도메인 구분용
    TimeUnit timeUnit() default TimeUnit.SECONDS;
    long waitTime() default 5L;    // 락이 이미 선점되어 있다면, 내가 얼마나 기다릴지 결정
    long leaseTime() default 3L;   // 락을 획득한 후, 최대 몇 초 동안 가지고 있을지 정합니다.
}
