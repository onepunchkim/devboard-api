package com.example.devboard.config;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import org.springframework.messaging.support.MessageBuilder;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.messaging.SessionDisconnectEvent;

import java.time.Instant;

import static org.junit.jupiter.api.Assertions.*;

@DisplayName("WebSocket 세션 Registry 단위 테스트")
class WebSocketSessionRegistryTest {

    private WebSocketSessionRegistry sessionRegistry;

    // 테스트에서 공통으로 사용할 세션 및 회원 정보
    private static final String SESSION_ID = "session-1";

    private static final Long MEMBER_ID = 1L;

    private static final String EMAIL = "test@test.com";

    private Instant expiration;

    @BeforeEach
    void setUp() {

        // 테스트마다 새로운 Registry 생성
        sessionRegistry = new WebSocketSessionRegistry();

        // 현재 시간으로부터 1시간 이후 만료
        expiration = Instant.now().plusSeconds(3600);
    }

    // =====================================================
    // 1. 정상 세션 등록 및 조회 테스트
    // =====================================================

    @Test
    @DisplayName("유효한 세션 정보를 정상적으로 등록한다")
    void registerValidSession() {

        sessionRegistry.register(
                SESSION_ID,
                MEMBER_ID,
                EMAIL,
                expiration
        );

        WebSocketSessionRegistry.SessionInfo result =
                sessionRegistry.find(SESSION_ID)
                        .orElseThrow();

        assertAll(
                () -> assertEquals(
                        MEMBER_ID,
                        result.memberId()
                ),
                () -> assertEquals(
                        EMAIL,
                        result.email()
                ),
                () -> assertEquals(
                        expiration,
                        result.expiration()
                ),
                () -> assertFalse(result.isExpired())
        );
    }

    @Test
    @DisplayName("존재하지 않는 세션을 조회하면 빈 Optional을 반환한다")
    void findNonexistentSession() {

        assertTrue(
                sessionRegistry.find("unknown-session")
                        .isEmpty()
        );
    }

    @Test
    @DisplayName("여러 세션의 인증 정보를 독립적으로 관리한다")
    void registerMultipleSessions() {

        registerDefaultSession();

        sessionRegistry.register(
                "session-2",
                2L,
                "another@test.com",
                expiration
        );

        assertEquals(
                MEMBER_ID,
                sessionRegistry.find(SESSION_ID)
                        .orElseThrow()
                        .memberId()
        );

        assertEquals(
                2L,
                sessionRegistry.find("session-2")
                        .orElseThrow()
                        .memberId()
        );
    }

    @Test
    @DisplayName("동일한 회원의 여러 연결을 독립적으로 관리한다")
    void registerMultipleSessionsForSameMember() {

        registerDefaultSession();

        sessionRegistry.register(
                "session-2",
                MEMBER_ID,
                EMAIL,
                expiration
        );

        sessionRegistry.remove(SESSION_ID);

        assertTrue(
                sessionRegistry.find(SESSION_ID).isEmpty()
        );

        assertTrue(
                sessionRegistry.find("session-2").isPresent()
        );
    }

    @Test
    @DisplayName("동일한 세션 ID를 등록하면 기존 정보를 갱신한다")
    void registerSameSessionUpdatesInformation() {

        registerDefaultSession();

        Instant newExpiration =
                expiration.plusSeconds(3600);

        sessionRegistry.register(
                SESSION_ID,
                MEMBER_ID,
                EMAIL,
                newExpiration
        );

        assertEquals(
                newExpiration,
                sessionRegistry.find(SESSION_ID)
                        .orElseThrow()
                        .expiration()
        );
    }

    // =====================================================
    // 2. 잘못된 세션 ID 검증
    // =====================================================

    @Test
    @DisplayName("null 세션 ID 등록을 거부한다")
    void rejectNullSessionId() {

        assertInvalidRegistration(
                null,
                MEMBER_ID,
                EMAIL,
                expiration
        );
    }

    @Test
    @DisplayName("빈 세션 ID 등록을 거부한다")
    void rejectEmptySessionId() {

        assertInvalidRegistration(
                "",
                MEMBER_ID,
                EMAIL,
                expiration
        );
    }

    @Test
    @DisplayName("공백 세션 ID 등록을 거부한다")
    void rejectBlankSessionId() {

        assertInvalidRegistration(
                "   ",
                MEMBER_ID,
                EMAIL,
                expiration
        );
    }

    // =====================================================
    // 3. 잘못된 회원 ID 검증
    // =====================================================

    @Test
    @DisplayName("null 회원 ID 등록을 거부한다")
    void rejectNullMemberId() {

        assertInvalidRegistration(
                SESSION_ID,
                null,
                EMAIL,
                expiration
        );
    }

    @Test
    @DisplayName("0인 회원 ID 등록을 거부한다")
    void rejectZeroMemberId() {

        assertInvalidRegistration(
                SESSION_ID,
                0L,
                EMAIL,
                expiration
        );
    }

