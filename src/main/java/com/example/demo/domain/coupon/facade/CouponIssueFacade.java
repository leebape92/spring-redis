package com.example.demo.domain.coupon.facade;

import org.springframework.stereotype.Component;

import com.example.demo.domain.coupon.dto.CouponIssueRequestDto;
import com.example.demo.domain.coupon.service.CouponService;
import com.example.demo.global.lock.DistributedLock;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

// Facade 클래스를 따로 두는 이유
// 락 시작 -> 트랜잭션 시작 -> 트랜잭션 종료(DB반영) -> 락 해제 순서를 100% 보장하기 위해서
// 만약 CouponService.couponIssue() 에 @DistributedLock 과 @Transactional 을 같이 붙이면
// 락 해제가 커밋보다 먼저 일어날 수 있어서, 다음 요청이 커밋 전의 수량을 읽는 문제가 생김

@Slf4j
@Component
@RequiredArgsConstructor
public class CouponIssueFacade {

    private final CouponService couponService;

    // waitTime  : 락을 기다리는 최대 시간. 동시에 요청이 몰리면 앞사람들이 끝날 때까지 기다려야 하므로 넉넉하게 설정
    //             (시간 안에 못 잡으면 LockAcquisitionFailedException 발생)
    // leaseTime : 락을 잡고 있는 최대 시간. 트랜잭션이 이 시간보다 오래 걸리면 커밋 전에 락이 풀리므로 주의
    @DistributedLock(
            keyPrefix = "COUPON",
            key = "#couponIssueRequestDto.couponId",
            waitTime = 10,
            leaseTime = 3
    ) // 1. 락 획득 (DistributedLockAspect)
    public void issueCoupon(CouponIssueRequestDto couponIssueRequestDto) {
        log.info("발급 요청 데이터: {}", couponIssueRequestDto);

        // 2. 락이 잡힌 안전한 상태에서 트랜잭션 시작
        couponService.couponIssue(couponIssueRequestDto.getCouponId(), couponIssueRequestDto.getUserId());

        // 3. 트랜잭션이 완전히 종료(Commit)되어 DB 반영이 끝난 후 이 메서드를 나감
    }
    // 4. 메서드가 끝나면 Aspect에서 락 해제. 다음 요청이 들어왔을 땐 이미 DB 수량이 줄어있음
}
