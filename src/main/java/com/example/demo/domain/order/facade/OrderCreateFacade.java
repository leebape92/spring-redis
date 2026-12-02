package com.example.demo.domain.order.facade;

import org.springframework.stereotype.Component;

import com.example.demo.domain.order.dto.OrderCreateRequestDto;
import com.example.demo.domain.order.service.OrderService;
import com.example.demo.global.lock.DistributedLock;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

@Slf4j
@Component
@RequiredArgsConstructor
public class OrderCreateFacade {

    private final OrderService orderService;

    // key 의 ![productId] : 주문 상품 목록에서 productId만 뽑아 List로 만듦 (SpEL Projection)
    // -> 상품별로 STOCK:1, STOCK:3 처럼 여러 락을 MultiLock으로 한 번에 잡음
    @DistributedLock(
            keyPrefix = "STOCK",
            key = "#orderCreateRequestDto.orderItemRequests.![productId]",
            waitTime = 10,
            leaseTime = 5
    )
    public Long createOrder(OrderCreateRequestDto orderCreateRequestDto) {
        log.info("orderCreateRequestDto: {}", orderCreateRequestDto);

        // 핵심: 하나의 트랜잭션 안에서 재고 차감과 주문 생성이 모두 일어나야 함
        Long orderId = orderService.processOrder(orderCreateRequestDto);
        return orderId;
    }
}
