package com.example.devboard.config;

import com.example.devboard.entity.Member;
import com.example.devboard.service.ChatService;
import com.example.devboard.service.JwtService;
import com.example.devboard.repository.MemberRepository;

import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtException;

import org.springframework.http.HttpHeaders;
import org.springframework.messaging.Message;
import org.springframework.messaging.MessageChannel;
import org.springframework.messaging.simp.stomp.StompCommand;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.messaging.support.ChannelInterceptor;
import org.springframework.messaging.support.MessageHeaderAccessor;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * WebSocket STOMP JWT 인증 및 채팅방 접근 권한 검증 인터셉터.
 *
 * CONNECT / STOMP:
 * JWT 검증 및 회원 인증 정보 등록
 *
 * SEND / SUBSCRIBE:
 * 인증 상태, JWT 만료 시간, 회원 존재 여부,
 * 요청 목적지 및 채팅방 참여 권한 검증
 */
@Component
public class JwtStompInterceptor implements ChannelInterceptor {

    // =====================================================
    // 1. 공통 상수
    // =====================================================

    private static final String BEARER_PREFIX = "Bearer ";

    private static final String ROLE_USER = "ROLE_USER";

    // WebSocket 세션에 JWT 만료 시간을 저장하기 위한 키
    private static final String JWT_EXPIRATION_ATTRIBUTE =
            "devboard.jwt.expiration";

    // 클라이언트가 메시지를 전송할 수 있는 목적지
    private static final Pattern SEND_DESTINATION_PATTERN =
            Pattern.compile(
                    "^/app/chat/rooms/([1-9][0-9]*)/messages$"
            );

    // 클라이언트가 구독할 수 있는 채팅방 목적지
    private static final Pattern SUBSCRIBE_DESTINATION_PATTERN =
            Pattern.compile(
                    "^/topic/chat/rooms/([1-9][0-9]*)$"
            );

    // =====================================================
    // 2. 의존성 및 생성자 주입
    // =====================================================

    private final JwtService jwtService;
    private final MemberRepository memberRepository;
    private final ChatService chatService;

    public JwtStompInterceptor(
            JwtService jwtService,
            MemberRepository memberRepository,
            ChatService chatService
    ) {
        this.jwtService = jwtService;
        this.memberRepository = memberRepository;
        this.chatService = chatService;
    }

    // =====================================================
    // 3. STOMP 메시지 사전 검증
    // =====================================================

    @Override
    public Message<?> preSend(
            Message<?> message,
            MessageChannel channel
    ) {

        // STOMP 메시지 헤더 정보 조회
        StompHeaderAccessor accessor =
                MessageHeaderAccessor.getAccessor(
                        message,
                        StompHeaderAccessor.class
                );

        // STOMP 헤더가 없는 내부 메시지는 그대로 전달
        if (accessor == null) {
            return message;
        }

        StompCommand command = accessor.getCommand();

        // CONNECT 또는 STOMP 연결 요청 인증
        if (StompCommand.CONNECT.equals(command)
                || StompCommand.STOMP.equals(command)) {

            authenticate(accessor);

            return message;
        }

        // 메시지 전송 및 채팅방 구독 권한 검증
        if (StompCommand.SEND.equals(command)
                || StompCommand.SUBSCRIBE.equals(command)) {

            authorizeChatRequest(accessor, command);
        }

        // DISCONNECT, UNSUBSCRIBE, heartbeat 등은
        // 기존 연결 정리 및 프로토콜 처리를 위해 전달한다.
        return message;
    }

    // =====================================================
    // 4. WebSocket 최초 연결 인증
    // =====================================================

