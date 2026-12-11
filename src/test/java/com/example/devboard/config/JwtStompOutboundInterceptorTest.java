package com.example.devboard.config;

import com.example.devboard.entity.Member;
import com.example.devboard.exception.BusinessException;
import com.example.devboard.exception.ErrorCode;
import com.example.devboard.repository.MemberRepository;
import com.example.devboard.service.ChatService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.messaging.Message;
import org.springframework.messaging.MessageChannel;
import org.springframework.messaging.simp.SimpMessageHeaderAccessor;
import org.springframework.messaging.simp.SimpMessageType;
import org.springframework.messaging.support.MessageBuilder;

import java.time.Instant;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
@DisplayName("STOMP 메시지 수신 권한 단위 테스트")
class JwtStompOutboundInterceptorTest {
    private static final String SESSION_ID = "session-1";
    private static final Long MEMBER_ID = 1L;
    private static final Long ROOM_ID = 10L;
    private static final String EMAIL = "test@test.com";
    private static final String DESTINATION = "/topic/chat/rooms/10";

    @Mock private WebSocketSessionRegistry sessionRegistry;
    @Mock private MemberRepository memberRepository;
    @Mock private ChatService chatService;
    @Mock private MessageChannel channel;
    @InjectMocks private JwtStompOutboundInterceptor interceptor;

    // 1. 정상 메시지 및 인증 검증 순서
    @Test
    void validSessionAllowsMessage() {
        stubValidSession();
        stubMember(EMAIL);
        Message<?> message = chatMessage();
        assertSame(message, interceptor.preSend(message, channel));
        var order = inOrder(sessionRegistry, memberRepository, chatService);
        order.verify(sessionRegistry).find(SESSION_ID);
        order.verify(memberRepository).findById(MEMBER_ID);
        order.verify(chatService).validateRoomMember(ROOM_ID, MEMBER_ID);
        verify(sessionRegistry, never()).remove(anyString());
    }

    @Test
    void differentRoomIdIsExtracted() {
        stubValidSession();
        stubMember(EMAIL);
        Message<?> message = message(SimpMessageType.MESSAGE, "/topic/chat/rooms/99", SESSION_ID);
        assertSame(message, interceptor.preSend(message, channel));
        verify(chatService).validateRoomMember(99L, MEMBER_ID);
    }

    // 2. 세션 누락 및 JWT 만료 검증
    @Test
    void unknownSessionIsBlocked() {
        when(sessionRegistry.find(SESSION_ID)).thenReturn(Optional.empty());
        assertNull(interceptor.preSend(chatMessage(), channel));
        verifyNoInteractions(memberRepository, chatService);
        verify(sessionRegistry, never()).remove(anyString());
    }

    @Test
    void missingSessionIdIsBlocked() {
        when(sessionRegistry.find(null)).thenReturn(Optional.empty());
        assertNull(interceptor.preSend(message(SimpMessageType.MESSAGE, DESTINATION, null), channel));
        verifyNoInteractions(memberRepository, chatService);
    }

    @Test
    void blankSessionIdIsBlocked() {
        when(sessionRegistry.find(" ")).thenReturn(Optional.empty());
        assertNull(interceptor.preSend(message(SimpMessageType.MESSAGE, DESTINATION, " "), channel));
        verifyNoInteractions(memberRepository, chatService);
    }

    @Test
    void expiredSessionIsBlockedAndRemoved() {
        var info = new WebSocketSessionRegistry.SessionInfo(MEMBER_ID, EMAIL, Instant.now().minusSeconds(60));
        when(sessionRegistry.find(SESSION_ID)).thenReturn(Optional.of(info));
        assertNull(interceptor.preSend(chatMessage(), channel));
        verify(sessionRegistry).remove(SESSION_ID);
        verifyNoInteractions(memberRepository, chatService);
    }

    @Test
    void expirationDuringAuthorizationIsBlocked() {
        // 대기 없이 두 번째 만료 검사 분기를 재현한다.
        var info = mock(WebSocketSessionRegistry.SessionInfo.class);
        when(info.isExpired()).thenReturn(false, true);
        when(info.memberId()).thenReturn(MEMBER_ID);
        when(info.email()).thenReturn(EMAIL);
        when(sessionRegistry.find(SESSION_ID)).thenReturn(Optional.of(info));
        stubMember(EMAIL);
        assertNull(interceptor.preSend(chatMessage(), channel));
        verify(chatService).validateRoomMember(ROOM_ID, MEMBER_ID);
        verify(info, times(2)).isExpired();
        verify(sessionRegistry).remove(SESSION_ID);
    }

    // 3. 회원 탈퇴 및 이메일 변경 검증
    @Test
    void deletedMemberIsBlockedAndRemoved() {
        stubValidSession();
        when(memberRepository.findById(MEMBER_ID)).thenReturn(Optional.empty());
        assertNull(interceptor.preSend(chatMessage(), channel));
        verify(sessionRegistry).remove(SESSION_ID);
        verifyNoInteractions(chatService);
    }

    @Test
    void changedEmailIsBlockedAndRemoved() {
        stubValidSession();
        stubMember("changed@test.com");
        assertNull(interceptor.preSend(chatMessage(), channel));
        verify(sessionRegistry).remove(SESSION_ID);
        verifyNoInteractions(chatService);
    }

    // 4. 채팅방 권한 및 장애 발생 시 Fail-Closed 검증
    @Test
    void outsiderIsBlocked() {
        assertRoomFailure(ErrorCode.CHAT_ROOM_ACCESS_DENIED);
    }

