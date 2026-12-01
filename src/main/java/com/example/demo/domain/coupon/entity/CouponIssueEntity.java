package com.example.demo.domain.coupon.entity;

import java.time.LocalDateTime;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import lombok.AccessLevel;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.ToString;

// 쿠폰 발급 이력
// "어떤 유저가 어떤 쿠폰을 받았는지" 기록해서 중복 발급을 막음
//
// 중복 방지 2중 장치
// 1차 : CouponService 에서 발급 전에 이력 조회 (락 안에서 실행되므로 동시 요청도 안전)
// 2차 : DB 유니크 제약 (coupon_id + user_id) -> 코드 실수나 락 만료 같은 상황에서도 DB가 최종적으로 막아줌

@Entity
@Table(
        name = "tb_coupon_issue",
        // uniqueConstraints : 테이블에 걸 유니크 제약 조건 목록
        // @UniqueConstraint(...): 유니크 제약 조건 하나를 정의합니다.
        // name = "uk_coupon_issue_coupon_user": DB에 생성될 제약 조건의 이름입니다. 나중에 중복 오류가 발생했을 때 DB 에러 로그나 메시지에서 어떤 제약 조건이 위반됐는지 식별하기 쉽게 이름을 붙입니다.
        // columnNames = {"coupon_id", "user_id"}: 유니크 제약을 걸 DB 컬럼명 배열입니다. (엔티티의 자바 필드명이 아니라 실제 테이블 컬럼명 기준입니다.)
        uniqueConstraints = {	
                @UniqueConstraint(name = "uk_coupon_issue_coupon_user", columnNames = {"coupon_id", "user_id"})
        }
)
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@ToString
public class CouponIssueEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "coupon_issue_id")
    private Long couponIssueId;

    @Column(name = "coupon_id", nullable = false)
    private Long couponId;

    @Column(name = "user_id", nullable = false)
    private Long userId;

    @Column(name = "issued_at", nullable = false)
    private LocalDateTime issuedAt; // 발급 시각

    @Builder
    public CouponIssueEntity(Long couponId, Long userId) {
        this.couponId = couponId;
        this.userId = userId;
        this.issuedAt = LocalDateTime.now();
    }
}
