package com.example.devboard.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Configuration;
import org.springframework.messaging.simp.config.ChannelRegistration;
import org.springframework.messaging.simp.config.MessageBrokerRegistry;
import org.springframework.web.socket.config.annotation.EnableWebSocketMessageBroker;
import org.springframework.web.socket.config.annotation.StompEndpointRegistry;
import org.springframework.web.socket.config.annotation.WebSocketMessageBrokerConfigurer;
import org.springframework.web.socket.config.annotation.WebSocketTransportRegistration;

import java.util.Arrays;

@Configuration
@EnableWebSocketMessageBroker
public class WebSocketConfig
        implements WebSocketMessageBrokerConfigurer {

    // =====================================================
    // 1. WebSocket 경로 설정
    // =====================================================

    private static final String WEBSOCKET_ENDPOINT = "/ws";

    private static final String TOPIC_PREFIX = "/topic";

    private static final String QUEUE_PREFIX = "/queue";

    private static final String APPLICATION_PREFIX = "/app";

    private static final String USER_PREFIX = "/user";

    // =====================================================
    // 2. WebSocket 전송 제한 설정
    // =====================================================

    // STOMP 메시지 최대 크기: 64KB
    private static final int MESSAGE_SIZE_LIMIT = 64 * 1024;

    // 메시지 전송 시간 제한: 10초
    private static final int SEND_TIME_LIMIT = 10 * 1000;

    // 세션별 메시지 전송 버퍼 제한: 512KB
    private static final int SEND_BUFFER_SIZE_LIMIT = 512 * 1024;

    // 최초 메시지 수신 대기 시간: 10초
    private static final int FIRST_MESSAGE_TIME_LIMIT = 10 * 1000;

    // =====================================================
    // 3. 의존성 및 환경 설정
    // =====================================================

    // 기존 JWT 인증 인터셉터
    private final JwtStompInterceptor jwtStompInterceptor;

    // 인증 완료 세션 등록 인터셉터
    private final JwtStompSessionInterceptor jwtStompSessionInterceptor;

    // 메시지 수신 권한 검증 인터셉터
    private final JwtStompOutboundInterceptor jwtStompOutboundInterceptor;

    // WebSocket 허용 Origin 목록
    private final String[] allowedOrigins;

    public WebSocketConfig(
            JwtStompInterceptor jwtStompInterceptor,
            JwtStompSessionInterceptor jwtStompSessionInterceptor,
            JwtStompOutboundInterceptor jwtStompOutboundInterceptor,

            @Value("${websocket.allowed-origins:http://localhost:*,http://127.0.0.1:*}")
            String allowedOrigins
    ) {

        this.jwtStompInterceptor = jwtStompInterceptor;

        this.jwtStompSessionInterceptor =
                jwtStompSessionInterceptor;

        this.jwtStompOutboundInterceptor =
                jwtStompOutboundInterceptor;

        // 쉼표로 구분된 Origin 설정을 배열로 변환
        this.allowedOrigins = Arrays.stream(
                        allowedOrigins.split(",")
                )
                .map(String::trim)
                .filter(origin -> !origin.isBlank())
                .distinct()
                .toArray(String[]::new);

        // 허용 Origin이 없는 설정 방지
        if (this.allowedOrigins.length == 0) {

            throw new IllegalArgumentException(
                    "WebSocket 허용 Origin을 설정해야 합니다."
            );
        }

        // 전체 Origin 허용 방지
        if (Arrays.asList(this.allowedOrigins).contains("*")) {

            throw new IllegalArgumentException(
                    "WebSocket Origin에 전체 허용(*)을 사용할 수 없습니다."
            );
        }
    }

    // =====================================================
    // 4. 메시지 브로커 설정
    // =====================================================

    @Override
    public void configureMessageBroker(
            MessageBrokerRegistry registry
    ) {

        // 서버에서 클라이언트로 메시지를 전달하는 경로
        registry.enableSimpleBroker(
                TOPIC_PREFIX,
                QUEUE_PREFIX
        );

        // 클라이언트가 서버 메시지 처리기를 호출하는 경로
        registry.setApplicationDestinationPrefixes(
                APPLICATION_PREFIX
        );

        // 특정 사용자에게 메시지를 전달하는 경로
        registry.setUserDestinationPrefix(
                USER_PREFIX
        );

        // 동일 세션에 대한 메시지 발행 순서 유지
        registry.setPreservePublishOrder(true);
    }

    // =====================================================
    // 5. WebSocket 연결 엔드포인트 설정
    // =====================================================

    @Override
    public void registerStompEndpoints(
            StompEndpointRegistry registry
    ) {

        registry.addEndpoint(WEBSOCKET_ENDPOINT)
                .setAllowedOriginPatterns(allowedOrigins);
    }

    // =====================================================
    // 6. Inbound 인터셉터 등록
    // =====================================================

    @Override
    public void configureClientInboundChannel(
            ChannelRegistration registration
    ) {

        // 등록 순서가 중요하다.
        //
        // 1. JWT 인증 및 채팅방 권한 검증
        // 2. 인증이 완료된 세션 정보 등록
        registration.interceptors(
                jwtStompInterceptor,
                jwtStompSessionInterceptor
        );
    }

    // =====================================================
    // 7. Outbound 인터셉터 등록
    // =====================================================

    @Override
    public void configureClientOutboundChannel(
            ChannelRegistration registration
    ) {

        // 서버에서 클라이언트로 메시지를 전달하기 전
        // JWT 만료, 회원 존재 및 채팅방 권한 검증
        registration.interceptors(
                jwtStompOutboundInterceptor
        );
    }

    // =====================================================
    // 8. WebSocket 전송 제한 설정
    // =====================================================

    @Override
    public void configureWebSocketTransport(
            WebSocketTransportRegistration registration
    ) {

        registration.setMessageSizeLimit(
                MESSAGE_SIZE_LIMIT
        );

        registration.setSendTimeLimit(
                SEND_TIME_LIMIT
        );

        registration.setSendBufferSizeLimit(
                SEND_BUFFER_SIZE_LIMIT
        );

        registration.setTimeToFirstMessage(
                FIRST_MESSAGE_TIME_LIMIT
        );
    }
}
