package com.example.demo.global.exception;

// 분산 락을 waitTime 안에 획득하지 못했을 때 발생하는 예외
// 기존에는 락 획득 실패 시 false를 반환했는데,
// 1) void 메서드는 실패해도 성공처럼 보이고 (컨트롤러가 200 OK 응답)
// 2) UserEntity처럼 반환 타입이 있는 메서드는 ClassCastException이 발생하는 문제가 있어서 예외로 변경
public class LockAcquisitionFailedException extends RuntimeException {

    public LockAcquisitionFailedException(String message) {
        super(message);
    }
}
