package com.example.demo.domain.coupon;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;

import com.example.demo.domain.coupon.entity.CouponEntity;

import lombok.extern.slf4j.Slf4j;

/**
 * [1단계] 쿠폰 엔티티 차감 로직 테스트 (단위 테스트)
 *
 * 확인하는 것
 * - decreaseQuantity() 를 호출하면 수량이 1 줄어드는지
 * - 수량이 0일 때는 예외가 발생하는지
 *
 * 스프링/DB/Redis 없이 자바 객체만으로 실행되므로 가장 빠르고, 아무 준비 없이 바로 실행 가능
 */
@Slf4j
@TestMethodOrder(MethodOrderer.OrderAnnotation.class) // @Order 적용하기 위해서 선언
class CouponEntityTest {

    @Test
    @Order(1)
    @DisplayName("쿠폰 차감 성공 테스트")
    void decrease_success() {
        // given (쿠폰 생성)
        int initialQuantity = 10;

        CouponEntity coupon = CouponEntity.builder()
                .currentQuantity(initialQuantity)
                .build();
        log.info("=== [Given] 초기 쿠폰 생성: 수량 {}개 ===", coupon.getCurrentQuantity());

        // when (차감)
        coupon.decreaseQuantity();

        // then (검증)
        log.info("=== [Then] 차감 후 남은 수량: {}개 ===", coupon.getCurrentQuantity());
        assertThat(coupon.getCurrentQuantity()).isEqualTo(initialQuantity - 1);
    }

    @Test
    @Order(2)
    @DisplayName("수량이 0일 때 차감하면 예외가 발생하고 수량은 그대로다")
    void decrease_fail() {
        // given
        CouponEntity coupon = CouponEntity.builder()
                .currentQuantity(0)
                .build();
        log.info("=== [Given] 수량 0인 쿠폰 생성 완료 ===");

        // when (람다 대신 try-catch로 예외를 받아서 검증)
        IllegalStateException exception = null;
        try {
            coupon.decreaseQuantity();
        } catch (IllegalStateException e) {
            log.info("=== [When] 발생한 에러 메시지: {} ===", e.getMessage());
            exception = e;
        }

        // then
        assertThat(exception).isNotNull();
        assertThat(exception.getMessage()).contains("남은 쿠폰 수량이 없습니다");
        assertThat(coupon.getCurrentQuantity()).isZero();
    }
}
