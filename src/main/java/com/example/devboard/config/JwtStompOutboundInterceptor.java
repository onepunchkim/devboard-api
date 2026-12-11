package com.example.devboard.config;

import com.example.devboard.entity.Member;
import com.example.devboard.exception.BusinessException;
import com.example.devboard.repository.MemberRepository;
import com.example.devboard.service.ChatService;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import org.springframework.messaging.Message;
import org.springframework.messaging.MessageChannel;
import org.springframework.messaging.simp.SimpMessageHeaderAccessor;
import org.springframework.messaging.simp.SimpMessageType;
import org.springframework.messaging.support.ChannelInterceptor;
import org.springframework.stereotype.Component;

import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 서버에서 클라이언트로 전달하는 채팅 메시지의
 * 수신 권한을 검증하는 인터셉터.
 */
@Component
public class JwtStompOutboundInterceptor
        implements ChannelInterceptor {

    private static final Logger log =
            LoggerFactory.getLogger(
                    JwtStompOutboundInterceptor.class
            );

    // 허용된 채팅 메시지 목적지
    private static final Pattern CHAT_DESTINATION_PATTERN =
            Pattern.compile(
                    "^/topic/chat/rooms/([1-9][0-9]*)$"
            );

    private final WebSocketSessionRegistry sessionRegistry;
    private final MemberRepository memberRepository;
    private final ChatService chatService;

    public JwtStompOutboundInterceptor(
            WebSocketSessionRegistry sessionRegistry,
            MemberRepository memberRepository,
            ChatService chatService
    ) {
        this.sessionRegistry = sessionRegistry;
        this.memberRepository = memberRepository;
        this.chatService = chatService;
    }

    // =====================================================
    // 1. 클라이언트 메시지 전달 전 권한 검증
    // =====================================================

    @Override
    public Message<?> preSend(
            Message<?> message,
            MessageChannel channel
    ) {

        // Outbound 메시지는 STOMP 헤더가 아닌
        // SIMP 헤더로 전달될 수도 있으므로 공통 헤더 사용
        SimpMessageType messageType =
                SimpMessageHeaderAccessor.getMessageType(
                        message.getHeaders()
                );

        // CONNECT_ACK, DISCONNECT_ACK, heartbeat 등
        // 채팅 데이터가 아닌 프로토콜 메시지는 그대로 전달
        if (!SimpMessageType.MESSAGE.equals(messageType)) {
            return message;
        }

        String destination =
                SimpMessageHeaderAccessor.getDestination(
                        message.getHeaders()
                );

        // 현재 서비스에서 허용하는 채팅 목적지만 전달
        Long roomId = extractRoomId(destination);

        if (roomId == null) {
            return null;
        }

        // 메시지를 수신할 WebSocket 세션 ID 조회
        String sessionId =
                SimpMessageHeaderAccessor.getSessionId(
                        message.getHeaders()
                );

        // 서버에 저장된 인증 정보 조회
        Optional<WebSocketSessionRegistry.SessionInfo> result =
                sessionRegistry.find(sessionId);

        // 인증 정보가 없는 세션에는 메시지를 전달하지 않는다.
        if (result.isEmpty()) {
            return null;
        }

        WebSocketSessionRegistry.SessionInfo sessionInfo =
                result.get();

        // JWT 만료 여부 검증
        if (sessionInfo.isExpired()) {

            sessionRegistry.remove(sessionId);

            return null;
        }

        try {

            // 회원 탈퇴 또는 이메일 변경 여부 검증
            if (!isValidMember(sessionInfo)) {

                sessionRegistry.remove(sessionId);

                return null;
            }

            // 현재도 해당 채팅방에 참여할 권한이 있는지 검증
            chatService.validateRoomMember(
                    roomId,
                    sessionInfo.memberId()
            );

            // DB 조회 중 JWT가 만료되었을 가능성 재확인
            if (sessionInfo.isExpired()) {

                sessionRegistry.remove(sessionId);

                return null;
            }

            // 모든 검증에 성공한 경우에만 메시지 전달
            return message;

        } catch (BusinessException e) {

            // 채팅방 미존재 또는 참여 권한 상실
            log.debug(
                    "채팅 메시지 수신 권한 검증 실패. "
                            + "roomId={}, memberId={}",
                    roomId,
                    sessionInfo.memberId()
            );

            return null;

        } catch (RuntimeException e) {

            // DB 장애 등 예상하지 못한 오류가 발생한 경우
            // 인증 여부를 확인할 수 없으므로 메시지 전달 차단
            log.error(
                    "채팅 메시지 수신 권한 검증 중 오류 발생. "
                            + "roomId={}, memberId={}",
                    roomId,
                    sessionInfo.memberId(),
                    e
            );

            return null;
        }
    }

    // =====================================================
    // 2. 실제 회원 정보 검증
    // =====================================================

    private boolean isValidMember(
            WebSocketSessionRegistry.SessionInfo sessionInfo
    ) {

        Optional<Member> member =
                memberRepository.findById(
                        sessionInfo.memberId()
                );

        // 회원이 존재하고 이메일이 일치해야 한다.
        return member.isPresent()
                && sessionInfo.email().equals(
                member.get().getEmail()
        );
    }

    // =====================================================
    // 3. 채팅방 목적지 검증
    // =====================================================

    private Long extractRoomId(String destination) {

        if (destination == null || destination.isBlank()) {
            return null;
        }

        Matcher matcher =
                CHAT_DESTINATION_PATTERN.matcher(destination);

        if (!matcher.matches()) {
            return null;
        }

        try {

            return Long.valueOf(matcher.group(1));

        } catch (NumberFormatException e) {

            // Long 범위를 초과한 채팅방 ID 차단
            return null;
        }
    }
}
