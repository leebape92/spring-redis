package com.example.demo.domain.coupon.issue;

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

import com.example.demo.domain.coupon.dto.CouponIssueRequestDto;
import com.example.demo.domain.coupon.dto.CouponSaveRequestDto;
import com.example.demo.domain.coupon.entity.CouponEntity;
import com.example.demo.domain.coupon.entity.CouponIssueEntity;
import com.example.demo.domain.coupon.repository.CouponIssueRepository;
import com.example.demo.domain.coupon.repository.CouponRepository;
import com.example.demo.domain.coupon.facade.CouponIssueFacade;
import com.example.demo.domain.coupon.service.CouponService;

import lombok.extern.slf4j.Slf4j;

/**
 * [4단계] 쿠폰 발급 동시성 테스트 (여러 요청이 동시에 들어옴)
 *
 * 확인하는 것
 * - 동시에 요청이 몰려도 Redis 분산 락 덕분에 수량이 정확히 차감되는지 (갱신 손실(Lost Update)이 없는지)
 * - 수량보다 많은 사람이 몰려도 수량이 0 아래로 내려가지 않는지
 * - 같은 유저가 동시에 여러 번 요청해도 1장만 발급되는지 (따닥 클릭, 매크로)
 *
 * 락이 없다면?
 * 두 스레드가 동시에 "남은 수량 100"을 읽고 둘 다 99로 저장 -> 2명이 받았는데 1개만 차감되는 문제 발생
 * 같은 유저의 두 요청이 동시에 "발급 이력 없음"을 확인하고 둘 다 발급 -> 중복 발급
 *
 * 실행 전 준비: MySQL(localhost:3306/test), Redis(docker-compose up -d)
 * 테스트마다 수량 100개 쿠폰을 새로 만들고, 끝나면 발급 이력과 쿠폰을 삭제함
 */
