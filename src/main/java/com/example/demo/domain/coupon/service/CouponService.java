package com.example.demo.domain.coupon.service;

import java.util.Optional;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.example.demo.domain.coupon.dto.CouponSaveRequestDto;
import com.example.demo.domain.coupon.entity.CouponEntity;
import com.example.demo.domain.coupon.entity.CouponIssueEntity;
import com.example.demo.domain.coupon.repository.CouponIssueRepository;
import com.example.demo.domain.coupon.repository.CouponRepository;

import jakarta.persistence.EntityNotFoundException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

// @Transactional 은 jakarta.transaction 이 아닌 스프링 것(org.springframework.transaction.annotation)을 사용
// 스프링 @Transactional 은 readOnly, propagation, rollbackFor 등 옵션을 모두 지원함

@Slf4j
@Service
@RequiredArgsConstructor
public class CouponService {

    private final CouponRepository couponRepository;
    private final CouponIssueRepository couponIssueRepository;

    /**
     * 쿠폰 등록
     * @return 생성된 쿠폰 ID
     */
    @Transactional
    public Long saveCoupon(CouponSaveRequestDto couponSaveRequestDto) {
        CouponEntity couponEntity = couponSaveRequestDto.toCouponEntity();
        CouponEntity savedCoupon = couponRepository.save(couponEntity);

        log.info("쿠폰 등록 완료: {}", savedCoupon);

        Long couponId = savedCoupon.getCouponId();
        return couponId;
    }

    /**
     * 쿠폰 발급 (중복 확인 -> 수량 차감 -> 발급 이력 저장)
     * CouponIssueFacade 에서 분산 락(COUPON:쿠폰ID)을 잡은 상태로 호출됨
     *
     * 락 키가 쿠폰 ID 기준이라 같은 쿠폰에 대한 요청은 한 번에 하나씩만 이 메서드에 들어옴
     * -> 같은 유저가 동시에 여러 번 눌러도 두 번째 요청은 첫 번째 요청이 커밋된 뒤에 이력을 조회하므로 중복이 걸러짐
     */
    @Transactional // 트랜잭션 시작
    public void couponIssue(Long couponId, Long userId) {
        // 1. DB에서 쿠폰 조회 (없으면 EntityNotFoundException)
        CouponEntity couponEntity = findCoupon(couponId);
        log.info("쿠폰 발급 요청 - userId: {}, 현재 쿠폰 수량: {}", userId, couponEntity.getCurrentQuantity());

        // 2. 중복 발급 확인
        validateNotIssued(couponId, userId);

        // 3. 수량 차감 (남은 수량이 없으면 IllegalStateException)
        couponEntity.decreaseQuantity();

        // 4. 발급 이력 저장
        CouponIssueEntity couponIssueEntity = CouponIssueEntity.builder()
                .couponId(couponId)
                .userId(userId)
                .build();
        couponIssueRepository.save(couponIssueEntity);

        // 5. 트랜잭션 종료 시 수량 변경(Dirty Checking)과 이력 저장이 함께 커밋됨
        //    둘 중 하나라도 실패하면 둘 다 롤백 -> "수량은 줄었는데 이력은 없는" 상황이 생기지 않음
    }

    private void validateNotIssued(Long couponId, Long userId) {
        boolean alreadyIssued = couponIssueRepository.existsByCouponIdAndUserId(couponId, userId);

        if (alreadyIssued) {
            throw new IllegalStateException("이미 발급받은 쿠폰입니다. (쿠폰 ID: " + couponId + ", 유저 ID: " + userId + ")");
        }
    }

    /**
     * 쿠폰 단건 조회 (남은 수량 확인용)
     */
    @Transactional(readOnly = true)
    public CouponEntity getCoupon(Long couponId) {
        CouponEntity couponEntity = findCoupon(couponId);
        return couponEntity;
    }

    private CouponEntity findCoupon(Long couponId) {
        Optional<CouponEntity> optionalCoupon = couponRepository.findById(couponId);

        if (optionalCoupon.isEmpty()) {
            throw new EntityNotFoundException("쿠폰이 존재하지 않습니다. (ID: " + couponId + ")");
        }

        CouponEntity couponEntity = optionalCoupon.get();
        return couponEntity;
    }
}
