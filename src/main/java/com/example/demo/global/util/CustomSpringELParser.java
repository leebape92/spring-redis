package com.example.demo.global.util;

import org.springframework.expression.ExpressionParser;
import org.springframework.expression.spel.standard.SpelExpressionParser;
import org.springframework.expression.spel.support.StandardEvaluationContext;

import lombok.extern.log4j.Log4j2;

// SpEL(Spring Expression Language) : 표현 언어
// @DistributedLock(key = "#couponIssueRequestDto.couponId") 처럼 문자열로 적은 표현식을
// 실제 메서드 파라미터 값으로 바꿔주는 역할

// 동작 순서 (ex. #orderCreateRequestDto.orderItemRequests.![productId])
// 1. 설계도 분석 (parseExpression(key))
//    #     : 변수 이름
//    .     : 객체 안의 필드(getter)
//    ![..] : 리스트 요소를 하나씩 꺼내서 특정 값만 모음 (Projection)
// 2. 재료 찾기 (getValue(context, ...))
//    context 에 넣어둔 파라미터 객체를 리플렉션으로 접근해서 getOrderItemRequests() 호출
// 3. 데이터 가공 및 결과 생성
//    각 요소마다 getProductId()를 호출해서 결과값들(예: 101, 102)을 새로운 ArrayList로 만듦
@Log4j2
public class CustomSpringELParser {

    // 파서는 상태가 없으므로 매번 생성하지 않고 재사용
    private static final ExpressionParser PARSER = new SpelExpressionParser();

    private CustomSpringELParser() {
        // 유틸 클래스는 객체 생성 방지
    }

    public static Object getDynamicValue(String[] parameterNames, Object[] args, String key) {
    	
        // 파라미터 이름(couponIssueRequestDto 등)은 컴파일할 때 -parameters 옵션을 줘야 class 파일에 남음
        // 이 옵션 없이 컴파일되면 이름이 null 이라서 "#couponIssueRequestDto.couponId" 를 해석할 수 없음
        if (parameterNames == null) {
            throw new IllegalStateException(
                    "메서드 파라미터 이름을 읽을 수 없어 락 키(" + key + ")를 만들 수 없습니다. "
                    + "Eclipse: Preferences > Java > Compiler > 'Store information about method parameters' 체크 후 Project > Clean");
        }
    	
        StandardEvaluationContext context = new StandardEvaluationContext();

        for (int i = 0; i < parameterNames.length; i++) {
            context.setVariable(parameterNames[i], args[i]);
        }

        Object value = PARSER.parseExpression(key).getValue(context, Object.class);
        return value;
    }
}
