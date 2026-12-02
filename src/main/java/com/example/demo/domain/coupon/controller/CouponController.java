package com.example.demo.domain.coupon.controller;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.example.demo.domain.coupon.dto.CouponIssueRequestDto;
import com.example.demo.domain.coupon.facade.CouponIssueFacade;
import com.example.demo.global.utils.RedisUtil;

import lombok.RequiredArgsConstructor;

// @Autowired 필드 주입 대신 final + @RequiredArgsConstructor 생성자 주입 사용
@RestController
@RequestMapping("/api/v1/coupons")
@RequiredArgsConstructor
public class CouponController {

    private final CouponIssueFacade couponIssueFacade;
    private final RedisUtil redisUtil;
    
    @PostMapping("/issue")
    public ResponseEntity<Void> issueCoupon(@RequestBody CouponIssueRequestDto couponIssueRequestDto) {
        // 락 걸기 전에 3초 내 재요청 차단
        String key = "coupon:request:" + couponIssueRequestDto.getCouponId() + ":" + couponIssueRequestDto.getUserId();
        boolean firstRequest = redisUtil.setIfAbsent(key, "1", 3);
        if (!firstRequest) {
            throw new IllegalStateException("잠시 후 다시 시도해주세요.");
        }

        couponIssueFacade.issueCoupon(couponIssueRequestDto);

        ResponseEntity<Void> response = ResponseEntity.ok().build();
        return response;
    }
}
