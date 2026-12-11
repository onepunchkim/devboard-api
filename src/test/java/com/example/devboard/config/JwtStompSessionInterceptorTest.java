package com.example.devboard.config;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import org.springframework.messaging.Message;
import org.springframework.messaging.MessageChannel;
import org.springframework.messaging.simp.stomp.StompCommand;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.messaging.support.MessageBuilder;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;

import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
@DisplayName("STOMP 세션 등록 인터셉터 단위 테스트")
class JwtStompSessionInterceptorTest {

    // =====================================================
    // 1. 테스트 공통 상수
    // =====================================================

    private static final String SESSION_ID = "session-1";

    private static final Long MEMBER_ID = 1L;

    private static final String EMAIL = "test@test.com";

    private static final String JWT_EXPIRATION_ATTRIBUTE =
            "devboard.jwt.expiration";

    private static final Instant EXPIRATION =
            Instant.parse("2099-01-01T00:00:00Z");

    // =====================================================
    // 2. Mock 객체 및 테스트 대상
    // =====================================================

    @Mock
    private WebSocketSessionRegistry sessionRegistry;

    @Mock
    private MessageChannel channel;

    @InjectMocks
    private JwtStompSessionInterceptor interceptor;

    // =====================================================
    // 3. 정상 세션 등록 테스트
    // =====================================================

    @Test
    @DisplayName("정상 CONNECT 요청의 세션 정보를 등록한다")
    void connectRegistersSession() {

        StompHeaderAccessor accessor =
                createAuthenticatedAccessor(StompCommand.CONNECT);

        Message<?> message = createMessage(accessor);

        Message<?> result =
                interceptor.preSend(message, channel);

        // 기존 메시지가 변경되지 않았는지 확인
        assertSame(message, result);

        // 인증된 세션 정보가 정확히 등록되는지 확인
        verify(sessionRegistry).register(
                SESSION_ID,
                MEMBER_ID,
                EMAIL,
                EXPIRATION
        );

        verifyNoMoreInteractions(sessionRegistry);
    }

    @Test
    @DisplayName("정상 STOMP 연결 요청의 세션 정보를 등록한다")
    void stompRegistersSession() {

        StompHeaderAccessor accessor =
                createAuthenticatedAccessor(StompCommand.STOMP);

        Message<?> message = createMessage(accessor);

        assertSame(
                message,
                interceptor.preSend(message, channel)
        );

        verify(sessionRegistry).register(
                SESSION_ID,
                MEMBER_ID,
                EMAIL,
                EXPIRATION
        );

        verifyNoMoreInteractions(sessionRegistry);
    }

    @Test
    @DisplayName("서로 다른 세션의 인증 정보를 정확히 전달한다")
    void registersDifferentSessions() {

        StompHeaderAccessor first =
                createAuthenticatedAccessor(StompCommand.CONNECT);

        StompHeaderAccessor second =
                createAuthenticatedAccessor(StompCommand.CONNECT);

        second.setSessionId("session-2");

        UsernamePasswordAuthenticationToken authentication =
                new UsernamePasswordAuthenticationToken(
                        "another@test.com",
                        null,
                        List.of(
                                new SimpleGrantedAuthority("ROLE_USER")
                        )
                );

        authentication.setDetails(2L);

        second.setUser(authentication);

        interceptor.preSend(createMessage(first), channel);

        interceptor.preSend(createMessage(second), channel);

        verify(sessionRegistry).register(
                SESSION_ID,
                MEMBER_ID,
                EMAIL,
                EXPIRATION
        );

        verify(sessionRegistry).register(
                "session-2",
                2L,
                "another@test.com",
                EXPIRATION
        );

        verifyNoMoreInteractions(sessionRegistry);
    }

    // =====================================================
    // 4. 인증 정보 검증
    // =====================================================

    @Test
    @DisplayName("인증 정보가 없는 CONNECT 요청을 거부한다")
    void rejectsMissingAuthentication() {

        StompHeaderAccessor accessor =
                createAuthenticatedAccessor(StompCommand.CONNECT);

        accessor.setUser(null);

        assertRejected(
                accessor,
                "WebSocket 인증 정보를 확인할 수 없습니다."
        );
    }

    @Test
    @DisplayName("Authentication 타입이 아닌 Principal을 거부한다")
    void rejectsInvalidPrincipalType() {

        StompHeaderAccessor accessor =
                createAuthenticatedAccessor(StompCommand.CONNECT);

        // Authentication이 아닌 일반 Principal 등록
        accessor.setUser(() -> EMAIL);

        assertRejected(
                accessor,
                "WebSocket 인증 정보를 확인할 수 없습니다."
        );
    }

