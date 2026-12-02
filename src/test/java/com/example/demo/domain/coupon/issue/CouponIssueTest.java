package com.example.demo.domain.coupon.issue;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDateTime;
import java.util.List;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import com.example.demo.domain.coupon.dto.CouponIssueRequestDto;
import com.example.demo.domain.coupon.dto.CouponSaveRequestDto;
import com.example.demo.domain.coupon.entity.CouponEntity;
import com.example.demo.domain.coupon.entity.CouponIssueEntity;
import com.example.demo.domain.coupon.repository.CouponIssueRepository;
import com.example.demo.domain.coupon.repository.CouponRepository;
import com.example.demo.domain.coupon.facade.CouponIssueFacade;
import com.example.demo.domain.coupon.service.CouponService;

import jakarta.persistence.EntityNotFoundException;
import lombok.extern.slf4j.Slf4j;

/**
 * [3단계] 쿠폰 발급 테스트 (한 명씩 순서대로 요청)
 *
 * 확인하는 것
 * - 발급하면 수량이 1 차감되고 발급 이력이 남는지
 * - 같은 유저가 같은 쿠폰을 두 번 받을 수 없는지 (중복 발급 방지)
 * - 수량이 다 떨어진 쿠폰은 발급이 막히는지
 * - 없는 쿠폰 ID로 요청하면 에러가 나는지
 *
 * 동시에 여러 명이 요청하는 경우는 CouponIssueConcurrencyTest 에서 확인
 *
 * 실행 전 준비: MySQL(localhost:3306/test), Redis(docker-compose up -d)
 * 각 테스트가 자기 쿠폰을 만들고, 끝나면 발급 이력과 쿠폰을 삭제함
 */
