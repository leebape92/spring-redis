package com.example.demo.domain.product.service;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.example.demo.domain.product.dto.ProductCreateRequestDto;
import com.example.demo.domain.product.entity.ProductEntity;
import com.example.demo.domain.product.repository.ProductRepository;
import com.example.demo.domain.stock.entity.StockEntity;
import com.example.demo.domain.stock.repository.StockRepository;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

@Slf4j
@Service
@RequiredArgsConstructor
public class ProductService {

    private final ProductRepository productRepository;
    private final StockRepository stockRepository;

    /**
     * 상품 등록 (상품 + 재고를 하나의 트랜잭션으로 저장)
     * @return 생성된 상품 ID
     */
    @Transactional
    public Long createProduct(ProductCreateRequestDto productCreateRequestDto) {
        log.info("상품 등록 요청: {}", productCreateRequestDto);

        // 1. 상품 저장
        ProductEntity productEntity = productCreateRequestDto.toProductEntity();
        ProductEntity savedProduct = productRepository.save(productEntity);

        // 2. 재고 저장 (상품 ID가 있어야 하므로 상품 저장 이후에 생성)
        StockEntity stockEntity = productCreateRequestDto.toStockEntity(savedProduct.getProductId());
        stockRepository.save(stockEntity);

        Long productId = savedProduct.getProductId();
        return productId;
    }
}
