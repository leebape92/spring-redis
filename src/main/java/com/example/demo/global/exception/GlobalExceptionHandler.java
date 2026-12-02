package com.example.demo.global.exception;

import java.util.HashMap;
import java.util.Map;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import com.example.demo.global.lock.LockAcquisitionFailedException;

import jakarta.persistence.EntityNotFoundException;
import lombok.extern.slf4j.Slf4j;

// 컨트롤러에서 발생한 예외를 { "message": "..." } 형태로 응답
// index.html 에서 xhr.responseJSON.message 로 에러 메시지를 읽기 때문에 형식을 맞춤
@Slf4j
@RestControllerAdvice
public class GlobalExceptionHandler {

    // 조회 대상 없음 (쿠폰 없음, 재고 없음 등)
    @ExceptionHandler(EntityNotFoundException.class)
    public ResponseEntity<Map<String, String>> handleNotFound(EntityNotFoundException e) {
        log.warn("조회 실패: {}", e.getMessage());
        ResponseEntity<Map<String, String>> response = createResponse(HttpStatus.NOT_FOUND, e.getMessage());
        return response;
    }

    // 비즈니스 규칙 위반 (쿠폰 소진, 재고 부족, 중복 가입 등)
    @ExceptionHandler(IllegalStateException.class)
    public ResponseEntity<Map<String, String>> handleIllegalState(IllegalStateException e) {
        log.warn("요청 처리 불가: {}", e.getMessage());
        ResponseEntity<Map<String, String>> response = createResponse(HttpStatus.CONFLICT, e.getMessage());
        return response;
    }

    // DB 제약 조건 위반 (유니크 제약 등)
    // 쿠폰 중복 발급은 코드에서 먼저 걸러지지만, 그래도 뚫리면 DB 유니크 제약이 최종적으로 막고 여기로 옴
    @ExceptionHandler(DataIntegrityViolationException.class)
    public ResponseEntity<Map<String, String>> handleDataIntegrity(DataIntegrityViolationException e) {
        log.warn("DB 제약 조건 위반: {}", e.getMostSpecificCause().getMessage());
        ResponseEntity<Map<String, String>> response = createResponse(HttpStatus.CONFLICT, "이미 처리된 요청입니다.");
        return response;
    }

    // 분산 락 획득 실패 (요청이 몰려서 대기시간 초과)
    @ExceptionHandler(LockAcquisitionFailedException.class)
    public ResponseEntity<Map<String, String>> handleLockFailed(LockAcquisitionFailedException e) {
        log.warn("락 획득 실패: {}", e.getMessage());
        ResponseEntity<Map<String, String>> response = createResponse(HttpStatus.TOO_MANY_REQUESTS, e.getMessage());
        return response;
    }

    private ResponseEntity<Map<String, String>> createResponse(HttpStatus status, String message) {
        Map<String, String> body = new HashMap<>();
        body.put("message", message);

        ResponseEntity<Map<String, String>> response = ResponseEntity.status(status).body(body);
        return response;
    }
}
