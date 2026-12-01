package com.example.demo.domain.coupon.dto;

import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.ToString;

@Getter
@ToString
@NoArgsConstructor // 기본 생성자 (JSON 역직렬화용)
@AllArgsConstructor // 모든 필드를 매개변수로 받는 생성자 (필드 2개라 순서 실수 위험이 적음)
public class CouponIssueRequestDto {

    private Long couponId;
    private Long userId;

}