    @Test
    @DisplayName("인증되지 않은 Authentication을 거부한다")
    void rejectsUnauthenticatedUser() {

        StompHeaderAccessor accessor =
                createAuthenticatedAccessor(StompCommand.CONNECT);

        // 인자 2개 생성자는 인증되지 않은 상태를 생성한다.
        UsernamePasswordAuthenticationToken authentication =
                new UsernamePasswordAuthenticationToken(
                        EMAIL,
                        null
                );

        authentication.setDetails(MEMBER_ID);

        accessor.setUser(authentication);

        assertRejected(
                accessor,
                "WebSocket 인증 정보를 확인할 수 없습니다."
        );
    }

    // =====================================================
    // 5. 회원 ID 검증
    // =====================================================

    @Test
    @DisplayName("회원 ID가 없는 인증 정보를 거부한다")
    void rejectsMissingMemberId() {

        StompHeaderAccessor accessor =
                createAuthenticatedAccessor(StompCommand.CONNECT);

        setAuthenticationDetails(accessor, null);

        assertRejected(
                accessor,
                "회원 ID를 확인할 수 없습니다."
        );
    }

    @Test
    @DisplayName("문자열 타입의 회원 ID를 거부한다")
    void rejectsStringMemberId() {

        StompHeaderAccessor accessor =
                createAuthenticatedAccessor(StompCommand.CONNECT);

        setAuthenticationDetails(accessor, "1");

        assertRejected(
                accessor,
                "회원 ID를 확인할 수 없습니다."
        );
    }

    @Test
    @DisplayName("Integer 타입의 회원 ID를 거부한다")
    void rejectsIntegerMemberId() {

        StompHeaderAccessor accessor =
                createAuthenticatedAccessor(StompCommand.CONNECT);

        setAuthenticationDetails(accessor, 1);

        assertRejected(
                accessor,
                "회원 ID를 확인할 수 없습니다."
        );
    }

    @Test
    @DisplayName("회원 ID가 0이면 거부한다")
    void rejectsZeroMemberId() {

        StompHeaderAccessor accessor =
                createAuthenticatedAccessor(StompCommand.CONNECT);

        setAuthenticationDetails(accessor, 0L);

        assertRejected(
                accessor,
                "회원 ID를 확인할 수 없습니다."
        );
    }

    @Test
    @DisplayName("회원 ID가 음수이면 거부한다")
    void rejectsNegativeMemberId() {

        StompHeaderAccessor accessor =
                createAuthenticatedAccessor(StompCommand.CONNECT);

        setAuthenticationDetails(accessor, -1L);

        assertRejected(
                accessor,
                "회원 ID를 확인할 수 없습니다."
        );
    }

    // =====================================================
    // 6. WebSocket 세션 속성 검증
    // =====================================================

    @Test
    @DisplayName("WebSocket 세션 속성이 없으면 거부한다")
    void rejectsMissingSessionAttributes() {

        StompHeaderAccessor accessor =
                createAuthenticatedAccessor(StompCommand.CONNECT);

        accessor.setSessionAttributes(null);

        assertRejected(
                accessor,
                "WebSocket 세션 정보를 확인할 수 없습니다."
        );
    }

    @Test
    @DisplayName("세션 속성에 JWT 만료 정보가 없으면 거부한다")
    void rejectsMissingExpiration() {

        StompHeaderAccessor accessor =
                createAuthenticatedAccessor(StompCommand.CONNECT);

        accessor.setSessionAttributes(new HashMap<>());

        assertRejected(
                accessor,
                "JWT 만료 정보를 확인할 수 없습니다."
        );
    }

    @Test
    @DisplayName("JWT 만료 정보가 null이면 거부한다")
    void rejectsNullExpiration() {

        StompHeaderAccessor accessor =
                createAuthenticatedAccessor(StompCommand.CONNECT);

        Map<String, Object> attributes = new HashMap<>();

        attributes.put(JWT_EXPIRATION_ATTRIBUTE, null);

        accessor.setSessionAttributes(attributes);

        assertRejected(
                accessor,
                "JWT 만료 정보를 확인할 수 없습니다."
        );
    }

