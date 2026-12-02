package com.example.demo.domain.product;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import com.example.demo.domain.product.dto.ProductCreateRequestDto;
import com.example.demo.domain.product.entity.ProductEntity;
import com.example.demo.domain.product.repository.ProductRepository;
import com.example.demo.domain.product.service.ProductService;
import com.example.demo.domain.stock.entity.StockEntity;
import com.example.demo.domain.stock.repository.StockRepository;

import lombok.extern.slf4j.Slf4j;

// 상품 등록 테스트
// 주의: 실제 DB에 저장되고 지우지 않음 (주문 테스트용 데이터를 직접 만들 때 사용)
@Slf4j
@SpringBootTest
class ProductSaveTest {

    @Autowired
    private ProductService productService;

    @Autowired
    private ProductRepository productRepository;

    @Autowired
    private StockRepository stockRepository;

    @Test
    @DisplayName("상품을 등록하면 재고도 함께 저장된다")
    void productCreate() {
        // new 생성자의 단점 : 필드가 많아질수록 인자값이 어떤 필드에 들어가는지 클래스를 열어보지 않으면 알기 어려움
        // ex) new ProductCreateRequestDto("마우스", "설명", new BigDecimal("20000"), 200, 10);
        // Builder 패턴 장점 : 인자 순서 상관없음, 필요한 것만 넣기 가능
        ProductCreateRequestDto productCreateRequestDto = ProductCreateRequestDto.builder()
                .productName("마우스")
                .description("마우스설명...")
                .productPrice(new BigDecimal("20000"))
                .status(10)
                .quantity(200)
                .build();

        // when
        Long productId = productService.createProduct(productCreateRequestDto);

        // then
        ProductEntity product = productRepository.findById(productId).orElseThrow();
        StockEntity stock = stockRepository.findByProductId(productId).orElseThrow();
        log.info("=== 등록된 상품: {}, 재고: {}개 ===", product, stock.getQuantity());

        assertThat(product.getProductName()).isEqualTo("마우스");
        assertThat(stock.getQuantity()).isEqualTo(200);
    }
}
