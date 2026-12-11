package com.example.devboard.config;

import org.springframework.messaging.Message;
import org.springframework.messaging.MessageChannel;
import org.springframework.messaging.simp.stomp.StompCommand;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.messaging.support.ChannelInterceptor;
import org.springframework.messaging.support.MessageHeaderAccessor;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.Map;

/**
 * JWT 인증이 완료된 WebSocket 세션 정보를 등록한다.
 *
 * 반드시 JwtStompInterceptor 이후에 실행되어야 한다.
 */
@Component
public class JwtStompSessionInterceptor
        implements ChannelInterceptor {

    // 기존 JwtStompInterceptor에서 사용하는 세션 속성 키
    private static final String JWT_EXPIRATION_ATTRIBUTE =
            "devboard.jwt.expiration";

    private final WebSocketSessionRegistry sessionRegistry;

    public JwtStompSessionInterceptor(
            WebSocketSessionRegistry sessionRegistry
    ) {
        this.sessionRegistry = sessionRegistry;
    }

    @Override
    public Message<?> preSend(
            Message<?> message,
            MessageChannel channel
    ) {

        StompHeaderAccessor accessor =
                MessageHeaderAccessor.getAccessor(
                        message,
                        StompHeaderAccessor.class
                );

        // STOMP 헤더가 없는 메시지는 그대로 전달
        if (accessor == null) {
            return message;
        }

        StompCommand command = accessor.getCommand();

        // 연결 요청에서만 인증 정보 등록
        if (!StompCommand.CONNECT.equals(command)
                && !StompCommand.STOMP.equals(command)) {

            return message;
        }

        // 앞선 JWT 인터셉터에서 인증이 완료되었는지 확인
        if (!(accessor.getUser()
                instanceof Authentication authentication)
                || !authentication.isAuthenticated()) {

            throw new IllegalArgumentException(
                    "WebSocket 인증 정보를 확인할 수 없습니다."
            );
        }

        // 인증 객체에서 회원 ID 추출
        if (!(authentication.getDetails()
                instanceof Long memberId)
                || memberId <= 0) {

            throw new IllegalArgumentException(
                    "회원 ID를 확인할 수 없습니다."
            );
        }

        // 서버에서 관리하는 WebSocket 세션 속성 조회
        Map<String, Object> attributes =
                accessor.getSessionAttributes();

        if (attributes == null) {

            throw new IllegalArgumentException(
                    "WebSocket 세션 정보를 확인할 수 없습니다."
            );
        }

        // 기존 JWT 인터셉터에서 저장한 만료 시간 조회
        Object expiration =
                attributes.get(JWT_EXPIRATION_ATTRIBUTE);

        if (!(expiration instanceof Instant expiresAt)) {

            throw new IllegalArgumentException(
                    "JWT 만료 정보를 확인할 수 없습니다."
            );
        }

        // 인증된 세션 정보를 서버에 등록
        sessionRegistry.register(
                accessor.getSessionId(),
                memberId,
                authentication.getName(),
                expiresAt
        );

        return message;
    }
}