    private void authenticate(StompHeaderAccessor accessor) {

        // STOMP Authorization 헤더 조회
        String authorization =
                accessor.getFirstNativeHeader(
                        HttpHeaders.AUTHORIZATION
                );

        // Bearer 인증 방식 검증
        // HTTP 인증 필터와 동일하게 대소문자를 구분하지 않는다.
        if (authorization == null
                || !authorization.regionMatches(
                true,
                0,
                BEARER_PREFIX,
                0,
                BEARER_PREFIX.length()
        )) {

            throw new IllegalArgumentException(
                    "채팅 연결에는 JWT 인증이 필요합니다."
            );
        }

        // Bearer 접두사를 제외한 JWT 추출
        String token = authorization
                .substring(BEARER_PREFIX.length())
                .trim();

        // 빈 JWT 차단
        if (token.isEmpty()) {

            throw new IllegalArgumentException(
                    "JWT가 비어 있습니다."
            );
        }

        // JWT 서명, 만료 시간 및 회원 정보 검증
        JwtMemberInfo memberInfo = extractMemberInfo(token);

        // DB에서 실제 회원 정보 확인
        Member member = validateMember(
                memberInfo.memberId(),
                memberInfo.email()
        );

        // WebSocket 세션에 JWT 만료 시간 저장
        saveExpiration(
                accessor,
                memberInfo.expiration()
        );

        // 인증된 회원의 Authentication 객체 생성
        UsernamePasswordAuthenticationToken authentication =
                new UsernamePasswordAuthenticationToken(
                        member.getEmail(),
                        null,
                        List.of(
                                new SimpleGrantedAuthority(
                                        ROLE_USER
                                )
                        )
                );

        // ChatWebSocketController에서 사용할 회원 ID 저장
        authentication.setDetails(member.getId());

        // WebSocket 연결에 인증 정보 등록
        accessor.setUser(authentication);
    }

    // =====================================================
    // 5. JWT 회원 정보 추출 및 검증
    // =====================================================

    private JwtMemberInfo extractMemberInfo(String token) {

        try {

            // JWT 서명 및 만료 검증
            Claims claims = jwtService.extractClaims(token);

            // JWT subject: 회원 ID
            String subject = claims.getSubject();

            // JWT email claim: 회원 이메일
            String email = claims.get("email", String.class);

            // JWT expiration claim: 만료 시간
            Date expiration = claims.getExpiration();

            // 필수 인증 정보 검증
            if (subject == null || subject.isBlank()
                    || email == null || email.isBlank()
                    || expiration == null) {

                throw new IllegalArgumentException(
                        "JWT 회원 정보가 올바르지 않습니다."
                );
            }

            // 회원 ID를 Long 타입으로 변환
            Long memberId = Long.valueOf(subject);

            // 회원 ID 양수 검증
            if (memberId <= 0) {

                throw new IllegalArgumentException(
                        "JWT 회원 ID가 올바르지 않습니다."
                );
            }

            Instant expiresAt = expiration.toInstant();

            // JWT 만료 시간 추가 검증
            if (!expiresAt.isAfter(Instant.now())) {

                throw new IllegalArgumentException(
                        "만료된 JWT입니다."
                );
            }

            return new JwtMemberInfo(
                    memberId,
                    email,
                    expiresAt
            );

        } catch (JwtException | IllegalArgumentException e) {

            // JWT 관련 오류만 인증 실패로 변환한다.
            // DB 조회 예외는 이 범위에 포함하지 않는다.
            throw new IllegalArgumentException(
                    "유효하지 않거나 만료된 JWT입니다.",
                    e
            );
        }
    }

    // =====================================================
    // 6. 실제 회원 정보 검증
    // =====================================================

    private Member validateMember(
            Long memberId,
            String email
    ) {

        // 탈퇴했거나 존재하지 않는 회원인지 확인
        Member member = memberRepository.findById(memberId)
                .orElseThrow(() ->
                        new IllegalArgumentException(
                                "회원을 찾을 수 없습니다."
                        )
                );

        // JWT 또는 인증 객체의 이메일과 DB 이메일 비교
        if (!email.equals(member.getEmail())) {

            throw new IllegalArgumentException(
                    "JWT 회원 정보가 일치하지 않습니다."
            );
        }

        return member;
    }

    // =====================================================
    // 7. JWT 만료 시간 저장
    // =====================================================

    private void saveExpiration(
            StompHeaderAccessor accessor,
            Instant expiration
    ) {

        // 서버에서 관리하는 WebSocket 세션 속성 조회
        Map<String, Object> sessionAttributes =
                accessor.getSessionAttributes();

        if (sessionAttributes == null) {

            throw new IllegalArgumentException(
                    "WebSocket 세션 정보를 확인할 수 없습니다."
            );
        }

        // JWT 원문을 저장하지 않고 만료 시간만 저장한다.
        sessionAttributes.put(
                JWT_EXPIRATION_ATTRIBUTE,
                expiration
        );
    }

