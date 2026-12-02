package com.example.demo.domain.order;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.util.List;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import com.example.demo.domain.order.dto.OrderCreateRequestDto;
import com.example.demo.domain.order.dto.OrderItemRequestDto;
import com.example.demo.domain.order.entity.OrderEntity;
import com.example.demo.domain.order.repository.OrderRepository;
import com.example.demo.domain.order.facade.OrderCreateFacade;
import com.example.demo.domain.product.dto.ProductCreateRequestDto;
import com.example.demo.domain.product.repository.ProductRepository;
import com.example.demo.domain.product.service.ProductService;
import com.example.demo.domain.stock.entity.StockEntity;
import com.example.demo.domain.stock.repository.StockRepository;

import lombok.extern.slf4j.Slf4j;

// 주문 생성 테스트 (상품 2종류를 한 번에 주문 -> 재고 차감 + 주문 저장)
// 테스트마다 상품/재고를 새로 만들고 끝나면 삭제
@Slf4j
@SpringBootTest
class OrderSaveTest {

    @Autowired
    private OrderCreateFacade orderCreateFacade;

    @Autowired
    private ProductService productService;

    @Autowired
    private OrderRepository orderRepository;

    @Autowired
    private StockRepository stockRepository;

    @Autowired
    private ProductRepository productRepository;

    private Long productIdA;
    private Long productIdB;
    private Long orderId;

    @BeforeEach
    void setUp() {
        productIdA = createProduct("키보드", new BigDecimal("10000"), 100);
        productIdB = createProduct("마우스", new BigDecimal("20000"), 50);
    }

    @AfterEach
    void tearDown() {
        if (orderId != null) {
            orderRepository.deleteById(orderId); // Cascade로 주문 상세도 함께 삭제
        }
        deleteProduct(productIdA);
        deleteProduct(productIdB);
    }

    @Test
    @DisplayName("상품 2종류를 주문하면 각 재고가 차감되고 주문 총액이 계산된다")
    void orderCreate() {
        // given : 주문할 상품 리스트 (키보드 2개, 마우스 1개)
        OrderItemRequestDto item1 = OrderItemRequestDto.builder()
                .productId(productIdA)
                .orderQuantity(2)
                .orderPrice(new BigDecimal("10000")) // 단가 1만 원
                .build();

        OrderItemRequestDto item2 = OrderItemRequestDto.builder()
                .productId(productIdB)
                .orderQuantity(1)
                .orderPrice(new BigDecimal("20000")) // 단가 2만 원
                .build();

        OrderCreateRequestDto orderCreateRequestDto = OrderCreateRequestDto.builder()
                .orderItemRequests(List.of(item1, item2))
                .status(10)
                .build();

        // when : 주문 실행
        orderId = orderCreateFacade.createOrder(orderCreateRequestDto);

        // then
        StockEntity stockA = stockRepository.findByProductId(productIdA).orElseThrow();
        StockEntity stockB = stockRepository.findByProductId(productIdB).orElseThrow();
        OrderEntity order = orderRepository.findById(orderId).orElseThrow();

        log.info("=== [Then] 키보드 재고 {}개, 마우스 재고 {}개, 주문 총액 {}원 ===",
                stockA.getQuantity(), stockB.getQuantity(), order.getTotalPrice());

        assertThat(stockA.getQuantity()).isEqualTo(98);
        assertThat(stockB.getQuantity()).isEqualTo(49);
        assertThat(order.getTotalPrice()).isEqualByComparingTo(new BigDecimal("40000")); // 10000*2 + 20000*1
    }

    private Long createProduct(String productName, BigDecimal price, int quantity) {
        ProductCreateRequestDto productCreateRequestDto = ProductCreateRequestDto.builder()
                .productName(productName)
                .description(productName + " 설명")
                .productPrice(price)
                .status(10)
                .quantity(quantity)
                .build();

        Long productId = productService.createProduct(productCreateRequestDto);
        return productId;
    }

    private void deleteProduct(Long productId) {
        StockEntity stock = stockRepository.findByProductId(productId).orElseThrow();
        stockRepository.delete(stock);
        productRepository.deleteById(productId);
    }
}
