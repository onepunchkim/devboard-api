package com.example.devboard.config;

import com.example.devboard.entity.Member;
import com.example.devboard.repository.MemberRepository;
import com.example.devboard.service.ChatService;
import com.example.devboard.service.JwtService;
import io.jsonwebtoken.Claims;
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
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.SimpleGrantedAuthority;

import com.example.devboard.exception.BusinessException;
import com.example.devboard.exception.ErrorCode;
import java.time.Instant;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class JwtStompInterceptorTest {

    @Mock
    private JwtService jwtService;

    @Mock
    private MemberRepository memberRepository;

    @Mock
    private ChatService chatService;

    @Mock
    private MessageChannel channel;

    @InjectMocks
    private JwtStompInterceptor interceptor;

    // STOMP 메시지와 헤더를 함께 생성한다.
    private Message<byte[]> message(StompHeaderAccessor accessor) {
        accessor.setLeaveMutable(true);
        return MessageBuilder.createMessage(
                new byte[0],
                accessor.getMessageHeaders()
        );
    }

    // 인증된 회원 정보를 생성한다.
    private Authentication authentication(Long memberId) {
        UsernamePasswordAuthenticationToken authentication =
                new UsernamePasswordAuthenticationToken(
                        "test@test.com",
                        null,
                        List.of(new SimpleGrantedAuthority("ROLE_USER"))
                );

        authentication.setDetails(memberId);
        return authentication;
    }

    // CONNECT 요청에 사용할 JWT Claims를 설정한다.
    private void stubClaims(String token, String subject, String email) {
        Claims claims = mock(Claims.class);

        // 모든 Claims 조회는 실제 검증 로직에서 사용된다.
        when(claims.getSubject()).thenReturn(subject);
        when(claims.get("email", String.class)).thenReturn(email);

        when(claims.getExpiration()).thenReturn(Date.from(Instant.now().plusSeconds(3600)));
        when(jwtService.extractClaims(token)).thenReturn(claims);
    }

    // 1. 정상 JWT로 연결하면 인증 정보를 저장한다.
    @Test
    void connect_validToken_shouldAuthenticate() {
        StompHeaderAccessor accessor =
                StompHeaderAccessor.create(StompCommand.CONNECT);

        accessor.addNativeHeader("Authorization", "Bearer valid-token");
        accessor.setSessionAttributes(new HashMap<>());

        stubClaims("valid-token", "1", "test@test.com");

        Member member = mock(Member.class);
        when(member.getId()).thenReturn(1L);
        when(member.getEmail()).thenReturn("test@test.com");

        when(memberRepository.findById(1L))
                .thenReturn(Optional.of(member));

        Message<byte[]> message = message(accessor);

        assertSame(message, interceptor.preSend(message, channel));

        Authentication result = (Authentication) accessor.getUser();

        assertNotNull(result);
        assertEquals("test@test.com", result.getName());
        assertEquals(1L, result.getDetails());

        assertTrue(result.getAuthorities().stream()
                .anyMatch(a -> a.getAuthority().equals("ROLE_USER")));
    }

    // 2. Authorization 헤더가 없으면 연결을 거부한다.
    @Test
    void connect_missingToken_shouldReject() {
        StompHeaderAccessor accessor =
                StompHeaderAccessor.create(StompCommand.CONNECT);

        Message<byte[]> message = message(accessor);

        IllegalArgumentException exception = assertThrows(
                IllegalArgumentException.class,
                () -> interceptor.preSend(message, channel)
        );

        assertEquals(
                "채팅 연결에는 JWT 인증이 필요합니다.",
                exception.getMessage()
        );

        verifyNoInteractions(jwtService, memberRepository);
    }

    // 3. Bearer 형식이 아니면 연결을 거부한다.
    @Test
    void connect_invalidAuthorizationPrefix_shouldReject() {
        StompHeaderAccessor accessor =
                StompHeaderAccessor.create(StompCommand.CONNECT);

        accessor.addNativeHeader("Authorization", "Basic invalid");

        Message<byte[]> message = message(accessor);

        assertThrows(
                IllegalArgumentException.class,
                () -> interceptor.preSend(message, channel)
        );

        verifyNoInteractions(jwtService);
    }

    // 4. JWT 검증 중 예외가 발생하면 연결을 거부한다.
    @Test
    void connect_invalidJwt_shouldReject() {
        StompHeaderAccessor accessor =
                StompHeaderAccessor.create(StompCommand.CONNECT);

        accessor.addNativeHeader("Authorization", "Bearer invalid-token");

        when(jwtService.extractClaims("invalid-token"))
                .thenThrow(new IllegalArgumentException("Invalid JWT"));

        Message<byte[]> message = message(accessor);

        IllegalArgumentException exception = assertThrows(
                IllegalArgumentException.class,
                () -> interceptor.preSend(message, channel)
        );

        assertEquals(
                "유효하지 않거나 만료된 JWT입니다.",
                exception.getMessage()
        );
    }

    // 5. JWT 회원 ID가 없으면 연결을 거부한다.
    @Test
    void connect_missingSubject_shouldReject() {
        StompHeaderAccessor accessor =
                StompHeaderAccessor.create(StompCommand.CONNECT);

        accessor.addNativeHeader("Authorization", "Bearer missing-subject");

        stubClaims("missing-subject", null, "test@test.com");

        Message<byte[]> message = message(accessor);

        assertThrows(
                IllegalArgumentException.class,
                () -> interceptor.preSend(message, channel)
        );

        verifyNoInteractions(memberRepository);
    }

    // 6. JWT 이메일이 없으면 연결을 거부한다.
    @Test
    void connect_missingEmail_shouldReject() {
        StompHeaderAccessor accessor =
                StompHeaderAccessor.create(StompCommand.CONNECT);

        accessor.addNativeHeader("Authorization", "Bearer missing-email");

        stubClaims("missing-email", "1", null);

        Message<byte[]> message = message(accessor);

        assertThrows(
                IllegalArgumentException.class,
                () -> interceptor.preSend(message, channel)
        );

        verifyNoInteractions(memberRepository);
    }

    // 7. JWT 회원 ID가 숫자가 아니면 연결을 거부한다.
    @Test
    void connect_invalidSubject_shouldReject() {
        StompHeaderAccessor accessor =
                StompHeaderAccessor.create(StompCommand.CONNECT);

        accessor.addNativeHeader("Authorization", "Bearer invalid-id");

        stubClaims("invalid-id", "abc", "test@test.com");

        Message<byte[]> message = message(accessor);

        assertThrows(
                IllegalArgumentException.class,
                () -> interceptor.preSend(message, channel)
        );
    }

    // 8. 탈퇴했거나 존재하지 않는 회원의 연결을 거부한다.
    @Test
    void connect_deletedMember_shouldReject() {
        StompHeaderAccessor accessor =
                StompHeaderAccessor.create(StompCommand.CONNECT);

        accessor.addNativeHeader("Authorization", "Bearer deleted-member");

        stubClaims("deleted-member", "1", "test@test.com");

        when(memberRepository.findById(1L))
                .thenReturn(Optional.empty());

        Message<byte[]> message = message(accessor);

        IllegalArgumentException exception = assertThrows(
                IllegalArgumentException.class,
                () -> interceptor.preSend(message, channel)
        );
        assertEquals("회원을 찾을 수 없습니다.", exception.getMessage());
    }

    // 9. JWT 이메일과 DB 이메일이 다르면 연결을 거부한다.
    @Test
    void connect_emailMismatch_shouldReject() {
        StompHeaderAccessor accessor =
                StompHeaderAccessor.create(StompCommand.CONNECT);

        accessor.addNativeHeader("Authorization", "Bearer mismatch");

        stubClaims("mismatch", "1", "wrong@test.com");

        Member member = mock(Member.class);
        when(member.getEmail()).thenReturn("real@test.com");

        when(memberRepository.findById(1L))
                .thenReturn(Optional.of(member));

        Message<byte[]> message = message(accessor);

        IllegalArgumentException exception = assertThrows(
                IllegalArgumentException.class,
                () -> interceptor.preSend(message, channel)
        );
        assertEquals("JWT 회원 정보가 일치하지 않습니다.", exception.getMessage());
    }

    // 10. 인증된 회원이 정상적인 목적지로 메시지를 전송한다.
    @Test
    void send_validDestination_shouldAllow() {
        StompHeaderAccessor accessor =
                StompHeaderAccessor.create(StompCommand.SEND);

        accessor.setUser(authentication(1L));
        setExpiration(accessor, Instant.now().plusSeconds(3600));
        accessor.setDestination("/app/chat/rooms/10/messages");

        stubExistingMember();
        Message<byte[]> message = message(accessor);

        assertSame(message, interceptor.preSend(message, channel));

        verify(chatService).validateRoomMember(10L, 1L);
    }

    // 11. 인증된 회원이 정상적인 채팅방을 구독한다.
    @Test
    void subscribe_validDestination_shouldAllow() {
        StompHeaderAccessor accessor =
                StompHeaderAccessor.create(StompCommand.SUBSCRIBE);

        accessor.setUser(authentication(1L));
        setExpiration(accessor, Instant.now().plusSeconds(3600));
        accessor.setDestination("/topic/chat/rooms/10");

        stubExistingMember();
        Message<byte[]> message = message(accessor);

        assertSame(message, interceptor.preSend(message, channel));

        verify(chatService).validateRoomMember(10L, 1L);
    }

    // 12. 인증 정보 없이 메시지를 전송하면 거부한다.
    @Test
    void send_unauthenticated_shouldReject() {
        StompHeaderAccessor accessor =
                StompHeaderAccessor.create(StompCommand.SEND);

        accessor.setDestination("/app/chat/rooms/10/messages");

        Message<byte[]> message = message(accessor);

        assertThrows(
                IllegalArgumentException.class,
                () -> interceptor.preSend(message, channel)
        );

        verifyNoInteractions(chatService);
    }

    // 13. 인증 정보에 회원 ID가 없으면 거부한다.
    @Test
    void send_missingMemberId_shouldReject() {
        StompHeaderAccessor accessor =
                StompHeaderAccessor.create(StompCommand.SEND);

        UsernamePasswordAuthenticationToken authentication =
                new UsernamePasswordAuthenticationToken(
                        "test@test.com",
                        null,
                        List.of(new SimpleGrantedAuthority("ROLE_USER"))
                );

        accessor.setUser(authentication);
        accessor.setDestination("/app/chat/rooms/10/messages");

        Message<byte[]> message = message(accessor);

        assertThrows(
                IllegalArgumentException.class,
                () -> interceptor.preSend(message, channel)
        );

        verifyNoInteractions(chatService);
    }

    // 14. 목적지가 없으면 요청을 거부한다.
    @Test
    void send_missingDestination_shouldReject() {
        StompHeaderAccessor accessor =
                StompHeaderAccessor.create(StompCommand.SEND);

        accessor.setUser(authentication(1L));
        setExpiration(accessor, Instant.now().plusSeconds(3600));

        Message<byte[]> message = message(accessor);

        IllegalArgumentException exception = assertThrows(
                IllegalArgumentException.class,
                () -> interceptor.preSend(message, channel)
        );

        verifyNoInteractions(chatService);
        assertEquals("요청 목적지를 확인할 수 없습니다.", exception.getMessage());
    }

    // 15. 허용되지 않은 메시지 목적지를 거부한다.
    @Test
    void send_invalidDestination_shouldReject() {
        StompHeaderAccessor accessor =
                StompHeaderAccessor.create(StompCommand.SEND);

        accessor.setUser(authentication(1L));
        setExpiration(accessor, Instant.now().plusSeconds(3600));
        accessor.setDestination("/app/admin");

        Message<byte[]> message = message(accessor);

        IllegalArgumentException exception = assertThrows(
                IllegalArgumentException.class,
                () -> interceptor.preSend(message, channel)
        );

        verifyNoInteractions(chatService);
        assertEquals("허용되지 않은 채팅 목적지입니다.", exception.getMessage());
    }

    // 16. 허용되지 않은 구독 목적지를 거부한다.
    @Test
    void subscribe_invalidDestination_shouldReject() {
        StompHeaderAccessor accessor =
                StompHeaderAccessor.create(StompCommand.SUBSCRIBE);

        accessor.setUser(authentication(1L));
        setExpiration(accessor, Instant.now().plusSeconds(3600));
        accessor.setDestination("/topic/admin");

        Message<byte[]> message = message(accessor);

        IllegalArgumentException exception = assertThrows(
                IllegalArgumentException.class,
                () -> interceptor.preSend(message, channel)
        );

        verifyNoInteractions(chatService);
        assertEquals("허용되지 않은 채팅 목적지입니다.", exception.getMessage());
    }

    // 17. 채팅방 참여자가 아니면 메시지 전송을 거부한다.
    @Test
    void send_notRoomMember_shouldReject() {
        StompHeaderAccessor accessor =
                StompHeaderAccessor.create(StompCommand.SEND);

        accessor.setUser(authentication(1L));
        setExpiration(accessor, Instant.now().plusSeconds(3600));
        accessor.setDestination("/app/chat/rooms/10/messages");

        doThrow(new BusinessException(ErrorCode.CHAT_ROOM_ACCESS_DENIED))
                .when(chatService)
                .validateRoomMember(10L, 1L);

        stubExistingMember();
        Message<byte[]> message = message(accessor);

        BusinessException exception = assertThrows(
                BusinessException.class,
                () -> interceptor.preSend(message, channel)
        );

        assertEquals(ErrorCode.CHAT_ROOM_ACCESS_DENIED, exception.getErrorCode());
        verify(chatService).validateRoomMember(10L, 1L);
    }

    // 18. 채팅방 참여자가 아니면 구독을 거부한다.
    @Test
    void subscribe_notRoomMember_shouldReject() {
        StompHeaderAccessor accessor =
                StompHeaderAccessor.create(StompCommand.SUBSCRIBE);

        accessor.setUser(authentication(1L));
        setExpiration(accessor, Instant.now().plusSeconds(3600));
        accessor.setDestination("/topic/chat/rooms/10");

        doThrow(new BusinessException(ErrorCode.CHAT_ROOM_ACCESS_DENIED))
                .when(chatService)
                .validateRoomMember(10L, 1L);

        stubExistingMember();
        Message<byte[]> message = message(accessor);

        BusinessException exception = assertThrows(
                BusinessException.class,
                () -> interceptor.preSend(message, channel)
        );

        assertEquals(ErrorCode.CHAT_ROOM_ACCESS_DENIED, exception.getErrorCode());
        verify(chatService).validateRoomMember(10L, 1L);
    }

    // 19. DISCONNECT 명령은 별도의 인증 검사 없이 통과한다.
    @Test
    void disconnect_shouldPassThrough() {
        StompHeaderAccessor accessor =
                StompHeaderAccessor.create(StompCommand.DISCONNECT);

        Message<byte[]> message = message(accessor);

        assertSame(message, interceptor.preSend(message, channel));

        verifyNoInteractions(jwtService, memberRepository, chatService);
    }

    // 서버 세션의 JWT 만료 정보를 모방한다.
    private void setExpiration(StompHeaderAccessor accessor, Instant expiration) {
        var attributes = new HashMap<String, Object>();
        attributes.put("devboard.jwt.expiration", expiration);
        accessor.setSessionAttributes(attributes);
    }

    // SEND/SUBSCRIBE에서 재조회할 정상 회원을 준비한다.
    private void stubExistingMember() {
        Member member = mock(Member.class);
        when(member.getEmail()).thenReturn("test@test.com");
        when(memberRepository.findById(1L)).thenReturn(Optional.of(member));
    }

    private StompHeaderAccessor connectedRequest(StompCommand command, String destination) {
        StompHeaderAccessor accessor = StompHeaderAccessor.create(command);
        accessor.setUser(authentication(1L));
        accessor.setDestination(destination);
        setExpiration(accessor, Instant.now().plusSeconds(3600));
        return accessor;
    }

    private void reject(StompHeaderAccessor accessor, String expectedMessage) {
        Message<byte[]> request = message(accessor);
        var exception = assertThrows(IllegalArgumentException.class,
                () -> interceptor.preSend(request, channel));
        assertEquals(expectedMessage, exception.getMessage());
        verifyNoInteractions(chatService);
    }

    @Test
    void connect_lowercaseBearer_shouldAllow() {
        var accessor = StompHeaderAccessor.create(StompCommand.CONNECT);
        accessor.addNativeHeader("Authorization", "bearer valid-token");
        accessor.setSessionAttributes(new HashMap<>());
        stubClaims("valid-token", "1", "test@test.com");
        Member member = mock(Member.class);
        when(member.getId()).thenReturn(1L);
        when(member.getEmail()).thenReturn("test@test.com");
        when(memberRepository.findById(1L)).thenReturn(Optional.of(member));
        var request = message(accessor);
        assertSame(request, interceptor.preSend(request, channel));
        assertEquals(1L, ((Authentication) accessor.getUser()).getDetails());
        assertTrue(accessor.getSessionAttributes().get("devboard.jwt.expiration") instanceof Instant);
    }

    @Test
    void stomp_validToken_shouldAllow() {
        var accessor = StompHeaderAccessor.create(StompCommand.STOMP);
        accessor.addNativeHeader("Authorization", "Bearer valid-token");
        accessor.setSessionAttributes(new HashMap<>());
        stubClaims("valid-token", "1", "test@test.com");
        Member member = mock(Member.class);
        when(member.getId()).thenReturn(1L);
        when(member.getEmail()).thenReturn("test@test.com");
        when(memberRepository.findById(1L)).thenReturn(Optional.of(member));
        var request = message(accessor);
        assertSame(request, interceptor.preSend(request, channel));
        assertEquals(1L, ((Authentication) accessor.getUser()).getDetails());
        assertTrue(accessor.getSessionAttributes().get("devboard.jwt.expiration") instanceof Instant);
    }

    @Test
    void connect_zeroSubject_shouldReject() {
        var accessor = StompHeaderAccessor.create(StompCommand.CONNECT);
        accessor.addNativeHeader("Authorization", "Bearer token");
        stubClaims("token", "0", "test@test.com");
        reject(accessor, "유효하지 않거나 만료된 JWT입니다.");
        verifyNoInteractions(memberRepository);
    }

    @Test
    void connect_negativeSubject_shouldReject() {
        var accessor = StompHeaderAccessor.create(StompCommand.CONNECT);
        accessor.addNativeHeader("Authorization", "Bearer token");
        stubClaims("token", "-1", "test@test.com");
        reject(accessor, "유효하지 않거나 만료된 JWT입니다.");
        verifyNoInteractions(memberRepository);
    }

    @Test
    void connect_overflowSubject_shouldReject() {
        var accessor = StompHeaderAccessor.create(StompCommand.CONNECT);
        accessor.addNativeHeader("Authorization", "Bearer token");
        stubClaims("token", "9223372036854775808", "test@test.com");
        reject(accessor, "유효하지 않거나 만료된 JWT입니다.");
        verifyNoInteractions(memberRepository);
    }

    @Test
    void connect_missingExpiration_shouldReject() {
        var accessor = StompHeaderAccessor.create(StompCommand.CONNECT);
        accessor.addNativeHeader("Authorization", "Bearer token");
        Claims claims = mock(Claims.class);
        when(claims.getSubject()).thenReturn("1");
        when(claims.get("email", String.class)).thenReturn("test@test.com");
        when(claims.getExpiration()).thenReturn(null);
        when(jwtService.extractClaims("token")).thenReturn(claims);
        reject(accessor, "유효하지 않거나 만료된 JWT입니다.");
        verifyNoInteractions(memberRepository);
    }

    @Test
    void connect_expiredClaims_shouldReject() {
        var accessor = StompHeaderAccessor.create(StompCommand.CONNECT);
        accessor.addNativeHeader("Authorization", "Bearer token");
        Claims claims = mock(Claims.class);
        when(claims.getSubject()).thenReturn("1");
        when(claims.get("email", String.class)).thenReturn("test@test.com");
        when(claims.getExpiration()).thenReturn(Date.from(Instant.now().minusSeconds(60)));
        when(jwtService.extractClaims("token")).thenReturn(claims);
        reject(accessor, "유효하지 않거나 만료된 JWT입니다.");
        verifyNoInteractions(memberRepository);
    }

    @Test
    void request_expiredSession_shouldReject() {
        var accessor = connectedRequest(StompCommand.SEND, "/app/chat/rooms/10/messages");
        setExpiration(accessor, Instant.now().minusSeconds(60));
        reject(accessor, "JWT가 만료되었습니다. 다시 연결해 주세요.");
        verifyNoInteractions(memberRepository, jwtService);
    }

    @Test
    void request_missingExpiration_shouldReject() {
        var accessor = connectedRequest(StompCommand.SUBSCRIBE, "/topic/chat/rooms/10");
        accessor.setSessionAttributes(new HashMap<>());
        reject(accessor, "JWT 만료 정보를 확인할 수 없습니다.");
        verifyNoInteractions(memberRepository, jwtService);
    }

    @Test
    void request_directBroker_shouldReject() {
        var accessor = connectedRequest(StompCommand.SEND, "/topic/chat/rooms/10");

        reject(accessor, "허용되지 않은 채팅 목적지입니다.");
        verifyNoInteractions(memberRepository, jwtService);
    }

    @Test
    void request_wildcard_shouldReject() {
        var accessor = connectedRequest(StompCommand.SUBSCRIBE, "/topic/chat/rooms/*");

        reject(accessor, "허용되지 않은 채팅 목적지입니다.");
        verifyNoInteractions(memberRepository, jwtService);
    }

    @Test
    void request_zeroRoom_shouldReject() {
        var accessor = connectedRequest(StompCommand.SEND, "/app/chat/rooms/0/messages");

        reject(accessor, "허용되지 않은 채팅 목적지입니다.");
        verifyNoInteractions(memberRepository, jwtService);
    }

    @Test
    void request_negativeRoom_shouldReject() {
        var accessor = connectedRequest(StompCommand.SUBSCRIBE, "/topic/chat/rooms/-1");

        reject(accessor, "허용되지 않은 채팅 목적지입니다.");
        verifyNoInteractions(memberRepository, jwtService);
    }

    @Test
    void request_overflowRoom_shouldReject() {
        var accessor = connectedRequest(StompCommand.SEND, "/app/chat/rooms/9223372036854775808/messages");

        reject(accessor, "채팅방 ID가 올바르지 않습니다.");
        verifyNoInteractions(memberRepository, jwtService);
    }

    @Test
    void request_zeroMember_shouldReject() {
        var accessor = connectedRequest(StompCommand.SEND, "/app/chat/rooms/10/messages");
        accessor.setUser(authentication(0L));
        reject(accessor, "회원 ID를 확인할 수 없습니다.");
        verifyNoInteractions(memberRepository, jwtService);
    }

    @Test
    void connect_emptyToken_shouldReject() {
        var accessor = StompHeaderAccessor.create(StompCommand.CONNECT);
        accessor.addNativeHeader("Authorization", "Bearer ");
        reject(accessor, "JWT가 비어 있습니다.");
        verifyNoInteractions(jwtService, memberRepository);
    }

    @Test
    void connect_missingSession_shouldReject() {
        var accessor = StompHeaderAccessor.create(StompCommand.CONNECT);
        accessor.addNativeHeader("Authorization", "Bearer token");
        stubClaims("token", "1", "test@test.com");
        stubExistingMember();
        reject(accessor, "WebSocket 세션 정보를 확인할 수 없습니다.");
    }

    @Test
    void send_deletedMemberAfterConnect_shouldReject() {
        var accessor = connectedRequest(StompCommand.SEND, "/app/chat/rooms/10/messages");
        when(memberRepository.findById(1L)).thenReturn(Optional.empty());
        reject(accessor, "회원을 찾을 수 없습니다.");
        verify(memberRepository).findById(1L);
    }

    @Test
    void subscribe_changedEmail_shouldReject() {
        var accessor = connectedRequest(StompCommand.SUBSCRIBE, "/topic/chat/rooms/10");
        Member member = mock(Member.class);
        when(member.getEmail()).thenReturn("changed@test.com");
        when(memberRepository.findById(1L)).thenReturn(Optional.of(member));
        reject(accessor, "JWT 회원 정보가 일치하지 않습니다.");
    }

    @Test
    void send_databaseFailure_shouldPropagate() {
        var accessor = connectedRequest(StompCommand.SEND, "/app/chat/rooms/10/messages");
        var failure = new IllegalStateException("DB unavailable");
        when(memberRepository.findById(1L)).thenThrow(failure);
        var request = message(accessor);
        assertSame(failure, assertThrows(IllegalStateException.class,
                () -> interceptor.preSend(request, channel)));
        verifyNoInteractions(chatService);
    }

    @Test
    void unsubscribe_shouldPassThrough() {
        var request = message(StompHeaderAccessor.create(StompCommand.UNSUBSCRIBE));
        assertSame(request, interceptor.preSend(request, channel));
        verifyNoInteractions(jwtService, memberRepository, chatService);
    }
}
