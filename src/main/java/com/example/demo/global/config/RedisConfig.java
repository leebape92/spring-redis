package com.example.demo.global.config;

import org.redisson.Redisson;
import org.redisson.api.RedissonClient;
import org.redisson.config.Config;
import org.redisson.config.SingleServerConfig;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.serializer.GenericJackson2JsonRedisSerializer;
import org.springframework.data.redis.serializer.StringRedisSerializer;

// Redis
// 메모리 기반의 데이터 저장소 (DB)
// 키-값 구조, 엄청나게 빠름

// Redisson
// Java용 Redis 클라이언트 (Library)
// 분산 락, 큐 등 복잡한 기능을 쉽게 제공

// @Configuration : 설정을 위한 클래스. 외부 라이브러리 설정이나 복잡한 초기화 로직에 사용

@Configuration
public class RedisConfig {

    // 접속 정보는 코드에 직접 쓰지 않고 application.yml 값을 사용
    @Value("${spring.data.redis.host}")
    private String host;

    @Value("${spring.data.redis.port}")
    private int port;

    @Value("${spring.data.redis.password}")
    private String password;

    @Bean
    public RedisTemplate<String, Object> redisTemplate(RedisConnectionFactory connectionFactory) {
        RedisTemplate<String, Object> template = new RedisTemplate<>();
        template.setConnectionFactory(connectionFactory);

        GenericJackson2JsonRedisSerializer jsonSerializer = new GenericJackson2JsonRedisSerializer();

        // key 직렬화 (문자열)
        template.setKeySerializer(new StringRedisSerializer());
        template.setHashKeySerializer(new StringRedisSerializer());

        // value 직렬화 (JSON)
        template.setValueSerializer(jsonSerializer);
        template.setHashValueSerializer(jsonSerializer);
        template.setDefaultSerializer(jsonSerializer);

        // 모든 설정 적용 초기화
        template.afterPropertiesSet();

        return template;
    }

    
    
    /**
     * Redis 서버에 명령을 보내는 클라이언트
     */
    @Bean
    public RedissonClient redissonClient() {
        String address = "redis://" + host + ":" + port;
        
        Config config = new Config();
        SingleServerConfig serverConfig = config.useSingleServer()
                .setAddress(address)
                .setDatabase(0);

        if (password != null && !password.isEmpty()) {
            serverConfig.setPassword(password);
        }

        RedissonClient redissonClient = Redisson.create(config);
        return redissonClient;
    }
}
