package com.example.demo.domain.order.service;

import java.util.Optional;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.example.demo.domain.order.dto.OrderCreateRequestDto;
import com.example.demo.domain.order.dto.OrderItemRequestDto;
import com.example.demo.domain.order.entity.OrderEntity;
import com.example.demo.domain.order.entity.OrderItemEntity;
import com.example.demo.domain.order.repository.OrderRepository;
import com.example.demo.domain.stock.entity.StockEntity;
import com.example.demo.domain.stock.repository.StockRepository;

import jakarta.persistence.EntityNotFoundException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

@Slf4j
@Service
@RequiredArgsConstructor
public class OrderService {

    private final StockRepository stockRepository;
    private final OrderRepository orderRepository;

    /**
     * 주문 처리 (재고 차감 + 주문 생성)
     * 모든 로직을 하나의 @Transactional 메서드에 넣으면, 재고 차감과 주문 저장이 모두 성공하거나 모두 실패함
     * @return 생성된 주문 ID
     */
    @Transactional
    public Long processOrder(OrderCreateRequestDto orderCreateRequestDto) {
        // 1. 주문 마스터(OrderEntity) 먼저 생성
        OrderEntity orderEntity = OrderEntity.builder()
                .status(orderCreateRequestDto.getStatus())
                .build();

        for (OrderItemRequestDto orderItemRequestDto : orderCreateRequestDto.getOrderItemRequests()) {
            log.info("orderItemRequestDto: {}", orderItemRequestDto);

            // (1) 각 상품별 재고 조회 및 차감
            StockEntity stockEntity = findStock(orderItemRequestDto.getProductId());
            stockEntity.decrease(orderItemRequestDto.getOrderQuantity());

            // (2) 각 상품별 OrderItemEntity 생성
            OrderItemEntity orderItemEntity = OrderItemEntity.builder()
                    .productId(orderItemRequestDto.getProductId())
                    .orderQuantity(orderItemRequestDto.getOrderQuantity())
                    .orderPrice(orderItemRequestDto.getOrderPrice())
                    .build();

            // (3) 주문 마스터에 상세 항목 추가
            orderEntity.addOrderItem(orderItemEntity);
        }

        // 2. 마지막에 한 번만 저장 (Cascade에 의해 모든 Item이 함께 저장됨)
        OrderEntity savedOrder = orderRepository.save(orderEntity);

        Long orderId = savedOrder.getOrderId();
        return orderId;
    }

    private StockEntity findStock(Long productId) {
        Optional<StockEntity> optionalStock = stockRepository.findByProductId(productId);

        if (optionalStock.isEmpty()) {
            throw new EntityNotFoundException("재고 정보가 없습니다. (상품 ID: " + productId + ")");
        }

        StockEntity stockEntity = optionalStock.get();
        return stockEntity;
    }

    // 트랜잭션 커밋 시점의 처리 순서
    // 1. 트랜잭션이 끝났으니 변경된 내용이 있는지 검사
    // 2. Dirty Checking : StockEntity의 quantity 값 변경 감지
    //    -> 엔티티의 @Id 값을 키로 사용하여 UPDATE 쿼리 생성
    // 3. orderRepository.save() -> INSERT 쿼리 생성
    // 4. 위 쿼리들을 한꺼번에 실행하고 커밋 완료
    //
    // ex) 주문수량 5가 들어와서 decrease 함수에서 -5가 되어도, JPA의 쓰기 지연(Write-Behind)으로 인해
    //     트랜잭션이 완전히 종료된 시점에 DB에 -5가 반영됨

    // ----------------------------------------------------
    // TB_ORDER_ITEM 테이블에 저장되는 이유
    // 핵심은 OrderEntity 에 선언한 cascade = CascadeType.ALL 옵션
    // Cascade(영속성 전이) : "나(Order)가 저장될 때, 내 리스트에 들어있는 OrderItem도 같이 저장해줘"
    // 작동 순서
    // 1. 서비스에서 orderRepository.save(orderEntity) 호출
    // 2. JPA는 orderEntity를 분석하다가 orderItemEntityList 안에 데이터가 있는 것을 발견
    // 3. CascadeType.ALL 설정을 확인하고, 리스트 안의 모든 OrderItemEntity에 대해 INSERT 쿼리 생성
}
