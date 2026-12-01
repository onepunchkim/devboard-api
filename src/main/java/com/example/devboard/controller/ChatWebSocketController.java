package com.example.devboard.controller;

import com.example.devboard.service.ChatService;
import com.example.devboard.service.ChatService.ChatMessageResponse;

import io.swagger.v3.oas.annotations.media.Schema;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import org.springframework.messaging.MessagingException;
import org.springframework.messaging.handler.annotation.DestinationVariable;
import org.springframework.messaging.handler.annotation.MessageMapping;
import org.springframework.messaging.handler.annotation.Payload;
import org.springframework.messaging.simp.SimpMessagingTemplate;

import org.springframework.security.authentication.AuthenticationCredentialsNotFoundException;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Controller;

import java.security.Principal;

/**
 * STOMP 기반 실시간 채팅 메시지 컨트롤러.
 *
 * 클라이언트는 application destination prefix가 적용된
 * /chat/rooms/{roomId}/messages 경로로 메시지를 전송한다.
 *
 * 서버는 메시지를 저장한 뒤
 * /topic/chat/rooms/{roomId} 경로로 발행한다.
 *
 * 주의:
 * @MessageMapping은 일반 REST API가 아니므로
 * Swagger UI에 자동으로 표시되지 않는다.
 */
@Controller
public class ChatWebSocketController {

    // =====================================================
    // 1. 로그 및 공통 설정
    // =====================================================

    private static final Logger log =
            LoggerFactory.getLogger(
                    ChatWebSocketController.class
            );

    // WebSocket 채팅방 구독 경로
    private static final String CHAT_TOPIC_PREFIX =
            "/topic/chat/rooms/";

    // =====================================================
    // 2. 서비스 의존성
    // =====================================================

    private final ChatService chatService;
    private final SimpMessagingTemplate messagingTemplate;

    // 필요한 서비스들을 생성자로 주입한다.
    public ChatWebSocketController(
            ChatService chatService,
            SimpMessagingTemplate messagingTemplate
    ) {
        this.chatService = chatService;
        this.messagingTemplate = messagingTemplate;
    }

    // =====================================================
    // 3. WebSocket 채팅 메시지 전송
    // =====================================================

    /**
     * 로그인한 회원이 채팅방에 메시지를 전송한다.
     *
     * 1. WebSocket 연결에 설정된 인증 정보 확인
     * 2. 인증된 회원 ID 조회
     * 3. 채팅방 참여 권한 및 메시지 유효성 검증
     * 4. ChatService를 통해 메시지 저장
     * 5. 저장된 메시지를 구독자에게 실시간 발행
     *
     * 클라이언트 전송 경로:
     * application prefix + /chat/rooms/{roomId}/messages
     *
     * 서버 발행 경로:
     * /topic/chat/rooms/{roomId}
     */
    @MessageMapping("/chat/rooms/{roomId}/messages")
    public void sendMessage(
            @DestinationVariable Long roomId,
            @Payload SendMessageRequest request,
            Principal principal
    ) {

        // 1. 인증된 회원 ID 확인
        Long memberId =
                getAuthenticatedMemberId(principal);

        // 2. 채팅방 참여 권한 및 메시지 유효성 검증
        // ChatService에서 검증과 DB 저장을 수행한다.
        //
        // BusinessException 발생 시 메시지를 발행하지 않고
        // 예외를 그대로 전달한다.
        ChatMessageResponse response =
                chatService.sendMessage(
                        roomId,
                        memberId,
                        request.content()
                );

        // 3. DB에 저장된 메시지를 실시간 발행한다.
        broadcastMessage(
                roomId,
                response
        );
    }

    // =====================================================
    // 4. 인증된 회원 ID 조회
    // =====================================================

    /**
     * WebSocket 연결의 Principal에서 인증된 회원 ID를 조회한다.
     *
     * JwtStompInterceptor가 Authentication details에
     * Long 타입 회원 ID를 저장하는 구조를 전제로 한다.
     */
    private Long getAuthenticatedMemberId(
            Principal principal
    ) {

        // Principal이 없거나 Authentication 타입이 아닌 경우
        if (!(principal instanceof Authentication authentication)) {

            throw new AuthenticationCredentialsNotFoundException(
                    "로그인한 회원만 메시지를 보낼 수 있습니다."
            );
        }

        // 인증되지 않은 사용자 접근 차단
        if (!authentication.isAuthenticated()) {

            throw new AuthenticationCredentialsNotFoundException(
                    "로그인한 회원만 메시지를 보낼 수 있습니다."
            );
        }

        // 인증 정보에 저장된 회원 ID 조회
        Object details = authentication.getDetails();

        // 회원 ID가 없거나 Long 타입이 아니거나
        // 0 이하인 경우 잘못된 인증 정보로 처리한다.
        if (!(details instanceof Long memberId)
                || memberId <= 0) {

            throw new AuthenticationCredentialsNotFoundException(
                    "유효하지 않은 인증 정보입니다."
            );
        }

        return memberId;
    }

    // =====================================================
    // 5. WebSocket 메시지 발행
    // =====================================================

    /**
     * 데이터베이스에 저장된 메시지를
     * 해당 채팅방 구독자에게 실시간 전달한다.
     *
     * 실시간 전달에 실패하더라도
     * 이미 저장된 메시지는 유지한다.
     */
    private void broadcastMessage(
            Long roomId,
            ChatMessageResponse response
    ) {

        try {

            // 해당 채팅방 구독자에게 메시지 발행
            messagingTemplate.convertAndSend(
                    CHAT_TOPIC_PREFIX + roomId,
                    response
            );

        } catch (MessagingException e) {

            // DB 저장은 완료되었으므로 메시지를 삭제하지 않는다.
            // 실시간 전달 실패 원인을 서버 로그에 기록한다.
            log.error(
                    "채팅 메시지 실시간 전송에 실패했습니다. "
                            + "roomId={}, messageId={}",
                    roomId,
                    response.messageId(),
                    e
            );
        }
    }

    // =====================================================
    // 6. WebSocket 메시지 요청 DTO
    // =====================================================

    @Schema(description = "WebSocket 채팅 메시지 전송 요청")
    public record SendMessageRequest(

            @Schema(
                    description = "전송할 채팅 메시지 내용 (최대 2000자)",
                    example = "안녕하세요! WebSocket 채팅 테스트입니다.",
                    requiredMode = Schema.RequiredMode.REQUIRED,
                    maxLength = 2000
            )
            String content

    ) {}
}