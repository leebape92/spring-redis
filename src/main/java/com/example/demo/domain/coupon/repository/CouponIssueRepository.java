package com.example.demo.domain.coupon.repository;

import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;

import com.example.demo.domain.coupon.entity.CouponIssueEntity;

public interface CouponIssueRepository extends JpaRepository<CouponIssueEntity, Long> {

    // 해당 유저가 이 쿠폰을 이미 받았는지 확인
    // 메서드 이름 규칙으로 쿼리 자동 생성 : select ... where coupon_id = ? and user_id = ?
    boolean existsByCouponIdAndUserId(Long couponId, Long userId);

    // 쿠폰별 발급 이력 조회 (발급 건수 확인, 테스트 데이터 정리용)
    List<CouponIssueEntity> findByCouponId(Long couponId);

    // 쿠폰별 발급 건수
    long countByCouponId(Long couponId);
}
