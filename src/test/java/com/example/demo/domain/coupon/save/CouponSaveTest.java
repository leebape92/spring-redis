package com.example.demo.domain.coupon.save;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDateTime;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import com.example.demo.domain.coupon.dto.CouponSaveRequestDto;
import com.example.demo.domain.coupon.entity.CouponEntity;
import com.example.demo.domain.coupon.service.CouponService;

import lombok.extern.slf4j.Slf4j;

/**
 * [2단계] 쿠폰 생성 테스트
 *
 * 확인하는 것
 * - 쿠폰을 등록하면 DB에 저장되고, 입력한 이름/수량으로 조회되는지
 *
 * 실행 전 준비: MySQL(localhost:3306/test)
 * 주의: 실제 DB에 저장되고 지우지 않음 (index.html 로 발급 테스트할 쿠폰을 만들 때 사용)
 */
@Slf4j
@SpringBootTest
class CouponSaveTest {

    @Autowired
    private CouponService couponService;

    @Test
    @DisplayName("쿠폰 등록")
    void couponSave() {
        // given : id는 DB가 생성하게 두어야 하므로 builder에서 제외
        CouponSaveRequestDto couponSaveRequestDto = CouponSaveRequestDto.builder()
                .couponName("신규 가입 10% 할인권")
                .discountRate(10.0)
                .totalQuantity(100)
                .currentQuantity(100)
                .startDate(LocalDateTime.now())
                .endDate(LocalDateTime.now().plusDays(30))
                .build();

        // when
        Long couponId = couponService.saveCoupon(couponSaveRequestDto);

        // then
        CouponEntity savedCoupon = couponService.getCoupon(couponId);
        log.info("=== 등록된 쿠폰: {} ===", savedCoupon);

        assertThat(savedCoupon.getCouponName()).isEqualTo("신규 가입 10% 할인권");
        assertThat(savedCoupon.getCurrentQuantity()).isEqualTo(100);
    }
}