@Slf4j
@SpringBootTest
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class CouponIssueConcurrencyTest { // Concurrency:동시성,병행성

    private static final int COUPON_QUANTITY = 100;

    @Autowired
    private CouponIssueFacade couponIssueFacade;

    @Autowired
    private CouponService couponService;

    @Autowired
    private CouponRepository couponRepository;

    @Autowired
    private CouponIssueRepository couponIssueRepository;

    private Long couponId;

    @BeforeEach
    void setUp() {
        CouponSaveRequestDto couponSaveRequestDto = CouponSaveRequestDto.builder()
                .couponName("동시성 테스트 쿠폰")
                .discountRate(10.0)
                .totalQuantity(COUPON_QUANTITY)
                .currentQuantity(COUPON_QUANTITY)
                .startDate(LocalDateTime.now())
                .endDate(LocalDateTime.now().plusDays(30))
                .build();

        couponId = couponService.saveCoupon(couponSaveRequestDto);
        log.info("=== [Given] 쿠폰 ID {} / 수량 {}개 ===", couponId, COUPON_QUANTITY);
    }

    @AfterEach
    void tearDown() {
        // 발급 이력 먼저 삭제 후 쿠폰 삭제
        List<CouponIssueEntity> issueList = couponIssueRepository.findByCouponId(couponId);
        couponRepository.deleteById(couponId);
        couponIssueRepository.deleteAll(issueList);
    }

    @Test
    @Order(1)
    @DisplayName("100명이 동시에 발급받으면 100건 모두 성공하고 수량은 0이 된다")
    void concurrency_100_users() throws InterruptedException {
        // when : 유저 1~100번이 동시에 요청
        int requestCount = 100;
        
        // 임의 유저 생성
        List<CouponIssueRequestDto> requests = createRequestsForDifferentUsers(requestCount);
        
        
        IssueResult issueResult = issueConcurrently(requests);

        // then
        CouponEntity coupon = couponService.getCoupon(couponId);
        long issueCount = couponIssueRepository.countByCouponId(couponId);
        log.info("=== [Then] 요청 {}건 -> 성공 {}건, 실패 {}건, 남은 수량 {}개, 발급 이력 {}건 ===",
                requestCount, issueResult.successCount(), issueResult.failCount(), coupon.getCurrentQuantity(), issueCount);

        // 핵심 검증: 성공한 건수만큼 정확히 차감되었는지
        assertThat(coupon.getCurrentQuantity()).isEqualTo(COUPON_QUANTITY - issueResult.successCount());
        assertThat(issueResult.successCount()).isEqualTo(requestCount); 
        assertThat(coupon.getCurrentQuantity()).isZero();
        assertThat(issueCount).isEqualTo(requestCount);
    }
//
//    @Test
//    @Order(2)
//    @DisplayName("수량(100개)보다 많은 150명이 몰리면 100명만 성공하고 수량은 0 아래로 내려가지 않는다")
//    void concurrency_150_users_over_quantity() throws InterruptedException {
//        // when : 유저 1~150번이 동시에 요청
//        int requestCount = 150;
//        List<CouponIssueRequestDto> requests = createRequestsForDifferentUsers(requestCount);
//        IssueResult issueResult = issueConcurrently(requests);
//
//        // then
//        CouponEntity coupon = couponService.getCoupon(couponId);
//        long issueCount = couponIssueRepository.countByCouponId(couponId);
//        log.info("=== [Then] 요청 {}건 -> 성공 {}건, 실패 {}건, 남은 수량 {}개, 발급 이력 {}건 ===",
//                requestCount, issueResult.successCount(), issueResult.failCount(), coupon.getCurrentQuantity(), issueCount);
//
//        assertThat(issueResult.successCount()).isEqualTo(COUPON_QUANTITY);
//        assertThat(issueResult.failCount()).isEqualTo(requestCount - COUPON_QUANTITY);
//        assertThat(coupon.getCurrentQuantity()).isZero();
//        assertThat(issueCount).isEqualTo(COUPON_QUANTITY);
//    }
//
//    @Test
//    @Order(3)
//    @DisplayName("같은 유저가 동시에 10번 요청해도 1장만 발급되고 수량은 1만 차감된다")
//    void concurrency_same_user_10_requests() throws InterruptedException {
//        // when : 유저 1번이 동시에 10번 요청 (버튼 연타, 매크로 상황)
//        int requestCount = 10;
//        Long userId = 1L;
//
//        List<CouponIssueRequestDto> requests = new ArrayList<>();
//        for (int i = 0; i < requestCount; i++) {
//            requests.add(new CouponIssueRequestDto(couponId, userId));
//        }
//        IssueResult issueResult = issueConcurrently(requests);
//
//        // then
//        CouponEntity coupon = couponService.getCoupon(couponId);
//        long issueCount = couponIssueRepository.countByCouponId(couponId);
//        log.info("=== [Then] 요청 {}건 -> 성공 {}건, 실패 {}건, 남은 수량 {}개, 발급 이력 {}건 ===",
//                requestCount, issueResult.successCount(), issueResult.failCount(), coupon.getCurrentQuantity(), issueCount);
//
//        assertThat(issueResult.successCount()).isEqualTo(1);
//        assertThat(issueResult.failCount()).isEqualTo(requestCount - 1);
//        assertThat(coupon.getCurrentQuantity()).isEqualTo(COUPON_QUANTITY - 1);
//        assertThat(issueCount).isEqualTo(1);
//    }

    /**
     * 서로 다른 유저(1번 ~ requestCount번)의 발급 요청 목록 생성
     */
    private List<CouponIssueRequestDto> createRequestsForDifferentUsers(int requestCount) {
        List<CouponIssueRequestDto> requests = new ArrayList<>();
        for (int i = 1; i <= requestCount; i++) {
            Long userId = (long) i;
            requests.add(new CouponIssueRequestDto(couponId, userId));
        }
        return requests;
    }

    /**
     * 요청 목록을 동시에 실행
     *
     * ExecutorService : for문으로 호출하면 순차 실행이라 동시성 테스트가 안 되므로 스레드 풀(32개)로 동시에 요청
     * CountDownLatch  : 모든 요청이 끝날 때까지 메인 스레드가 기다림
     * AtomicInteger   : 여러 스레드가 동시에 숫자를 올리므로 int 대신 사용
     */
    private IssueResult issueConcurrently(List<CouponIssueRequestDto> requests) throws InterruptedException {
        ExecutorService executorService = Executors.newFixedThreadPool(32);
        CountDownLatch latch = new CountDownLatch(requests.size());

        AtomicInteger successCount = new AtomicInteger();
        AtomicInteger failCount = new AtomicInteger();
        
        long start = System.currentTimeMillis();
        
        for (CouponIssueRequestDto requestDto : requests) {
            // 람다 대신 Runnable 익명 클래스로 작업 정의
            Runnable issueTask = new Runnable() {
                @Override
                public void run() {
                    try {
                        couponIssueFacade.issueCoupon(requestDto);
                        successCount.incrementAndGet();
                    } catch (Exception e) {
                        failCount.incrementAndGet();
                        log.warn("발급 실패 userId {}: {}", requestDto.getUserId(), e.getMessage());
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
