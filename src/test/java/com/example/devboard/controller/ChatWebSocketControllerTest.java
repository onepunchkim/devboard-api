package com.example.devboard.controller;

import com.example.devboard.exception.BusinessException;
import com.example.devboard.exception.ErrorCode;
import com.example.devboard.service.ChatService;
import com.example.devboard.service.ChatService.ChatMessageResponse;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.InjectMocks;
import org.mockito.InOrder;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.messaging.MessagingException;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.security.authentication.AuthenticationCredentialsNotFoundException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;

import java.security.Principal;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class ChatWebSocketControllerTest {

    @Mock
    private ChatService chatService;

    @Mock
    private SimpMessagingTemplate messagingTemplate;

    @InjectMocks
    private ChatWebSocketController chatWebSocketController;

    // JWT 인증 정보에 회원 ID가 저장된 상황을 재현한다.
    private UsernamePasswordAuthenticationToken authentication(Long memberId) {
        var auth = new UsernamePasswordAuthenticationToken(
                "test@test.com", null, List.of());
        auth.setDetails(memberId);
        return auth;
    }

    // 메시지 요청 DTO를 생성한다.
    private ChatWebSocketController.SendMessageRequest request(String content) {
        return new ChatWebSocketController.SendMessageRequest(content);
    }

    // 인증 실패 시 저장 및 발행이 모두 차단되는지 확인한다.
    private void assertAuthenticationFailure(Principal principal, String message) {
        var exception = assertThrows(AuthenticationCredentialsNotFoundException.class,
                () -> chatWebSocketController.sendMessage(10L, request("테스트"), principal));
        assertEquals(message, exception.getMessage());
        verifyNoInteractions(chatService, messagingTemplate);
    }

    // 서비스 예외가 그대로 전파되고 발행되지 않는지 확인한다.
    private void assertServiceFailure(String content, ErrorCode code) {
        var original = new BusinessException(code);
        when(chatService.sendMessage(10L, 1L, content)).thenThrow(original);
        var exception = assertThrows(BusinessException.class,
                () -> chatWebSocketController.sendMessage(10L, request(content), authentication(1L)));
        assertSame(original, exception);
        assertEquals(code, exception.getErrorCode());
        verify(chatService).sendMessage(10L, 1L, content);
        verifyNoInteractions(messagingTemplate);
    }

    // 1. 정상 인증된 회원의 메시지 전송
    @Test
    void sendMessage_success() {
        var response = mock(ChatMessageResponse.class);
        when(chatService.sendMessage(10L, 1L, "안녕하세요")).thenReturn(response);
        chatWebSocketController.sendMessage(10L, request("안녕하세요"), authentication(1L));
        verify(chatService).sendMessage(10L, 1L, "안녕하세요");
        verify(messagingTemplate).convertAndSend(eq("/topic/chat/rooms/10"), same(response));
    }

    // 2. Principal 누락
    @Test
    void sendMessage_nullPrincipal_shouldThrowException() {
        assertAuthenticationFailure(null, "로그인한 회원만 메시지를 보낼 수 있습니다.");
    }

    // 3. Authentication이 아닌 Principal
    @Test
    void sendMessage_nonAuthenticationPrincipal_shouldThrowException() {
        Principal principal = () -> "test@test.com";
        assertAuthenticationFailure(principal, "로그인한 회원만 메시지를 보낼 수 있습니다.");
    }

    // 4. 회원 ID 누락
    @Test
    void sendMessage_missingMemberId_shouldThrowException() {
        assertAuthenticationFailure(authentication(null), "유효하지 않은 인증 정보입니다.");
    }

    // 5. 회원 ID 타입 오류
    @Test
    void sendMessage_invalidMemberIdType_shouldThrowException() {
        var auth = authentication(1L);
        auth.setDetails("invalid-member-id");
        assertAuthenticationFailure(auth, "유효하지 않은 인증 정보입니다.");
    }

    // 6. 인증되지 않은 회원
    @Test
    void sendMessage_unauthenticated_shouldThrowException() {
        var auth = new UsernamePasswordAuthenticationToken("test@test.com", "password");
        auth.setDetails(1L);
        assertAuthenticationFailure(auth, "로그인한 회원만 메시지를 보낼 수 있습니다.");
    }

    // 7. 회원 ID가 0인 경우
    @Test
    void sendMessage_zeroMemberId_shouldThrowException() {
        assertAuthenticationFailure(authentication(0L), "유효하지 않은 인증 정보입니다.");
    }

    // 8. 회원 ID가 음수인 경우
    @Test
    void sendMessage_negativeMemberId_shouldThrowException() {
        assertAuthenticationFailure(authentication(-1L), "유효하지 않은 인증 정보입니다.");
    }

    // 9. 채팅방 비참여 회원: 서비스 예외 전파 및 발행 차단
    @Test
    void sendMessage_outsider() {
        assertServiceFailure("테스트", ErrorCode.CHAT_ROOM_ACCESS_DENIED);
    }

    // 10. 존재하지 않는 채팅방: 서비스 예외 전파 및 발행 차단
    @Test
    void sendMessage_missingRoom() {
        assertServiceFailure("테스트", ErrorCode.CHAT_ROOM_NOT_FOUND);
    }

    // 11. 공백 메시지: 서비스 예외 전파 및 발행 차단
    @Test
    void sendMessage_blankContent() {
        assertServiceFailure("   ", ErrorCode.INVALID_CHAT_MESSAGE);
    }

    // 12. 2001자 메시지: 서비스 예외 전파 및 발행 차단
    @Test
    void sendMessage_oversizedContent() {
        assertServiceFailure("가".repeat(2001), ErrorCode.INVALID_CHAT_MESSAGE);
    }

    // 13. DB 저장 실패: 서비스 예외 전파 및 발행 차단
    @Test
    void sendMessage_databaseFailure() {
        assertServiceFailure("테스트", ErrorCode.INTERNAL_SERVER_ERROR);
    }

    // 14. 요청한 채팅방의 정확한 Topic으로 발행한다.
    @Test
    void sendMessage_correctTopic() {
        var response = mock(ChatMessageResponse.class);
        when(chatService.sendMessage(42L, 7L, "테스트")).thenReturn(response);
        chatWebSocketController.sendMessage(42L, request("테스트"), authentication(7L));
        verify(messagingTemplate).convertAndSend(eq("/topic/chat/rooms/42"), same(response));
        verifyNoMoreInteractions(messagingTemplate);
    }

    // 15. 서비스 저장 요청이 완료된 뒤 메시지를 발행한다.
    @Test
    void sendMessage_saveBeforeBroadcast() {
        var response = mock(ChatMessageResponse.class);
        when(chatService.sendMessage(10L, 1L, "테스트")).thenReturn(response);
        chatWebSocketController.sendMessage(10L, request("테스트"), authentication(1L));
        InOrder order = inOrder(chatService, messagingTemplate);
        order.verify(chatService).sendMessage(10L, 1L, "테스트");
        order.verify(messagingTemplate).convertAndSend(eq("/topic/chat/rooms/10"), same(response));
        verifyNoMoreInteractions(chatService, messagingTemplate);
    }

    // 16. 실시간 발행 실패 시 예외를 처리하고 메시지를 다시 저장하지 않는다.
    @Test
    void sendMessage_broadcastFailure_doesNotRetrySave() {
        var response = mock(ChatMessageResponse.class);
        when(chatService.sendMessage(10L, 1L, "테스트")).thenReturn(response);
        doThrow(new MessagingException("전송 실패"))
                .when(messagingTemplate)
                .convertAndSend(eq("/topic/chat/rooms/10"), same(response));

        assertDoesNotThrow(() -> chatWebSocketController.sendMessage(
                10L, request("테스트"), authentication(1L)));

        verify(chatService, times(1)).sendMessage(10L, 1L, "테스트");
        verify(messagingTemplate, times(1)).convertAndSend(eq("/topic/chat/rooms/10"), same(response));
        verifyNoMoreInteractions(chatService, messagingTemplate);
    }
}
