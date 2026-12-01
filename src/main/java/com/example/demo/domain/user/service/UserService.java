package com.example.demo.domain.user.service;

import org.springframework.stereotype.Service;

import com.example.demo.domain.user.entity.UserEntity;
import com.example.demo.domain.user.repository.UserRepository;
import com.example.demo.global.annotation.DistributedLock;
import com.example.demo.global.config.RedisUtil;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

@Slf4j
@Service
@RequiredArgsConstructor
public class UserService {

    private static final long CACHE_TTL = 300; // 5분

    private final UserRepository userRepository;
    private final RedisUtil redisUtil;

    // key = "#userEntity.email" 의 userEntity 는 saveUser 의 파라미터 변수명과 같아야 함
    // 같은 이메일로 동시에 가입 요청이 들어와도 하나만 저장되도록 이메일 기준으로 락
    @DistributedLock(keyPrefix = "USER", key = "#userEntity.email", waitTime = 3, leaseTime = 5)
    public UserEntity saveUser(UserEntity userEntity) {
        log.info("회원 저장 요청: {}", userEntity);

        // 1. 락을 잡은 상태에서 중복 여부 확인
        boolean exists = userRepository.existsByEmail(userEntity.getEmail());
        if (exists) {
            throw new IllegalStateException("이미 존재하는 사용자입니다. (" + userEntity.getEmail() + ")");
        }

        // 2. 존재하지 않을 때만 저장
        UserEntity savedUser = userRepository.save(userEntity);

        // 3. 캐시 갱신 : DB에 저장된 최신 데이터를 레디스에 복사해두는 역할
        //    key-value 저장 ex) set(키, 저장데이터, 유효시간(초))
        String cacheKey = createUserKey(savedUser.getId());
        redisUtil.set(cacheKey, savedUser, CACHE_TTL);

        Object cachedData = redisUtil.get(cacheKey);
        log.info("캐시 저장 확인 - key: {}, value: {}", cacheKey, cachedData);

        return savedUser;
    }

    private String createUserKey(Long userId) {
        String key = "user:" + userId;
        return key;
    }
}