    @Test
    void missingRoomIsBlocked() {
        assertRoomFailure(ErrorCode.CHAT_ROOM_NOT_FOUND);
    }

    @Test
    void memberDatabaseFailureIsBlocked() {
        stubValidSession();
        when(memberRepository.findById(MEMBER_ID)).thenThrow(new DataAccessResourceFailureException("test DB failure"));
        assertNull(interceptor.preSend(chatMessage(), channel));
        verifyNoInteractions(chatService);
        verify(sessionRegistry, never()).remove(anyString());
    }

    @Test
    void roomDatabaseFailureIsBlocked() {
        stubValidSession();
        stubMember(EMAIL);
        doThrow(new DataAccessResourceFailureException("test DB failure"))
                .when(chatService).validateRoomMember(ROOM_ID, MEMBER_ID);
        assertNull(interceptor.preSend(chatMessage(), channel));
        verify(chatService).validateRoomMember(ROOM_ID, MEMBER_ID);
        verify(sessionRegistry, never()).remove(anyString());
    }

    // 5. 허용되지 않은 목적지는 DB 조회 전에 차단한다.
    @Test void nullDestinationIsBlocked() { assertInvalidDestination(null); }
    @Test void emptyDestinationIsBlocked() { assertInvalidDestination(""); }
    @Test void blankDestinationIsBlocked() { assertInvalidDestination("   "); }
    @Test void applicationDestinationIsBlocked() { assertInvalidDestination("/app/chat/rooms/10/messages"); }
    @Test void queueDestinationIsBlocked() { assertInvalidDestination("/queue/chat"); }
    @Test void userDestinationIsBlocked() { assertInvalidDestination("/user/queue/chat"); }
    @Test void wildcardDestinationIsBlocked() { assertInvalidDestination("/topic/chat/rooms/*"); }
    @Test void zeroRoomIdIsBlocked() { assertInvalidDestination("/topic/chat/rooms/0"); }
    @Test void negativeRoomIdIsBlocked() { assertInvalidDestination("/topic/chat/rooms/-1"); }
    @Test void leadingZeroRoomIdIsBlocked() { assertInvalidDestination("/topic/chat/rooms/01"); }
    @Test void overflowRoomIdIsBlocked() { assertInvalidDestination("/topic/chat/rooms/9223372036854775808"); }
    @Test void trailingSlashIsBlocked() { assertInvalidDestination("/topic/chat/rooms/10/"); }
    @Test void extraPathIsBlocked() { assertInvalidDestination("/topic/chat/rooms/10/messages"); }

    // 6. 프로토콜 제어 메시지는 인증 조회 없이 통과한다.
    @Test void connectAckPasses() { assertControlMessage(SimpMessageType.CONNECT_ACK); }
    @Test void disconnectAckPasses() { assertControlMessage(SimpMessageType.DISCONNECT_ACK); }
    @Test void heartbeatPasses() { assertControlMessage(SimpMessageType.HEARTBEAT); }
    @Test void otherMessagePasses() { assertControlMessage(SimpMessageType.OTHER); }

    @Test
    void messageWithoutSimpHeadersPasses() {
        Message<?> message = MessageBuilder.withPayload(new byte[0]).build();
        assertSame(message, interceptor.preSend(message, channel));
        verifyNoInteractions(sessionRegistry, memberRepository, chatService);
    }

    // 7. 공통 테스트 헬퍼
    private void stubValidSession() {
        var info = new WebSocketSessionRegistry.SessionInfo(MEMBER_ID, EMAIL, Instant.now().plusSeconds(3600));
        when(sessionRegistry.find(SESSION_ID)).thenReturn(Optional.of(info));
    }

    private void stubMember(String email) {
        Member member = mock(Member.class);
        when(member.getEmail()).thenReturn(email);
        when(memberRepository.findById(MEMBER_ID)).thenReturn(Optional.of(member));
    }

    private Message<?> chatMessage() {
        return message(SimpMessageType.MESSAGE, DESTINATION, SESSION_ID);
    }

    // 실제 브로커의 Outbound 메시지와 같은 SIMP 헤더를 구성한다.
    private Message<?> message(SimpMessageType type, String destination, String sessionId) {
        SimpMessageHeaderAccessor accessor = SimpMessageHeaderAccessor.create(type);
        if (destination != null) accessor.setDestination(destination);
        if (sessionId != null) accessor.setSessionId(sessionId);
        return MessageBuilder.createMessage(new byte[0], accessor.getMessageHeaders());
    }

    private void assertInvalidDestination(String destination) {
        assertNull(interceptor.preSend(message(SimpMessageType.MESSAGE, destination, SESSION_ID), channel));
        verifyNoInteractions(sessionRegistry, memberRepository, chatService);
    }

    private void assertControlMessage(SimpMessageType type) {
        Message<?> message = message(type, null, SESSION_ID);
        assertSame(message, interceptor.preSend(message, channel));
        verifyNoInteractions(sessionRegistry, memberRepository, chatService);
    }

    private void assertRoomFailure(ErrorCode code) {
        stubValidSession();
        stubMember(EMAIL);
        doThrow(new BusinessException(code)).when(chatService).validateRoomMember(ROOM_ID, MEMBER_ID);
        assertNull(interceptor.preSend(chatMessage(), channel));
        verify(chatService).validateRoomMember(ROOM_ID, MEMBER_ID);
        // 채팅방 권한 실패가 전체 세션 제거로 이어지지 않아야 한다.
        verify(sessionRegistry, never()).remove(anyString());
    }
}
