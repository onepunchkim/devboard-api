package com.example.devboard.config;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.messaging.simp.config.ChannelRegistration;
import org.springframework.messaging.simp.config.MessageBrokerRegistry;
import org.springframework.web.socket.config.annotation.StompEndpointRegistry;
import org.springframework.web.socket.config.annotation.StompWebSocketEndpointRegistration;
import org.springframework.web.socket.config.annotation.WebSocketTransportRegistration;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
@DisplayName("WebSocket 설정 단위 테스트")
class WebSocketConfigTest {
    @Mock private JwtStompInterceptor inbound;
    @Mock private JwtStompSessionInterceptor session;
    @Mock private JwtStompOutboundInterceptor outbound;

    // 운영 코드와 동일한 생성자를 사용한다.
    private WebSocketConfig config(String origins) {
        return new WebSocketConfig(inbound, session, outbound, origins);
    }

    private WebSocketConfig config() {
        return config("http://localhost:*,http://127.0.0.1:*");
    }

    @Test
    @DisplayName("JWT 인증 이후 세션 등록 인터셉터를 실행하도록 등록한다")
    void inboundInterceptorOrder() {
        ChannelRegistration registration = mock(ChannelRegistration.class);
        config().configureClientInboundChannel(registration);
        // 동일 호출 내 인자 순서까지 검증한다.
        verify(registration).interceptors(inbound, session);
        verifyNoMoreInteractions(registration);
    }

    @Test
    @DisplayName("수신 권한 검증 인터셉터를 Outbound 채널에 등록한다")
    void outboundInterceptorRegistration() {
        ChannelRegistration registration = mock(ChannelRegistration.class);
        config().configureClientOutboundChannel(registration);
        verify(registration).interceptors(outbound);
        verifyNoMoreInteractions(registration);
    }

    @Test
    @DisplayName("메시지 브로커 경로와 발행 순서 설정을 유지한다")
    void brokerConfiguration() {
        MessageBrokerRegistry registry = mock(MessageBrokerRegistry.class);
        config().configureMessageBroker(registry);
        verify(registry).enableSimpleBroker("/topic", "/queue");
        verify(registry).setApplicationDestinationPrefixes("/app");
        verify(registry).setUserDestinationPrefix("/user");
        verify(registry).setPreservePublishOrder(true);
    }

    @Test
    @DisplayName("로컬 개발 Origin과 /ws 엔드포인트를 등록한다")
    void localEndpoint() {
        assertOrigins("http://localhost:*,http://127.0.0.1:*",
                "http://localhost:*", "http://127.0.0.1:*");
    }

    @Test
    @DisplayName("운영 도메인 하나를 등록한다")
    void singleOrigin() {
        assertOrigins("https://example.com", "https://example.com");
    }

    @Test
    @DisplayName("Origin 앞뒤 공백을 제거한다")
    void trimsOrigins() {
        assertOrigins("  https://example.com , http://localhost:5173  ",
                "https://example.com", "http://localhost:5173");
    }

    @Test
    @DisplayName("중복 Origin을 제거하고 입력 순서를 유지한다")
    void removesDuplicates() {
        assertOrigins("https://a.example.com,https://b.example.com,https://a.example.com",
                "https://a.example.com", "https://b.example.com");
    }

    @Test
    @DisplayName("비어 있는 Origin 항목을 제거한다")
    void removesEmptyEntries() {
        assertOrigins(", ,https://example.com,, ", "https://example.com");
    }

    @Test
    @DisplayName("빈 Origin 설정을 거부한다")
    void rejectsEmptyOrigins() {
        assertEmptyOriginsRejected("");
    }

    @Test
    @DisplayName("공백으로만 구성된 Origin 설정을 거부한다")
    void rejectsBlankOrigins() {
        assertEmptyOriginsRejected("   ");
    }

    @Test
    @DisplayName("구분자만 존재하는 Origin 설정을 거부한다")
    void rejectsSeparatorsOnly() {
        assertEmptyOriginsRejected(", , ,");
    }

    @Test
    @DisplayName("전체 Origin 허용 설정을 거부한다")
    void rejectsWildcard() {
        assertWildcardRejected("*");
    }

    @Test
    @DisplayName("정상 Origin과 전체 허용 설정이 혼합되어도 거부한다")
    void rejectsMixedWildcard() {
        assertWildcardRejected("https://example.com, * ");
    }

    @Test
    @DisplayName("WebSocket 전송 제한을 정확히 설정한다")
    void transportLimits() {
        WebSocketTransportRegistration registration = mock(WebSocketTransportRegistration.class);
        config().configureWebSocketTransport(registration);
        // STOMP 메시지 64KB, 전송 10초, 버퍼 512KB, 최초 메시지 10초
        verify(registration).setMessageSizeLimit(64 * 1024);
        verify(registration).setSendTimeLimit(10_000);
        verify(registration).setSendBufferSizeLimit(512 * 1024);
        verify(registration).setTimeToFirstMessage(10_000);
        verifyNoMoreInteractions(registration);
    }

    // 엔드포인트와 파싱된 Origin 배열을 검증한다.
    private void assertOrigins(String input, String... expected) {
        StompEndpointRegistry registry = mock(StompEndpointRegistry.class);
        StompWebSocketEndpointRegistration endpoint = mock(StompWebSocketEndpointRegistration.class);
        when(registry.addEndpoint("/ws")).thenReturn(endpoint);
        config(input).registerStompEndpoints(registry);
        verify(registry).addEndpoint("/ws");
        verify(endpoint).setAllowedOriginPatterns(expected);
        verifyNoMoreInteractions(registry, endpoint);
    }

    // 허용 출처가 없는 설정의 예외 메시지를 검증한다.
    private void assertEmptyOriginsRejected(String input) {
        IllegalArgumentException exception = assertThrows(IllegalArgumentException.class,
                () -> config(input));
        assertEquals("WebSocket 허용 Origin을 설정해야 합니다.", exception.getMessage());
    }

    // 전체 출처 허용을 방지하는 정책을 검증한다.
    private void assertWildcardRejected(String input) {
        IllegalArgumentException exception = assertThrows(IllegalArgumentException.class,
                () -> config(input));
        assertEquals("WebSocket Origin에 전체 허용(*)을 사용할 수 없습니다.", exception.getMessage());
    }
}
