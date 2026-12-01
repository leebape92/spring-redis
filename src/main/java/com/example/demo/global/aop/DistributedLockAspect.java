package com.example.demo.global.aop;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.annotation.Around;
import org.aspectj.lang.annotation.Aspect;
import org.aspectj.lang.reflect.MethodSignature;
import org.redisson.api.RLock;
import org.springframework.stereotype.Component;

import com.example.demo.global.annotation.DistributedLock;
import com.example.demo.global.config.RedisLockManager;
import com.example.demo.global.exception.LockAcquisitionFailedException;
import com.example.demo.global.util.CustomSpringELParser;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

// @Aspect : 스프링에게 해당 클래스는 비즈니스 로직이 아니라, 여러 도메인(User, Order 등)에 흩어져서 반복 실행될 공통 기능이라고 알려주는 역할
//           어노테이션이 있어야 스프링이 이 클래스 안에 있는 코드들을 다른 메서드 실행 전/후에 끼워 넣을 준비를 함
// @Component : 스프링 빈으로 등록

// @DistributedLock가 명시되어있는 메서드가 실행될 때, 실행을 가로채서 앞뒤로 락 로직을 끼워넣음
// DistributedLockAspect / RedisLockManager 는 "도구"
// 유저 락, 상품 락, 주문 락 등 어떤 도메인이든 "락이 필요할 때" 가져다 쓰는 공통 인프라 로직

// 감지 프로세스
// 1. 2번째 인자 DistributedLock distributedLock 확인
// 2. @Around("@annotation(distributedLock)") 과 변수명 일치하는지 확인
// 3. DistributedLock 어노테이션 타입 기준으로 감지

// ProceedingJoinPoint : 가로챈 메서드의 실행 권한을 쥐고 있는 AOP 핵심 인터페이스

@Slf4j
@Aspect
@Component
@RequiredArgsConstructor
public class DistributedLockAspect {

    private final RedisLockManager redisLockManager;

    @Around("@annotation(distributedLock)")
    public Object lock(ProceedingJoinPoint joinPoint, DistributedLock distributedLock) throws Throwable {
    	log.info("joinPoint: {}", joinPoint);
    	log.info("distributedLock: {}", distributedLock);
        MethodSignature signature = (MethodSignature) joinPoint.getSignature();
        
        // 1. SpEL을 통해 키 기반 값 획득 (단일 값 혹은 List)
        Object keyBase = CustomSpringELParser.getDynamicValue(
                signature.getParameterNames(), joinPoint.getArgs(), distributedLock.key());
        log.info("keyBase: {}", keyBase);
        
        // 2. 락 키 목록 생성 (ex. COUPON:1 / STOCK:1, STOCK:3)
        List<String> lockKeys = createLockKeys(distributedLock.keyPrefix(), keyBase);
        log.info("락 획득 시도: {}", lockKeys);

        // 3. MultiLock 생성
        RLock multiLock = createMultiLock(lockKeys);

        boolean acquired = false;
        try {
            // 4. 모든 락 획득 시도 (true:락획득, false:대기시간 초과)
            acquired = multiLock.tryLock(
                    distributedLock.waitTime(), distributedLock.leaseTime(), distributedLock.timeUnit());

            if (!acquired) {
                throw new LockAcquisitionFailedException("요청이 많아 처리하지 못했습니다. 잠시 후 다시 시도해주세요. " + lockKeys);
            }

            // 5. 비즈니스 로직 실행 (트랜잭션 시작 -> 커밋까지 이 안에서 끝남)
            Object result = joinPoint.proceed();
            return result;

        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new LockAcquisitionFailedException("락 획득 중 인터럽트 발생 " + lockKeys);

        } finally {
            // 6. 락을 획득한 경우에만 해제 (획득 못 한 락을 해제하려고 하면 예외 발생)
            if (acquired) {
                redisLockManager.unlock(multiLock);
                log.info("락 해제: {}", lockKeys);
            }
        }
    }

    private List<String> createLockKeys(String prefix, Object keyBase) {
        List<String> lockKeys = new ArrayList<>();

        if (keyBase instanceof List<?> keys) {
            for (Object key : keys) {
                // String.valueOf()를 사용하면 숫자형 ID도 안전하게 문자열로 바뀜
                lockKeys.add(prefix + ":" + String.valueOf(key));
            }
            // 여러 락을 잡을 때는 항상 같은 순서로 잡아야 교착 상태(Deadlock)를 막을 수 있음
            Collections.sort(lockKeys);
        } else {
            lockKeys.add(prefix + ":" + String.valueOf(keyBase));
        }

        return lockKeys;
    }

    private RLock createMultiLock(List<String> lockKeys) {
        List<RLock> lockList = new ArrayList<>();
        for (String key : lockKeys) {
            RLock lock = redisLockManager.getLock(key);
            lockList.add(lock);
        }

        // Redisson MultiLock은 배열(RLock[])을 받음
        RLock[] locks = lockList.toArray(new RLock[0]);

        RLock multiLock = redisLockManager.getMultiLock(locks);
        return multiLock;
    }
}
