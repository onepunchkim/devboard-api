package com.example.devboard.config;

import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.messaging.SessionDisconnectEvent;

import java.time.Instant;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

/**
 * WebSocket 세션별 JWT 인증 정보를 관리한다.
 *
 * JWT 원문은 저장하지 않고 회원 ID, 이메일,
 * JWT 만료 시간만 저장한다.
 */
@Component
public class WebSocketSessionRegistry {

    // 여러 WebSocket 요청에서 동시에 접근할 수 있으므로
    // 스레드 안전한 ConcurrentHashMap 사용
    private final ConcurrentMap<String, SessionInfo> sessions =
            new ConcurrentHashMap<>();

    // =====================================================
    // 1. 인증된 WebSocket 세션 등록
    // =====================================================

    public void register(
            String sessionId,
            Long memberId,
            String email,
            Instant expiration
    ) {

        // 잘못된 세션 정보 등록 방지
        if (sessionId == null || sessionId.isBlank()
                || memberId == null || memberId <= 0
                || email == null || email.isBlank()
                || expiration == null
                || !expiration.isAfter(Instant.now())) {

            throw new IllegalArgumentException(
                    "유효하지 않은 WebSocket 세션 정보입니다."
            );
        }

        sessions.put(
                sessionId,
                new SessionInfo(
                        memberId,
                        email,
                        expiration
                )
        );
    }

    // =====================================================
    // 2. 세션 인증 정보 조회
    // =====================================================

    public Optional<SessionInfo> find(String sessionId) {

        if (sessionId == null || sessionId.isBlank()) {
            return Optional.empty();
        }

        return Optional.ofNullable(
                sessions.get(sessionId)
        );
    }

    // =====================================================
    // 3. 세션 인증 정보 제거
    // =====================================================

    public void remove(String sessionId) {

        if (sessionId != null) {
            sessions.remove(sessionId);
        }
    }

    // =====================================================
    // 4. WebSocket 연결 종료 이벤트 처리
    // =====================================================

    @EventListener
    public void handleSessionDisconnect(
            SessionDisconnectEvent event
    ) {

        // 연결 종료 시 저장된 인증 정보 제거
        // 동일한 종료 이벤트가 여러 번 발생해도 안전하다.
        remove(event.getSessionId());
    }

    // =====================================================
    // 5. 세션 인증 정보 DTO
    // =====================================================

    public record SessionInfo(
            Long memberId,
            String email,
            Instant expiration
    ) {

        // JWT 만료 여부 확인
        public boolean isExpired() {
            return !expiration.isAfter(Instant.now());
        }
    }
}
