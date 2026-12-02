package com.example.demo.domain.coupon.service;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;

import com.example.demo.domain.coupon.entity.CouponIssueEntity;
import com.example.demo.domain.coupon.repository.CouponIssueRepository;
import com.example.demo.global.utils.RedisUtil;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

// 분산 락 없이 Redis 원자적 감소(DECR)만으로 선착순 발급
// 기존 방식(CouponIssueFacade + CouponService : 분산 락 + DB 차감)과 비교하기 위한 클래스
//
// 주의
// 1. 발급 시작 전에 initStock() 으로 Redis에 수량을 올려둬야 함
//    (키가 없는 상태에서 DECR 하면 Redis가 0에서 시작해서 -1 이 됨)
// 2. DB의 tb_coupon.current_quantity 는 줄지 않음 (Redis 수량만 관리)
@Slf4j
@Service
@RequiredArgsConstructor
public class CouponRedisIssueService {

    private final RedisUtil redisUtil;
    private final CouponIssueRepository couponIssueRepository;

    // 쿠폰 수량을 Redis에 올려두기
    public void initStock(Long couponId, int quantity) {
        String stockKey = createStockKey(couponId);
        redisUtil.set(stockKey, quantity, 0);
    }

    // Redis에 남은 수량 조회
    public Long getStock(Long couponId) {
        String stockKey = createStockKey(couponId);
        Object value = redisUtil.get(stockKey);

        Long stock = null;
        if (value != null) {
            stock = Long.valueOf(String.valueOf(value));
        }
        return stock;
    }

    // Redis 수량 키 삭제 (테스트 정리용)
    public void deleteStock(Long couponId) {
        String stockKey = createStockKey(couponId);
        redisUtil.delete(stockKey);
    }

    public void issueByRedis(Long couponId, Long userId) {
        String stockKey = createStockKey(couponId);

        // 1. Redis 수량 차감 (Redis가 명령을 하나씩 처리하므로 락 없이도 정확함)
        Long remain = redisUtil.decrement(stockKey, 1);
        if (remain < 0) {
            redisUtil.increment(stockKey, 1); // 0 아래로 내려간 만큼 되돌림
            throw new IllegalStateException("남은 쿠폰 수량이 없습니다.");
        }

        // 2. 수량 차감에 성공한 요청만 발급 이력 저장
        CouponIssueEntity couponIssueEntity = CouponIssueEntity.builder()
                .couponId(couponId)
                .userId(userId)
                .build();

        try {
            couponIssueRepository.save(couponIssueEntity);
        } catch (DataIntegrityViolationException e) {
            // 같은 유저가 이미 받은 경우: DB 유니크 제약(coupon_id + user_id)에 걸림
            redisUtil.increment(stockKey, 1); // 차감했던 수량 되돌림
            throw new IllegalStateException("이미 발급받은 쿠폰입니다. (유저 ID: " + userId + ")");
        }

        log.info("Redis 방식 발급 완료 - couponId: {}, userId: {}, 남은 수량: {}", couponId, userId, remain);
    }

    private String createStockKey(Long couponId) {
        String key = "coupon:stock:" + couponId;
        return key;
    }
}