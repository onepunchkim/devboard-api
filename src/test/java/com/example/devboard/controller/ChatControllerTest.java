package com.example.devboard.controller;

import com.example.devboard.entity.ChatRoom;
import com.example.devboard.entity.ChatMessage.MessageType;
import com.example.devboard.exception.BusinessException;
import com.example.devboard.exception.ErrorCode;
import com.example.devboard.entity.Member;
import com.example.devboard.service.ChatService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.util.List;
import java.time.LocalDateTime;

import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@WebMvcTest(ChatController.class)
@AutoConfigureMockMvc(addFilters = false)
class ChatControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private ChatService chatService;

    // JWT 인증 정보에 회원 ID가 저장된 상황을 재현한다.
    private UsernamePasswordAuthenticationToken authentication(Long memberId) {

        UsernamePasswordAuthenticationToken authentication =
                new UsernamePasswordAuthenticationToken(
                        "test@test.com",
                        null,
                        List.of()
                );

        authentication.setDetails(memberId);

        return authentication;
    }

    // 채팅방 테스트에 사용할 회원 엔티티를 생성한다.
    private Member mockMember(Long id, String nickname) {

        Member member = mock(Member.class);

        when(member.getId()).thenReturn(id);
        when(member.getNickname()).thenReturn(nickname);

        return member;
    }

    // 1. 채팅방 생성: 현재 회원이 memberLow인 경우
    @Test
    void createRoom_currentMemberIsLow_success() throws Exception {

        // given
        Member low = mockMember(1L, "회원A");
        Member high = mockMember(2L, "회원B");

        ChatRoom room = mock(ChatRoom.class);

        when(room.getId()).thenReturn(10L);
        when(room.getMemberLow()).thenReturn(low);
        when(room.getMemberHigh()).thenReturn(high);

        when(chatService.createOrGetRoom(1L, 2L))
                .thenReturn(room);

        // when & then
        mockMvc.perform(post("/api/chat/rooms")
                        .principal(authentication(1L))
                        .contentType("application/json")
                        .content("""
                                {
                                  "targetMemberId": 2
                                }
                                """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.roomId").value(10))
                .andExpect(jsonPath("$.partnerMemberId").value(2))
                .andExpect(jsonPath("$.partnerNickname").value("회원B"));

        verify(chatService).createOrGetRoom(1L, 2L);
    }

    // 2. 채팅방 생성: 현재 회원이 memberHigh인 경우
    @Test
    void createRoom_currentMemberIsHigh_success() throws Exception {

        // given
        Member low = mockMember(1L, "회원A");
        Member high = mockMember(2L, "회원B");

        ChatRoom room = mock(ChatRoom.class);

        when(room.getId()).thenReturn(10L);
        when(room.getMemberLow()).thenReturn(low);
        when(room.getMemberHigh()).thenReturn(high);

        when(chatService.createOrGetRoom(2L, 1L))
                .thenReturn(room);

        // when & then
        mockMvc.perform(post("/api/chat/rooms")
                        .principal(authentication(2L))
                        .contentType("application/json")
                        .content("""
                                {
                                  "targetMemberId": 1
                                }
                                """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.partnerMemberId").value(1))
                .andExpect(jsonPath("$.partnerNickname").value("회원A"));

        verify(chatService).createOrGetRoom(2L, 1L);
    }

    // 3. 내 채팅방 목록 조회
    @Test
    void getMyRooms_success() throws Exception {

        // given: 채팅방이 없는 회원
        when(chatService.getMyRooms(1L))
                .thenReturn(List.of());

        // when & then
        mockMvc.perform(get("/api/chat/rooms")
                        .principal(authentication(1L)))
                .andExpect(status().isOk())
                .andExpect(content().json("[]"));

        verify(chatService).getMyRooms(1L);
    }

    // 4. 메시지 전송
    @Test
    void sendMessage_success() throws Exception {

        // given: 서비스 응답 객체
        ChatService.ChatMessageResponse response =
                message("안녕하세요");

        when(chatService.sendMessage(10L, 1L, "안녕하세요"))
                .thenReturn(response);

        // when & then
        mockMvc.perform(post("/api/chat/rooms/10/messages")
                        .principal(authentication(1L))
                        .contentType("application/json")
                        .content("""
                                {
                                  "content": "안녕하세요"
                                }
                                """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.messageId").value(100))
                .andExpect(jsonPath("$.roomId").value(10))
                .andExpect(jsonPath("$.senderId").value(1))
                .andExpect(jsonPath("$.senderNickname").value("회원A"))
                .andExpect(jsonPath("$.content").value("안녕하세요"))
                .andExpect(jsonPath("$.messageType").value("TEXT"))
                .andExpect(jsonPath("$.imageUrl").doesNotExist())
                .andExpect(jsonPath("$.createdAt").exists());

        verify(chatService).sendMessage(
                10L, 1L, "안녕하세요"
        );
    }

    // 5. 채팅 기록 조회: 기본 페이지 설정
    @Test
    void getMessages_defaultPaging_success() throws Exception {

        // given
        when(chatService.getMessages(10L, 1L, 0, 30))
                .thenReturn(new PageImpl<>(
                        List.of(),
                        PageRequest.of(0, 30),
                        0
                ));

        // when & then
        mockMvc.perform(get("/api/chat/rooms/10/messages")
                        .principal(authentication(1L)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.page").value(0))
                .andExpect(jsonPath("$.size").value(30))
                .andExpect(jsonPath("$.totalElements").value(0))
                .andExpect(jsonPath("$.totalPages").value(0))
                .andExpect(jsonPath("$.content").isArray());

        verify(chatService).getMessages(10L, 1L, 0, 30);
    }

    // 6. 채팅 기록 조회: 사용자가 지정한 페이지
    @Test
    void getMessages_customPaging_success() throws Exception {

        // given
        when(chatService.getMessages(10L, 1L, 2, 5))
                .thenReturn(new PageImpl<>(
                        List.of(),
                        PageRequest.of(2, 5),
                        0
                ));

        // when & then
        mockMvc.perform(get("/api/chat/rooms/10/messages")
                        .principal(authentication(1L))
                        .param("page", "2")
                        .param("size", "5"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.page").value(2))
                .andExpect(jsonPath("$.size").value(5));

        verify(chatService).getMessages(10L, 1L, 2, 5);
    }

    // 7. 회원 ID가 인증 정보에 없는 경우
    @Test
    void getMyRooms_missingMemberId_shouldReturn401() throws Exception {

        // given: details에 회원 ID가 없는 인증 객체
        UsernamePasswordAuthenticationToken auth =
                new UsernamePasswordAuthenticationToken(
                        "test@test.com",
                        null,
                        List.of()
                );

        // when & then
        mockMvc.perform(get("/api/chat/rooms")
                        .principal(auth))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("HTTP_401"));

        verifyNoInteractions(chatService);
    }

    // 8. 잘못된 채팅방 ID
    @Test
    void getMessages_invalidRoomId_shouldReturn400() throws Exception {

        // when & then
        mockMvc.perform(get("/api/chat/rooms/abc/messages")
                        .principal(authentication(1L)))
                .andExpect(status().isBadRequest());

        verifyNoInteractions(chatService);
    }

    // 9. 잘못된 페이지 번호 형식
    @Test
    void getMessages_invalidPage_shouldReturn400() throws Exception {

        // when & then
        mockMvc.perform(get("/api/chat/rooms/10/messages")
                        .principal(authentication(1L))
                        .param("page", "abc"))
                .andExpect(status().isBadRequest());

        verifyNoInteractions(chatService);
    }


    // 10. 인증 정보가 없는 경우 HTTP 401 반환
    @Test
    void getMyRooms_noAuthentication_shouldReturn401() throws Exception {

        // given: 인증 정보를 전달하지 않음

        // when & then: 인증 정보가 없으므로 401 반환
        mockMvc.perform(get("/api/chat/rooms"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.status").value(401))
                .andExpect(jsonPath("$.message").value("로그인이 필요합니다."));

        // 인증에 실패했으므로 서비스는 호출되지 않아야 한다.
        verifyNoInteractions(chatService);
    }

    // 11. 인증되지 않은 사용자 요청 시 HTTP 401 반환
    @Test
    void getMyRooms_unauthenticated_shouldReturn401() throws Exception {

        // given: 인증되지 않은 Authentication 객체
        UsernamePasswordAuthenticationToken authentication =
                new UsernamePasswordAuthenticationToken(
                        "test@test.com",
                        "password"
                );

        // when & then
        mockMvc.perform(get("/api/chat/rooms")
                        .principal(authentication))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.status").value(401))
                .andExpect(jsonPath("$.message").value("로그인이 필요합니다."));

        verifyNoInteractions(chatService);
    }

    // 실제 응답 DTO를 사용하여 JSON 직렬화도 검증한다.
    private ChatService.ChatMessageResponse message(String content) {
        return new ChatService.ChatMessageResponse(
                100L, 10L, 1L, "회원A", content, MessageType.TEXT,
                null, LocalDateTime.of(2026, 12, 1, 10, 0)
        );
    }

    // 잘못된 요청 본문은 서비스 호출 전에 차단되어야 한다.
    private void assertInvalidBody(String url, String body, String field)
            throws Exception {
        mockMvc.perform(post(url).principal(authentication(1L))
                        .contentType("application/json").content(body))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
                .andExpect(jsonPath("$.errors." + field).exists());
        verifyNoInteractions(chatService);
    }

    // 유효하지 않은 인증 회원 ID는 401로 처리한다.
    @Test
    void getMyRooms_wrongTypeMemberId_shouldReturn401() throws Exception {
        var auth = authentication(1L);
        auth.setDetails("1");
        mockMvc.perform(get("/api/chat/rooms").principal(auth))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("HTTP_401"));
        verifyNoInteractions(chatService);
    }

    // 유효하지 않은 인증 회원 ID는 401로 처리한다.
    @Test
    void getMyRooms_zeroMemberId_shouldReturn401() throws Exception {
        var auth = authentication(1L);
        auth.setDetails(0L);
        mockMvc.perform(get("/api/chat/rooms").principal(auth))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("HTTP_401"));
        verifyNoInteractions(chatService);
    }

    // 유효하지 않은 인증 회원 ID는 401로 처리한다.
    @Test
    void getMyRooms_negativeMemberId_shouldReturn401() throws Exception {
        var auth = authentication(1L);
        auth.setDetails(-1L);
        mockMvc.perform(get("/api/chat/rooms").principal(auth))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("HTTP_401"));
        verifyNoInteractions(chatService);
    }

    // 필수 입력값 또는 범위 검증 실패
    @Test
    void createRoom_missingInput_shouldReturn400() throws Exception {
        assertInvalidBody("/api/chat/rooms", "{}", "targetMemberId");
    }

    // 필수 입력값 또는 범위 검증 실패
    @Test
    void createRoom_nullInput_shouldReturn400() throws Exception {
        assertInvalidBody("/api/chat/rooms", "{\"targetMemberId\":null}", "targetMemberId");
    }

    // 필수 입력값 또는 범위 검증 실패
    @Test
    void createRoom_zeroInput_shouldReturn400() throws Exception {
        assertInvalidBody("/api/chat/rooms", "{\"targetMemberId\":0}", "targetMemberId");
    }

    // 필수 입력값 또는 범위 검증 실패
    @Test
    void createRoom_negativeInput_shouldReturn400() throws Exception {
        assertInvalidBody("/api/chat/rooms", "{\"targetMemberId\":-1}", "targetMemberId");
    }

    // 필수 입력값 또는 범위 검증 실패
    @Test
    void sendMessage_missingInput_shouldReturn400() throws Exception {
        assertInvalidBody("/api/chat/rooms/10/messages", "{}", "content");
    }

    // 필수 입력값 또는 범위 검증 실패
    @Test
    void sendMessage_nullInput_shouldReturn400() throws Exception {
        assertInvalidBody("/api/chat/rooms/10/messages", "{\"content\":null}", "content");
    }

    // 필수 입력값 또는 범위 검증 실패
    @Test
    void sendMessage_emptyInput_shouldReturn400() throws Exception {
        assertInvalidBody("/api/chat/rooms/10/messages", "{\"content\":\"\"}", "content");
    }

    // 필수 입력값 또는 범위 검증 실패
    @Test
    void sendMessage_blankInput_shouldReturn400() throws Exception {
        assertInvalidBody("/api/chat/rooms/10/messages", "{\"content\":\"   \"}", "content");
    }

    // 최대 길이 2000자는 허용한다.
    @Test
    void sendMessage_accepts2000Characters() throws Exception {
        String text = "a".repeat(2000);
        when(chatService.sendMessage(10L, 1L, text)).thenReturn(message(text));
        mockMvc.perform(post("/api/chat/rooms/10/messages")
                        .principal(authentication(1L)).contentType("application/json")
                        .content("{\"content\":\"" + text + "\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.content").value(text));
        verify(chatService).sendMessage(10L, 1L, text);
    }

    // 최대 길이 초과 시 서비스 호출 없이 차단한다.
    @Test
    void sendMessage_rejects2001Characters() throws Exception {
        assertInvalidBody("/api/chat/rooms/10/messages",
                "{\"content\":\"" + "a".repeat(2001) + "\"}", "content");
    }

    // 잘못된 JSON 문법 검증
    @Test
    void createRoom_malformedJson_shouldReturn400() throws Exception {
        mockMvc.perform(post("/api/chat/rooms").principal(authentication(1L))
                        .contentType("application/json").content("{"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_JSON"));
        verifyNoInteractions(chatService);
    }

    // 페이지 크기의 숫자 변환 오류 검증
    @Test
    void getMessages_invalidSize_shouldReturn400() throws Exception {
        mockMvc.perform(get("/api/chat/rooms/10/messages")
                        .principal(authentication(1L)).param("size", "abc"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("TYPE_MISMATCH"));
        verifyNoInteractions(chatService);
    }

    // 채팅방 목록의 실제 응답 필드를 확인한다.
    @Test
    void getMyRooms_nonEmptyResponse() throws Exception {
        when(chatService.getMyRooms(1L)).thenReturn(List.of(
                new ChatService.ChatRoomSummary(10L, 2L, "회원B",
                        LocalDateTime.of(2026, 12, 1, 10, 0), null)));
        mockMvc.perform(get("/api/chat/rooms").principal(authentication(1L)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].roomId").value(10))
                .andExpect(jsonPath("$[0].partnerMemberId").value(2))
                .andExpect(jsonPath("$[0].partnerNickname").value("회원B"))
                .andExpect(jsonPath("$[0].createdAt").exists());
        verify(chatService).getMyRooms(1L);
    }

    // 채팅 기록의 메시지와 페이지 메타데이터 검증
    @Test
    void getMessages_nonEmptyResponse() throws Exception {
        when(chatService.getMessages(10L, 1L, 0, 30)).thenReturn(
                new PageImpl<>(List.of(message("안녕하세요")), PageRequest.of(0, 30), 1));
        mockMvc.perform(get("/api/chat/rooms/10/messages").principal(authentication(1L)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].messageId").value(100))
                .andExpect(jsonPath("$.content[0].content").value("안녕하세요"))
                .andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.totalPages").value(1));
        verify(chatService).getMessages(10L, 1L, 0, 30);
    }

    // 서비스의 비즈니스 예외가 올바른 HTTP 응답으로 변환되는지 검증
    @Test
    void createRoom_self_shouldReturn400() throws Exception {
        when(chatService.createOrGetRoom(1L, 1L))
                .thenThrow(new BusinessException(ErrorCode.CHAT_SELF_NOT_ALLOWED));
        mockMvc.perform(post("/api/chat/rooms").contentType("application/json").content("{\"targetMemberId\":1}")
                        .principal(authentication(1L)))
                .andExpect(status().is(400))
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.code").value("CHAT_SELF_NOT_ALLOWED"));
        verify(chatService).createOrGetRoom(1L, 1L);
    }

    // 서비스의 비즈니스 예외가 올바른 HTTP 응답으로 변환되는지 검증
    @Test
    void createRoom_missingMember_shouldReturn404() throws Exception {
        when(chatService.createOrGetRoom(1L, 2L))
                .thenThrow(new BusinessException(ErrorCode.MEMBER_NOT_FOUND));
        mockMvc.perform(post("/api/chat/rooms").contentType("application/json").content("{\"targetMemberId\":2}")
                        .principal(authentication(1L)))
                .andExpect(status().is(404))
                .andExpect(jsonPath("$.status").value(404))
                .andExpect(jsonPath("$.code").value("MEMBER_NOT_FOUND"));
        verify(chatService).createOrGetRoom(1L, 2L);
    }

    // 서비스의 비즈니스 예외가 올바른 HTTP 응답으로 변환되는지 검증
    @Test
    void getMyRooms_missingMember_shouldReturn404() throws Exception {
        when(chatService.getMyRooms(1L))
                .thenThrow(new BusinessException(ErrorCode.MEMBER_NOT_FOUND));
        mockMvc.perform(get("/api/chat/rooms")
                        .principal(authentication(1L)))
                .andExpect(status().is(404))
                .andExpect(jsonPath("$.status").value(404))
                .andExpect(jsonPath("$.code").value("MEMBER_NOT_FOUND"));
        verify(chatService).getMyRooms(1L);
    }

    // 서비스의 비즈니스 예외가 올바른 HTTP 응답으로 변환되는지 검증
    @Test
    void sendMessage_outsider_shouldReturn403() throws Exception {
        when(chatService.sendMessage(10L, 1L, "hello"))
                .thenThrow(new BusinessException(ErrorCode.CHAT_ROOM_ACCESS_DENIED));
        mockMvc.perform(post("/api/chat/rooms/10/messages").contentType("application/json").content("{\"content\":\"hello\"}")
                        .principal(authentication(1L)))
                .andExpect(status().is(403))
                .andExpect(jsonPath("$.status").value(403))
                .andExpect(jsonPath("$.code").value("CHAT_ROOM_ACCESS_DENIED"));
        verify(chatService).sendMessage(10L, 1L, "hello");
    }

    // 서비스의 비즈니스 예외가 올바른 HTTP 응답으로 변환되는지 검증
    @Test
    void sendMessage_missingRoom_shouldReturn404() throws Exception {
        when(chatService.sendMessage(10L, 1L, "hello"))
                .thenThrow(new BusinessException(ErrorCode.CHAT_ROOM_NOT_FOUND));
        mockMvc.perform(post("/api/chat/rooms/10/messages").contentType("application/json").content("{\"content\":\"hello\"}")
                        .principal(authentication(1L)))
                .andExpect(status().is(404))
                .andExpect(jsonPath("$.status").value(404))
                .andExpect(jsonPath("$.code").value("CHAT_ROOM_NOT_FOUND"));
        verify(chatService).sendMessage(10L, 1L, "hello");
    }

    // 서비스의 비즈니스 예외가 올바른 HTTP 응답으로 변환되는지 검증
    @Test
    void getMessages_outsider_shouldReturn403() throws Exception {
        when(chatService.getMessages(10L, 1L, 0, 30))
                .thenThrow(new BusinessException(ErrorCode.CHAT_ROOM_ACCESS_DENIED));
        mockMvc.perform(get("/api/chat/rooms/10/messages")
                        .principal(authentication(1L)))
                .andExpect(status().is(403))
                .andExpect(jsonPath("$.status").value(403))
                .andExpect(jsonPath("$.code").value("CHAT_ROOM_ACCESS_DENIED"));
        verify(chatService).getMessages(10L, 1L, 0, 30);
    }

    // 서비스의 비즈니스 예외가 올바른 HTTP 응답으로 변환되는지 검증
    @Test
    void getMessages_missingRoom_shouldReturn404() throws Exception {
        when(chatService.getMessages(10L, 1L, 0, 30))
                .thenThrow(new BusinessException(ErrorCode.CHAT_ROOM_NOT_FOUND));
        mockMvc.perform(get("/api/chat/rooms/10/messages")
                        .principal(authentication(1L)))
                .andExpect(status().is(404))
                .andExpect(jsonPath("$.status").value(404))
                .andExpect(jsonPath("$.code").value("CHAT_ROOM_NOT_FOUND"));
        verify(chatService).getMessages(10L, 1L, 0, 30);
    }

    // 서비스의 비즈니스 예외가 올바른 HTTP 응답으로 변환되는지 검증
    @Test
    void getMessages_negativePage_shouldReturn400() throws Exception {
        when(chatService.getMessages(10L, 1L, -1, 30))
                .thenThrow(new BusinessException(ErrorCode.INVALID_PAGE));
        mockMvc.perform(get("/api/chat/rooms/10/messages").param("page", "-1")
                        .principal(authentication(1L)))
                .andExpect(status().is(400))
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.code").value("INVALID_PAGE"));
        verify(chatService).getMessages(10L, 1L, -1, 30);
    }

    // 서비스의 비즈니스 예외가 올바른 HTTP 응답으로 변환되는지 검증
    @Test
    void getMessages_zeroSize_shouldReturn400() throws Exception {
        when(chatService.getMessages(10L, 1L, 0, 0))
                .thenThrow(new BusinessException(ErrorCode.INVALID_PAGE));
        mockMvc.perform(get("/api/chat/rooms/10/messages").param("size", "0")
                        .principal(authentication(1L)))
                .andExpect(status().is(400))
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.code").value("INVALID_PAGE"));
        verify(chatService).getMessages(10L, 1L, 0, 0);
    }

    // 서비스의 비즈니스 예외가 올바른 HTTP 응답으로 변환되는지 검증
    @Test
    void getMessages_largeSize_shouldReturn400() throws Exception {
        when(chatService.getMessages(10L, 1L, 0, 101))
                .thenThrow(new BusinessException(ErrorCode.INVALID_PAGE));
        mockMvc.perform(get("/api/chat/rooms/10/messages").param("size", "101")
                        .principal(authentication(1L)))
                .andExpect(status().is(400))
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.code").value("INVALID_PAGE"));
        verify(chatService).getMessages(10L, 1L, 0, 101);
    }

}