@Slf4j
@SpringBootTest
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class CouponIssueTest {

    @Autowired
    private CouponIssueFacade couponIssueFacade;

    @Autowired
    private CouponService couponService;

    @Autowired
    private CouponRepository couponRepository;

    @Autowired
    private CouponIssueRepository couponIssueRepository;

    private Long couponId; // 테스트에서 만든 쿠폰 (tearDown 에서 삭제)

    @AfterEach
    void tearDown() {
        if (couponId != null) {
            // 발급 이력 먼저 삭제 후 쿠폰 삭제
            List<CouponIssueEntity> issueList = couponIssueRepository.findByCouponId(couponId);
            couponIssueRepository.deleteAll(issueList);
            couponRepository.deleteById(couponId);
            couponId = null;
        }
    }

//    @Test
//    @Order(1)
//    @DisplayName("쿠폰을 1건 발급하면 수량이 1 차감되고 발급 이력이 저장된다")
//    void issue_decrease_one() {
//        // given : 수량 10개 쿠폰
//        couponId = createCoupon(10);
//        log.info("=== [Given] 쿠폰 ID {} / 수량 10개 ===", couponId);
//
//        // when : 유저 1번이 발급
//        couponIssueFacade.issueCoupon(new CouponIssueRequestDto(couponId, 1L));
//
//        // then : 9개 남고, 유저 1번의 발급 이력이 있음
//        CouponEntity coupon = couponService.getCoupon(couponId);
//        boolean issued = couponIssueRepository.existsByCouponIdAndUserId(couponId, 1L);
//        log.info("=== [Then] 남은 수량 {}개 / 유저 1번 발급 이력: {} ===", coupon.getCurrentQuantity(), issued);
//
//        assertThat(coupon.getCurrentQuantity()).isEqualTo(9);
//        assertThat(issued).isTrue();
//    }

//    @Test
//    @Order(2)
//    @DisplayName("서로 다른 유저 3명이 발급하면 수량이 3 차감된다")
//    void issue_decrease_three() {
//        // given : 수량 10개 쿠폰
//        couponId = createCoupon(10);
//        log.info("=== [Given] 쿠폰 ID {} / 수량 10개 ===", couponId);
//
//        // when : 유저 1, 2, 3번이 차례로 발급
//        for (long userId = 1; userId <= 3; userId++) {
//            couponIssueFacade.issueCoupon(new CouponIssueRequestDto(couponId, userId));
//
//            CouponEntity coupon = couponService.getCoupon(couponId);
//            log.info("=== [When] 유저 {} 발급 -> 남은 수량 {}개 ===", userId, coupon.getCurrentQuantity());
//        }
//
//        // then : 7개 남고, 발급 이력 3건
//        CouponEntity coupon = couponService.getCoupon(couponId);
//        long issueCount = couponIssueRepository.countByCouponId(couponId);
//
//        assertThat(coupon.getCurrentQuantity()).isEqualTo(7);
//        assertThat(issueCount).isEqualTo(3);
//    }

    @Test
    @Order(3)
    @DisplayName("같은 유저가 같은 쿠폰을 두 번 발급받으면 두 번째는 실패하고 수량은 1만 차감된다")
    void issue_duplicate_same_user() {
        // given : 수량 10개 쿠폰, 유저 1번이 이미 1장 받음
        couponId = createCoupon(10);
        couponIssueFacade.issueCoupon(new CouponIssueRequestDto(couponId, 1L));
        log.info("=== [Given] 쿠폰 ID {} / 유저 1번 첫 발급 완료 -> 남은 수량 9개 ===", couponId);

        // when : 유저 1번이 또 발급 시도
        IllegalStateException exception = null;
        try {
            couponIssueFacade.issueCoupon(new CouponIssueRequestDto(couponId, 1L));
        } catch (IllegalStateException e) {
            exception = e;
            log.info("=== [When] 발급 실패 메시지: {} ===", e.getMessage());
        }

        // then : 예외 발생, 수량은 9개 그대로, 이력은 1건
        CouponEntity coupon = couponService.getCoupon(couponId);
        long issueCount = couponIssueRepository.countByCouponId(couponId);
        log.info("=== [Then] 남은 수량 {}개 / 발급 이력 {}건 ===", coupon.getCurrentQuantity(), issueCount);

        assertThat(exception).isNotNull();
        assertThat(exception.getMessage()).contains("이미 발급받은 쿠폰입니다");
        assertThat(coupon.getCurrentQuantity()).isEqualTo(9);
        assertThat(issueCount).isEqualTo(1);
    }

//    @Test
//    @Order(4)
//    @DisplayName("수량이 다 떨어진 쿠폰은 발급되지 않고 수량은 0으로 유지된다")
//    void issue_sold_out() {
//        // given : 수량 1개 쿠폰 -> 유저 1번이 발급받아서 0개
//        couponId = createCoupon(1);
//        couponIssueFacade.issueCoupon(new CouponIssueRequestDto(couponId, 1L));
//        log.info("=== [Given] 쿠폰 ID {} / 첫 발급 후 수량 0개 ===", couponId);
//
//        // when : 다른 유저(2번)가 발급 시도 (람다 대신 try-catch로 예외를 받음)
//        IllegalStateException exception = null;
//        try {
//            couponIssueFacade.issueCoupon(new CouponIssueRequestDto(couponId, 2L));
//        } catch (IllegalStateException e) {
//            exception = e;
//            log.info("=== [When] 발급 실패 메시지: {} ===", e.getMessage());
//        }
//
//        // then : 예외가 발생하고 수량은 0 그대로, 유저 2번 이력 없음
//        CouponEntity coupon = couponService.getCoupon(couponId);
//        boolean user2Issued = couponIssueRepository.existsByCouponIdAndUserId(couponId, 2L);
//
//        assertThat(exception).isNotNull();
//        assertThat(exception.getMessage()).contains("남은 쿠폰 수량이 없습니다");
//        assertThat(coupon.getCurrentQuantity()).isZero();
//        assertThat(user2Issued).isFalse();
//    }

//    @Test
//    @Order(5)
//    @DisplayName("존재하지 않는 쿠폰 ID로 발급하면 EntityNotFoundException 이 발생한다")
//    void issue_not_found() {
//        // given : DB에 없는 쿠폰 ID
//        Long notExistCouponId = Long.MAX_VALUE;
//
//        // when
//        EntityNotFoundException exception = null;
//        try {
//            couponIssueFacade.issueCoupon(new CouponIssueRequestDto(notExistCouponId, 1L));
//        } catch (EntityNotFoundException e) {
//            exception = e;
//            log.info("=== [When] 발급 실패 메시지: {} ===", e.getMessage());
//        }
//
//        // then
//        assertThat(exception).isNotNull();
//        assertThat(exception.getMessage()).contains("쿠폰이 존재하지 않습니다");
//    }

    private Long createCoupon(int quantity) {
        CouponSaveRequestDto couponSaveRequestDto = CouponSaveRequestDto.builder()
                .couponName("발급 테스트 쿠폰")
                .discountRate(10.0)
                .totalQuantity(quantity)
                .currentQuantity(quantity)
                .startDate(LocalDateTime.now())
                .endDate(LocalDateTime.now().plusDays(30))
                .build();

        Long savedCouponId = couponService.saveCoupon(couponSaveRequestDto);
        return savedCouponId;
    }
}
