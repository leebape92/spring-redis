package com.example.demo.domain.coupon.controller;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.example.demo.domain.coupon.dto.CouponIssueRequestDto;
import com.example.demo.domain.coupon.service.CouponIssueFacade;

import lombok.RequiredArgsConstructor;

// @Autowired 필드 주입 대신 final + @RequiredArgsConstructor 생성자 주입 사용
@RestController
@RequestMapping("/api/v1/coupons")
@RequiredArgsConstructor
public class CouponController {

    private final CouponIssueFacade couponIssueFacade;

    @PostMapping("/issue")
    public ResponseEntity<Void> issueCoupon(@RequestBody CouponIssueRequestDto couponIssueRequestDto) {
        // Facade를 호출하여 락과 트랜잭션을 한꺼번에 처리
        // 실패 시 예외가 발생하고 GlobalExceptionHandler 에서 에러 응답을 만듦
        couponIssueFacade.issueCoupon(couponIssueRequestDto);

        ResponseEntity<Void> response = ResponseEntity.ok().build();
        return response;
    }
}