    @Test
    @DisplayName("음수 회원 ID 등록을 거부한다")
    void rejectNegativeMemberId() {

        assertInvalidRegistration(
                SESSION_ID,
                -1L,
                EMAIL,
                expiration
        );
    }

    // =====================================================
    // 4. 잘못된 이메일 검증
    // =====================================================

    @Test
    @DisplayName("null 이메일 등록을 거부한다")
    void rejectNullEmail() {

        assertInvalidRegistration(
                SESSION_ID,
                MEMBER_ID,
                null,
                expiration
        );
    }

    @Test
    @DisplayName("빈 이메일 등록을 거부한다")
    void rejectEmptyEmail() {

        assertInvalidRegistration(
                SESSION_ID,
                MEMBER_ID,
                "",
                expiration
        );
    }

    @Test
    @DisplayName("공백 이메일 등록을 거부한다")
    void rejectBlankEmail() {

        assertInvalidRegistration(
                SESSION_ID,
                MEMBER_ID,
                "   ",
                expiration
        );
    }

    // =====================================================
    // 5. JWT 만료 시간 검증
    // =====================================================

    @Test
    @DisplayName("만료 시간이 없는 세션 등록을 거부한다")
    void rejectNullExpiration() {

        assertInvalidRegistration(
                SESSION_ID,
                MEMBER_ID,
                EMAIL,
                null
        );
    }

    @Test
    @DisplayName("이미 만료된 JWT 세션 등록을 거부한다")
    void rejectExpiredSession() {

        assertInvalidRegistration(
                SESSION_ID,
                MEMBER_ID,
                EMAIL,
                Instant.now().minusSeconds(60)
        );
    }

    @Test
    @DisplayName("현재 시간과 동일한 만료 시간을 거부한다")
    void rejectCurrentExpiration() {

        assertInvalidRegistration(
                SESSION_ID,
                MEMBER_ID,
                EMAIL,
                Instant.now()
        );
    }

    @Test
    @DisplayName("유효한 JWT는 만료되지 않은 상태로 판단한다")
    void sessionInfoIsNotExpired() {

        WebSocketSessionRegistry.SessionInfo sessionInfo =
                new WebSocketSessionRegistry.SessionInfo(
                        MEMBER_ID,
                        EMAIL,
                        Instant.now().plusSeconds(3600)
                );

        assertFalse(sessionInfo.isExpired());
    }

    @Test
    @DisplayName("만료 시간이 지난 JWT는 만료 상태로 판단한다")
    void sessionInfoIsExpired() {

        WebSocketSessionRegistry.SessionInfo sessionInfo =
                new WebSocketSessionRegistry.SessionInfo(
                        MEMBER_ID,
                        EMAIL,
                        Instant.now().minusSeconds(60)
                );

        assertTrue(sessionInfo.isExpired());
    }

    @Test
    @DisplayName("현재 시간과 동일한 만료 시간은 만료 상태로 판단한다")
    void sessionInfoExpiresAtCurrentTime() {

        WebSocketSessionRegistry.SessionInfo sessionInfo =
                new WebSocketSessionRegistry.SessionInfo(
                        MEMBER_ID,
                        EMAIL,
                        Instant.now()
                );

        assertTrue(sessionInfo.isExpired());
    }

    // =====================================================
    // 6. 잘못된 세션 조회 테스트
    // =====================================================

    @Test
    @DisplayName("null 세션 ID 조회 시 빈 Optional을 반환한다")
    void findNullSessionId() {

        assertTrue(
                sessionRegistry.find(null).isEmpty()
        );
    }

    @Test
    @DisplayName("빈 세션 ID 조회 시 빈 Optional을 반환한다")
    void findEmptySessionId() {

        assertTrue(
                sessionRegistry.find("").isEmpty()
        );
    }

    @Test
    @DisplayName("공백 세션 ID 조회 시 빈 Optional을 반환한다")
    void findBlankSessionId() {

        assertTrue(
                sessionRegistry.find("   ").isEmpty()
        );
    }

    // =====================================================
    // 7. 세션 제거 테스트
    // =====================================================

    @Test
    @DisplayName("등록된 세션을 정상적으로 제거한다")
    void removeExistingSession() {

        registerDefaultSession();

        sessionRegistry.remove(SESSION_ID);

        assertTrue(
                sessionRegistry.find(SESSION_ID).isEmpty()
        );
    }

    @Test
    @DisplayName("존재하지 않는 세션을 제거해도 예외가 발생하지 않는다")
    void removeNonexistentSession() {

        assertDoesNotThrow(
                () -> sessionRegistry.remove("unknown-session")
        );
    }

    @Test
    @DisplayName("null 세션 ID 제거 시 예외가 발생하지 않는다")
    void removeNullSessionId() {

        assertDoesNotThrow(
                () -> sessionRegistry.remove(null)
        );
    }