    // =====================================================
    // 8. 기존 WebSocket 연결의 JWT 만료 검증
    // =====================================================

    private void validateExpiration(
            StompHeaderAccessor accessor
    ) {

        Map<String, Object> sessionAttributes =
                accessor.getSessionAttributes();

        if (sessionAttributes == null) {

            throw new IllegalArgumentException(
                    "WebSocket 세션 정보를 확인할 수 없습니다."
            );
        }

        Object expiration =
                sessionAttributes.get(
                        JWT_EXPIRATION_ATTRIBUTE
                );

        // 저장된 JWT 만료 정보 확인
        if (!(expiration instanceof Instant expiresAt)) {

            throw new IllegalArgumentException(
                    "JWT 만료 정보를 확인할 수 없습니다."
            );
        }

        // 연결 이후 JWT가 만료되었는지 확인
        if (!expiresAt.isAfter(Instant.now())) {

            throw new IllegalArgumentException(
                    "JWT가 만료되었습니다. 다시 연결해 주세요."
            );
        }
    }

    // =====================================================
    // 9. 메시지 전송 및 채팅방 구독 권한 검증
    // =====================================================

    private void authorizeChatRequest(
            StompHeaderAccessor accessor,
            StompCommand command
    ) {

        // 인증 정보 조회
        Authentication authentication =
                getAuthentication(accessor);

        // 인증 정보에서 회원 ID 추출
        Long memberId = getMemberId(authentication);

        // 연결 이후 JWT 만료 여부 확인
        validateExpiration(accessor);

        // 허용된 목적지인지 확인하고 채팅방 ID 추출
        Long roomId = extractRoomId(
                accessor.getDestination(),
                command
        );

        // 연결 이후 회원 탈퇴 또는 이메일 변경 여부 확인
        validateMember(
                memberId,
                authentication.getName()
        );

        // 해당 회원이 실제 채팅방 참여자인지 확인
        chatService.validateRoomMember(
                roomId,
                memberId
        );
    }

    // =====================================================
    // 10. STOMP 요청 목적지 검증
    // =====================================================

    private Long extractRoomId(
            String destination,
            StompCommand command
    ) {

        // 목적지 누락 또는 빈 문자열 차단
        if (destination == null || destination.isBlank()) {

            throw new IllegalArgumentException(
                    "요청 목적지를 확인할 수 없습니다."
            );
        }

        // SEND와 SUBSCRIBE에 맞는 정규식 선택
        Pattern pattern =
                StompCommand.SEND.equals(command)
                        ? SEND_DESTINATION_PATTERN
                        : SUBSCRIBE_DESTINATION_PATTERN;

        Matcher matcher = pattern.matcher(destination);

        // 허용된 채팅 목적지 이외의 요청 차단
        if (!matcher.matches()) {

            throw new IllegalArgumentException(
                    "허용되지 않은 채팅 목적지입니다."
            );
        }

        try {

            // 정규식에서 추출한 채팅방 ID 반환
            return Long.valueOf(matcher.group(1));

        } catch (NumberFormatException e) {

            // Long 범위를 초과한 채팅방 ID 차단
            throw new IllegalArgumentException(
                    "채팅방 ID가 올바르지 않습니다.",
                    e
            );
        }
    }

    // =====================================================
    // 11. STOMP 인증 정보 조회
    // =====================================================

    private Authentication getAuthentication(
            StompHeaderAccessor accessor
    ) {

        // 인증되지 않은 사용자 차단
        if (!(accessor.getUser()
                instanceof Authentication authentication)
                || !authentication.isAuthenticated()) {

            throw new IllegalArgumentException(
                    "로그인이 필요합니다."
            );
        }

        return authentication;
    }

    // =====================================================
    // 12. 인증 객체에서 회원 ID 추출
    // =====================================================

    private Long getMemberId(
            Authentication authentication
    ) {

        Object details = authentication.getDetails();

        // 회원 ID 타입 및 양수 여부 검증
        if (!(details instanceof Long memberId)
                || memberId <= 0) {

            throw new IllegalArgumentException(
                    "회원 ID를 확인할 수 없습니다."
            );
        }

        return memberId;
    }

    // =====================================================
    // 13. JWT 내부 회원 정보 DTO
    // =====================================================

    private record JwtMemberInfo(
            Long memberId,
            String email,
            Instant expiration
    ) {}
}