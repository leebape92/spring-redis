package com.example.demo.domain.coupon.issue.redis;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import com.example.demo.domain.coupon.dto.CouponSaveRequestDto;
import com.example.demo.domain.coupon.entity.CouponIssueEntity;
import com.example.demo.domain.coupon.repository.CouponIssueRepository;
import com.example.demo.domain.coupon.repository.CouponRepository;
import com.example.demo.domain.coupon.service.CouponRedisIssueService;
import com.example.demo.domain.coupon.service.CouponService;

import lombok.extern.slf4j.Slf4j;

/**
 * [5단계] Redis 수량 방식 쿠폰 발급 동시성 테스트 (분산 락 없음)
 *
 * 확인하는 것
 * - 락 없이 Redis DECR 만으로도 수량이 정확히 차감되는지
 * - 수량보다 많은 요청이 몰려도 0 아래로 내려가지 않는지
 * - 같은 유저가 동시에 여러 번 요청해도 1장만 발급되는지 (DB 유니크 제약 + 수량 되돌림)
 * - 기존 방식(CouponIssueConcurrencyTest, 분산 락)과 걸리는 시간 비교 -> 로그의 "소요 시간" 확인
 *
 * 검증 기준
 * 이 방식은 DB의 tb_coupon.current_quantity 를 줄이지 않으므로
 * "Redis 남은 수량"과 "발급 이력 건수"로 검증함
 *
 * 실행 전 준비: MySQL, Redis(docker-compose up -d)
 * 테스트마다 쿠폰과 Redis 수량(100개)을 새로 만들고, 끝나면 발급 이력/Redis 키/쿠폰을 삭제함
 */