    @Test
    @DisplayName("JWT 만료 정보가 문자열이면 거부한다")
    void rejectsStringExpiration() {

        StompHeaderAccessor accessor =
                createAuthenticatedAccessor(StompCommand.CONNECT);

        Map<String, Object> attributes = new HashMap<>();

        attributes.put(
                JWT_EXPIRATION_ATTRIBUTE,
                EXPIRATION.toString()
        );

        accessor.setSessionAttributes(attributes);

        assertRejected(
                accessor,
                "JWT 만료 정보를 확인할 수 없습니다."
        );
    }

    @Test
    @DisplayName("JWT 만료 정보가 Long 타입이면 거부한다")
    void rejectsLongExpiration() {

        StompHeaderAccessor accessor =
                createAuthenticatedAccessor(StompCommand.CONNECT);

        Map<String, Object> attributes = new HashMap<>();

        attributes.put(
                JWT_EXPIRATION_ATTRIBUTE,
                EXPIRATION.toEpochMilli()
        );

        accessor.setSessionAttributes(attributes);

        assertRejected(
                accessor,
                "JWT 만료 정보를 확인할 수 없습니다."
        );
    }

    // =====================================================
    // 7. 연결 요청 이외의 메시지 처리
    // =====================================================

    @Test
    @DisplayName("SEND 요청은 세션 등록 없이 전달한다")
    void sendPassesThrough() {

        assertPassThrough(StompCommand.SEND);
    }

    @Test
    @DisplayName("SUBSCRIBE 요청은 세션 등록 없이 전달한다")
    void subscribePassesThrough() {

        assertPassThrough(StompCommand.SUBSCRIBE);
    }

    @Test
    @DisplayName("UNSUBSCRIBE 요청은 세션 등록 없이 전달한다")
    void unsubscribePassesThrough() {

        assertPassThrough(StompCommand.UNSUBSCRIBE);
    }

    @Test
    @DisplayName("DISCONNECT 요청은 세션 등록 없이 전달한다")
    void disconnectPassesThrough() {

        assertPassThrough(StompCommand.DISCONNECT);
    }

    @Test
    @DisplayName("ACK 요청은 세션 등록 없이 전달한다")
    void ackPassesThrough() {

        assertPassThrough(StompCommand.ACK);
    }

    @Test
    @DisplayName("NACK 요청은 세션 등록 없이 전달한다")
    void nackPassesThrough() {

        assertPassThrough(StompCommand.NACK);
    }

    @Test
    @DisplayName("STOMP 헤더가 없는 메시지는 그대로 전달한다")
    void messageWithoutStompHeaderPassesThrough() {

        Message<?> message =
                MessageBuilder.withPayload(new byte[0])
                        .build();

        assertSame(
                message,
                interceptor.preSend(message, channel)
        );

        verifyNoInteractions(sessionRegistry);
    }

    // =====================================================
    // 8. Registry 등록 실패 처리
    // =====================================================

    @Test
    @DisplayName("Registry 등록 실패 시 기존 예외를 그대로 전달한다")
    void registryFailurePropagates() {

        StompHeaderAccessor accessor =
                createAuthenticatedAccessor(StompCommand.CONNECT);

        IllegalArgumentException expected =
                new IllegalArgumentException(
                        "유효하지 않은 WebSocket 세션 정보입니다."
                );

        doThrow(expected)
                .when(sessionRegistry)
                .register(
                        SESSION_ID,
                        MEMBER_ID,
                        EMAIL,
                        EXPIRATION
                );

        IllegalArgumentException actual =
                assertThrows(
                        IllegalArgumentException.class,
                        () -> interceptor.preSend(
                                createMessage(accessor),
                                channel
                        )
                );

        // Registry에서 발생한 예외를 변경하지 않는지 확인
        assertSame(expected, actual);

        verify(sessionRegistry).register(
                SESSION_ID,
                MEMBER_ID,
                EMAIL,
                EXPIRATION
        );

        verifyNoMoreInteractions(sessionRegistry);
    }

    @Test
    @DisplayName("세션 ID 누락으로 Registry 등록에 실패하면 예외를 전달한다")
    void missingSessionIdRegistryFailurePropagates() {

        StompHeaderAccessor accessor =
                createAuthenticatedAccessor(StompCommand.CONNECT);

        accessor.setSessionId(null);

        IllegalArgumentException expected =
                new IllegalArgumentException(
                        "유효하지 않은 WebSocket 세션 정보입니다."
                );

        doThrow(expected)
                .when(sessionRegistry)
                .register(
                        null,
                        MEMBER_ID,
                        EMAIL,
                        EXPIRATION
                );

        IllegalArgumentException actual =
                assertThrows(
                        IllegalArgumentException.class,
                        () -> interceptor.preSend(
                                createMessage(accessor),
                                channel
                        )
                );

        assertSame(expected, actual);

        verify(sessionRegistry).register(
                null,
                MEMBER_ID,
                EMAIL,
                EXPIRATION
        );
    }