    @Test
    @DisplayName("동일한 세션을 여러 번 제거해도 안전하다")
    void removeSessionRepeatedly() {

        registerDefaultSession();

        assertDoesNotThrow(() -> {

            sessionRegistry.remove(SESSION_ID);
            sessionRegistry.remove(SESSION_ID);
            sessionRegistry.remove(SESSION_ID);
        });

        assertTrue(
                sessionRegistry.find(SESSION_ID).isEmpty()
        );
    }

    @Test
    @DisplayName("특정 세션 제거 시 다른 세션에는 영향을 주지 않는다")
    void removeOnlyTargetSession() {

        registerDefaultSession();

        sessionRegistry.register(
                "session-2",
                2L,
                "another@test.com",
                expiration
        );

        sessionRegistry.remove(SESSION_ID);

        assertTrue(
                sessionRegistry.find(SESSION_ID).isEmpty()
        );

        assertTrue(
                sessionRegistry.find("session-2").isPresent()
        );
    }

    // =====================================================
    // 8. WebSocket 연결 종료 이벤트 테스트
    // =====================================================

    @Test
    @DisplayName("WebSocket 연결 종료 이벤트 발생 시 세션을 제거한다")
    void disconnectEventRemovesSession() {

        registerDefaultSession();

        SessionDisconnectEvent event =
                createDisconnectEvent(SESSION_ID);

        sessionRegistry.handleSessionDisconnect(event);

        assertTrue(
                sessionRegistry.find(SESSION_ID).isEmpty()
        );
    }

    @Test
    @DisplayName("동일한 연결 종료 이벤트가 반복되어도 안전하다")
    void duplicateDisconnectEventIsSafe() {

        registerDefaultSession();

        SessionDisconnectEvent event =
                createDisconnectEvent(SESSION_ID);

        assertDoesNotThrow(() -> {

            sessionRegistry.handleSessionDisconnect(event);
            sessionRegistry.handleSessionDisconnect(event);
        });

        assertTrue(
                sessionRegistry.find(SESSION_ID).isEmpty()
        );
    }

    @Test
    @DisplayName("등록되지 않은 세션의 종료 이벤트도 안전하게 처리한다")
    void unknownDisconnectEventIsSafe() {

        SessionDisconnectEvent event =
                createDisconnectEvent("unknown-session");

        assertDoesNotThrow(
                () -> sessionRegistry.handleSessionDisconnect(event)
        );
    }

    @Test
    @DisplayName("연결 종료 이벤트는 해당 세션만 제거한다")
    void disconnectEventRemovesOnlyTargetSession() {

        registerDefaultSession();

        sessionRegistry.register(
                "session-2",
                2L,
                "another@test.com",
                expiration
        );

        sessionRegistry.handleSessionDisconnect(
                createDisconnectEvent(SESSION_ID)
        );

        assertTrue(
                sessionRegistry.find(SESSION_ID).isEmpty()
        );

        assertTrue(
                sessionRegistry.find("session-2").isPresent()
        );
    }

    // =====================================================
    // 9. 기존 인증 정보 보호 테스트
    // =====================================================

    @Test
    @DisplayName("잘못된 재등록 요청은 기존 세션 정보를 변경하지 않는다")
    void invalidRegistrationPreservesExistingSession() {

        registerDefaultSession();

        assertThrows(
                IllegalArgumentException.class,
                () -> sessionRegistry.register(
                        SESSION_ID,
                        MEMBER_ID,
                        EMAIL,
                        Instant.now().minusSeconds(60)
                )
        );

        WebSocketSessionRegistry.SessionInfo result =
                sessionRegistry.find(SESSION_ID)
                        .orElseThrow();

        assertEquals(expiration, result.expiration());
        assertEquals(MEMBER_ID, result.memberId());
        assertEquals(EMAIL, result.email());
    }

    // =====================================================
    // 10. 테스트 공통 메서드
    // =====================================================

    // 정상적인 기본 세션 등록
    private void registerDefaultSession() {

        sessionRegistry.register(
                SESSION_ID,
                MEMBER_ID,
                EMAIL,
                expiration
        );
    }

    // 잘못된 세션 등록 요청의 공통 검증
    private void assertInvalidRegistration(
            String sessionId,
            Long memberId,
            String email,
            Instant expiration
    ) {

        IllegalArgumentException exception =
                assertThrows(
                        IllegalArgumentException.class,
                        () -> sessionRegistry.register(
                                sessionId,
                                memberId,
                                email,
                                expiration
                        )
                );

        // 예외 메시지까지 정확하게 검증
        assertEquals(
                "유효하지 않은 WebSocket 세션 정보입니다.",
                exception.getMessage()
        );

        // 잘못된 인증 정보가 저장되지 않았는지 확인
        assertTrue(
                sessionRegistry.find(sessionId).isEmpty()
        );
    }

    // WebSocket 연결 종료 이벤트 생성
    private SessionDisconnectEvent createDisconnectEvent(
            String sessionId
    ) {

        return new SessionDisconnectEvent(
                this,
                MessageBuilder.withPayload(new byte[0])
                        .build(),
                sessionId,
                CloseStatus.NORMAL
        );
    }
}