@Slf4j
@SpringBootTest
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class CouponRedisIssueConcurrencyTest {

    private static final int COUPON_QUANTITY = 100;

    @Autowired
    private CouponRedisIssueService couponRedisIssueService;

    @Autowired
    private CouponService couponService;

    @Autowired
    private CouponRepository couponRepository;

    @Autowired
    private CouponIssueRepository couponIssueRepository;

    private Long couponId;

    @BeforeEach
    void setUp() {
        // 쿠폰 ID를 얻기 위해 DB에 쿠폰 생성 (다른 테스트와 키가 겹치지 않도록)
        CouponSaveRequestDto couponSaveRequestDto = CouponSaveRequestDto.builder()
                .couponName("Redis 방식 테스트 쿠폰")
                .discountRate(10.0)
                .totalQuantity(COUPON_QUANTITY)
                .currentQuantity(COUPON_QUANTITY)
                .startDate(LocalDateTime.now())
                .endDate(LocalDateTime.now().plusDays(30))
                .build();
        couponId = couponService.saveCoupon(couponSaveRequestDto);

        // Redis에 수량 올리기 (이게 없으면 DECR 이 -1 부터 시작함)
        couponRedisIssueService.initStock(couponId, COUPON_QUANTITY);

        log.info("=== [Given] 쿠폰 ID {} / Redis 수량 {}개 ===", couponId, couponRedisIssueService.getStock(couponId));
    }

    @AfterEach
    void tearDown() {
        List<CouponIssueEntity> issueList = couponIssueRepository.findByCouponId(couponId);
        couponIssueRepository.deleteAll(issueList); //쿠폰발급삭제
        couponRedisIssueService.deleteStock(couponId); //레디스 쿠폰 수량 삭제
        couponRepository.deleteById(couponId); //쿠폰삭제
    }

    @Test
    @Order(1)
    @DisplayName("[Redis 방식] 100명이 동시에 발급받으면 100건 모두 성공하고 Redis 수량은 0이 된다")
    void redis_concurrency_100_users() throws InterruptedException {
        // when
        int requestCount = 100;
        
        // 임의 유저 생성
        List<Long> userIds = createDifferentUserIds(requestCount);
        
        IssueResult issueResult = issueConcurrently(userIds);

        // then
        Long remainStock = couponRedisIssueService.getStock(couponId);
        long issueCount = couponIssueRepository.countByCouponId(couponId);
        log.info("=== [Then] 요청 {}건 -> 성공 {}건, 실패 {}건, Redis 남은 수량 {}개, 발급 이력 {}건, 소요 시간 {}ms ===",
                requestCount, issueResult.successCount(), issueResult.failCount(), remainStock, issueCount, issueResult.elapsedMillis());

        assertThat(issueResult.successCount()).isEqualTo(requestCount);
        assertThat(remainStock).isZero();
        assertThat(issueCount).isEqualTo(requestCount);
    }

//    @Test
//    @Order(2)
//    @DisplayName("[Redis 방식] 수량(100개)보다 많은 150명이 몰리면 100명만 성공하고 수량은 0 아래로 내려가지 않는다")
//    void redis_concurrency_150_users_over_quantity() throws InterruptedException {
//        // when
//        int requestCount = 150;
//        List<Long> userIds = createDifferentUserIds(requestCount);
//        IssueResult issueResult = issueConcurrently(userIds);
//
//        // then
//        Long remainStock = couponRedisIssueService.getStock(couponId);
//        long issueCount = couponIssueRepository.countByCouponId(couponId);
//        log.info("=== [Then] 요청 {}건 -> 성공 {}건, 실패 {}건, Redis 남은 수량 {}개, 발급 이력 {}건, 소요 시간 {}ms ===",
//                requestCount, issueResult.successCount(), issueResult.failCount(), remainStock, issueCount, issueResult.elapsedMillis());
//
//        assertThat(issueResult.successCount()).isEqualTo(COUPON_QUANTITY);
//        assertThat(issueResult.failCount()).isEqualTo(requestCount - COUPON_QUANTITY);
//        assertThat(remainStock).isZero();
//        assertThat(issueCount).isEqualTo(COUPON_QUANTITY);
//    }
//
//    @Test
//    @Order(3)
//    @DisplayName("[Redis 방식] 같은 유저가 동시에 10번 요청해도 1장만 발급되고 수량은 1만 차감된다")
//    void redis_concurrency_same_user_10_requests() throws InterruptedException {
//        // when : 유저 1번이 동시에 10번 요청
//        int requestCount = 10;
//        List<Long> userIds = new ArrayList<>();
//        for (int i = 0; i < requestCount; i++) {
//            userIds.add(1L);
//        }
//        IssueResult issueResult = issueConcurrently(userIds);
//
//        // then
//        Long remainStock = couponRedisIssueService.getStock(couponId);
//        long issueCount = couponIssueRepository.countByCouponId(couponId);
//        log.info("=== [Then] 요청 {}건 -> 성공 {}건, 실패 {}건, Redis 남은 수량 {}개, 발급 이력 {}건 ===",
//                requestCount, issueResult.successCount(), issueResult.failCount(), remainStock, issueCount);
//
//        assertThat(issueResult.successCount()).isEqualTo(1);
//        assertThat(issueResult.failCount()).isEqualTo(requestCount - 1);
//        assertThat(remainStock).isEqualTo(COUPON_QUANTITY - 1);   // 실패한 9건은 수량을 되돌렸으므로 99
//        assertThat(issueCount).isEqualTo(1);
//    }

    private List<Long> createDifferentUserIds(int count) {
        List<Long> userIds = new ArrayList<>();
        for (int i = 1; i <= count; i++) {
            userIds.add((long) i);
        }
        return userIds;
    }

    /**
     * 유저 목록만큼 동시에 Redis 방식 발급 요청
     * (CouponIssueConcurrencyTest 와 같은 구조: 스레드 32개, CountDownLatch, AtomicInteger)
     */
    private IssueResult issueConcurrently(List<Long> userIds) throws InterruptedException {
        ExecutorService executorService = Executors.newFixedThreadPool(32);
        CountDownLatch latch = new CountDownLatch(userIds.size());

        AtomicInteger successCount = new AtomicInteger();
        AtomicInteger failCount = new AtomicInteger();

        long start = System.currentTimeMillis();

        for (Long userId : userIds) {
            // 람다 대신 Runnable 익명 클래스로 작업 정의
            Runnable issueTask = new Runnable() {
                @Override
                public void run() {
                    try {
                        couponRedisIssueService.issueByRedis(couponId, userId);
                        successCount.incrementAndGet();
                    } catch (Exception e) {
                        failCount.incrementAndGet();
                        log.warn("발급 실패 userId {}: {}", userId, e.getMessage());
                    } finally {
                        latch.countDown();
                    }
                }
            };

            executorService.submit(issueTask);
        }

        latch.await();
        executorService.shutdown();

        long elapsedMillis = System.currentTimeMillis() - start;
        log.info("소요 시간 {}ms", System.currentTimeMillis() - start);  // await 바로 다음
        
        IssueResult issueResult = new IssueResult(successCount.get(), failCount.get(), elapsedMillis);
        return issueResult;
    }

    // 성공/실패 건수와 소요 시간을 묶어서 반환하기 위한 record
    private record IssueResult(int successCount, int failCount, long elapsedMillis) {
    }
}