    @Test
    @DisplayName("만료된 JWT로 Registry 등록에 실패하면 예외를 전달한다")
    void expiredSessionRegistryFailurePropagates() {

        StompHeaderAccessor accessor =
                createAuthenticatedAccessor(StompCommand.CONNECT);

        Instant expiredAt =
                Instant.now().minusSeconds(60);

        Map<String, Object> attributes = new HashMap<>();

        attributes.put(
                JWT_EXPIRATION_ATTRIBUTE,
                expiredAt
        );

        accessor.setSessionAttributes(attributes);

        IllegalArgumentException expected =
                new IllegalArgumentException(
                        "유효하지 않은 WebSocket 세션 정보입니다."
                );

        doThrow(expected)
                .when(sessionRegistry)
                .register(
                        SESSION_ID,
                        MEMBER_ID,
                        EMAIL,
                        expiredAt
                );

        IllegalArgumentException actual =
                assertThrows(
                        IllegalArgumentException.class,
                        () -> interceptor.preSend(
                                createMessage(accessor),
                                channel
                        )
                );

        assertSame(expected, actual);

        verify(sessionRegistry).register(
                SESSION_ID,
                MEMBER_ID,
                EMAIL,
                expiredAt
        );
    }

    // =====================================================
    // 9. 테스트 공통 메서드
    // =====================================================

    /**
     * JWT 인증이 완료된 STOMP 헤더를 생성한다.
     */
    private StompHeaderAccessor createAuthenticatedAccessor(
            StompCommand command
    ) {

        StompHeaderAccessor accessor =
                StompHeaderAccessor.create(command);

        accessor.setSessionId(SESSION_ID);

        // 기존 JWT 인터셉터가 생성하는 인증 객체와 동일한 구조
        UsernamePasswordAuthenticationToken authentication =
                new UsernamePasswordAuthenticationToken(
                        EMAIL,
                        null,
                        List.of(
                                new SimpleGrantedAuthority("ROLE_USER")
                        )
                );

        authentication.setDetails(MEMBER_ID);

        accessor.setUser(authentication);

        // 기존 JWT 인터셉터가 저장하는 만료 시간 설정
        Map<String, Object> attributes = new HashMap<>();

        attributes.put(
                JWT_EXPIRATION_ATTRIBUTE,
                EXPIRATION
        );

        accessor.setSessionAttributes(attributes);

        return accessor;
    }

    /**
     * 인증 객체의 회원 ID를 변경한다.
     */
    private void setAuthenticationDetails(
            StompHeaderAccessor accessor,
            Object details
    ) {

        UsernamePasswordAuthenticationToken authentication =
                (UsernamePasswordAuthenticationToken)
                        accessor.getUser();

        authentication.setDetails(details);
    }

    /**
     * STOMP 헤더를 포함하는 테스트 메시지를 생성한다.
     */
    private Message<?> createMessage(
            StompHeaderAccessor accessor
    ) {

        // 기존 HeaderAccessor를 조회할 수 있도록 유지
        accessor.setLeaveMutable(true);

        return MessageBuilder.createMessage(
                new byte[0],
                accessor.getMessageHeaders()
        );
    }

    /**
     * 잘못된 연결 요청의 예외 및 Registry 미호출을 검증한다.
     */
    private void assertRejected(
            StompHeaderAccessor accessor,
            String expectedMessage
    ) {

        Message<?> message = createMessage(accessor);

        IllegalArgumentException exception =
                assertThrows(
                        IllegalArgumentException.class,
                        () -> interceptor.preSend(
                                message,
                                channel
                        )
                );

        assertEquals(
                expectedMessage,
                exception.getMessage()
        );

        // 잘못된 인증 정보는 Registry에 등록하면 안 된다.
        verifyNoInteractions(sessionRegistry);
    }

    /**
     * 연결 요청 이외의 메시지가 변경 없이 전달되는지 검증한다.
     */
    private void assertPassThrough(
            StompCommand command
    ) {

        StompHeaderAccessor accessor =
                StompHeaderAccessor.create(command);

        Message<?> message = createMessage(accessor);

        assertSame(
                message,
                interceptor.preSend(message, channel)
        );

        // 연결 요청이 아니므로 세션 등록을 수행하지 않는다.
        verifyNoInteractions(sessionRegistry);
    }
}
