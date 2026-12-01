package com.example.devboard.controller;

import com.example.devboard.service.ChatImageService;
import com.example.devboard.service.ChatService;
import com.example.devboard.service.ChatService.ChatMessageResponse;
import com.example.devboard.exception.BusinessException;
import com.example.devboard.exception.ErrorCode;
import org.springframework.messaging.MessagingException;
import org.mockito.InOrder;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.util.List;

import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@WebMvcTest(ChatImageController.class)
@AutoConfigureMockMvc(addFilters = false)
class ChatImageControllerTest {

    private static final String PNG = "12345678-1234-1234-1234-123456789abc.png";
    private static final String JPG = "12345678-1234-1234-1234-123456789abc.jpg";
    private static final String URL = "/uploads/chat/" + PNG;
    private static final String API = "/api/chat/rooms/10/images";


    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private ChatImageService chatImageService;

    @MockitoBean
    private ChatService chatService;

    @MockitoBean
    private SimpMessagingTemplate messagingTemplate;

    // 정상 로그인 사용자 생성
    private UsernamePasswordAuthenticationToken authentication(Long memberId) {

        UsernamePasswordAuthenticationToken authentication =
                new UsernamePasswordAuthenticationToken(
                        "test@test.com",
                        null,
                        List.of()
                );

        // 실제 Controller가 사용하는 회원 ID 저장
        authentication.setDetails(memberId);

        return authentication;
    }

    // 테스트용 PNG 파일 생성
    private MockMultipartFile imageFile() {

        return new MockMultipartFile(
                "file",
                PNG,
                "image/png",
                new byte[]{1, 2, 3}
        );
    }

    // 1. 이미지 업로드 성공
    @Test
    void uploadImage_success() throws Exception {

        // given
        MockMultipartFile file = imageFile();

        ChatMessageResponse response = mock(ChatMessageResponse.class);

        when(chatImageService.upload(any()))
                .thenReturn(URL);

        when(chatService.sendImageMessage(
                10L,
                1L,
                URL,
                "사진입니다."
        )).thenReturn(response);

        // when & then
        mockMvc.perform(
                        multipart("/api/chat/rooms/10/images")
                                .file(file)
                                .param("caption", "사진입니다.")
                                .principal(authentication(1L))
                )
                .andExpect(status().isCreated());

        // 채팅방 참여자 검증
        verify(chatService).validateRoomMember(10L, 1L);

        // 이미지 저장 확인
        verify(chatImageService).upload(any());

        // 이미지 메시지 DB 저장 확인
        verify(chatService).sendImageMessage(
                10L,
                1L,
                URL,
                "사진입니다."
        );

        // WebSocket 구독자에게 전송 확인
        verify(messagingTemplate).convertAndSend(
                eq("/topic/chat/rooms/10"),
                same(response)
        );
    }

    // 2. 설명 없이 이미지 업로드 성공
    @Test
    void uploadImage_withoutCaption_success() throws Exception {

        // given
        ChatMessageResponse response = mock(ChatMessageResponse.class);

        when(chatImageService.upload(any()))
                .thenReturn(URL);

        when(chatService.sendImageMessage(
                10L, 1L, URL, null
        )).thenReturn(response);

        // when & then
        mockMvc.perform(
                        multipart("/api/chat/rooms/10/images")
                                .file(imageFile())
                                .principal(authentication(1L))
                )
                .andExpect(status().isCreated());

        verify(chatService).sendImageMessage(
                10L, 1L, URL, null
        );
    }

    // 3. 채팅방 참여자가 아닌 경우 업로드 차단
    @Test
    void uploadImage_notRoomMember_shouldReturn403() throws Exception {

        // given
        doThrow(new BusinessException(ErrorCode.CHAT_ROOM_ACCESS_DENIED))
                .when(chatService)
                .validateRoomMember(10L, 1L);

        // when & then
        mockMvc.perform(
                        multipart("/api/chat/rooms/10/images")
                                .file(imageFile())
                                .principal(authentication(1L))
                )
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("CHAT_ROOM_ACCESS_DENIED"));

        // 권한 검증에 실패하면 파일 저장과 메시지 전송을 수행하지 않는다.
        verifyNoInteractions(chatImageService);
        verifyNoInteractions(messagingTemplate);
        verify(chatService, never()).sendImageMessage(
                anyLong(), anyLong(), anyString(), any()
        );
    }

    // 4. PNG 이미지 조회 성공
    @Test
    void getImage_png_success() throws Exception {

        // given
        byte[] imageBytes = {1, 2, 3, 4};

        when(chatImageService.readImage(PNG))
                .thenReturn(imageBytes);

        when(chatImageService.getImageContentType(PNG))
                .thenReturn("image/png");

        // when & then
        mockMvc.perform(
                        get(API + "/" + PNG)
                                .principal(authentication(1L))
                )
                .andExpect(status().isOk())
                .andExpect(content().contentType(MediaType.IMAGE_PNG))
                .andExpect(content().bytes(imageBytes))
                .andExpect(header().string("X-Content-Type-Options", "nosniff"))
                .andExpect(header().string(
                        "Cache-Control",
                        org.hamcrest.Matchers.containsString("no-store")
                ));

        verify(chatService).validateRoomImage(10L, 1L, PNG);
        verify(chatImageService).readImage(PNG);
    }

    // 5. JPEG 이미지 조회 성공
    @Test
    void getImage_jpeg_success() throws Exception {

        // given
        byte[] imageBytes = {5, 6, 7};

        when(chatImageService.readImage(JPG))
                .thenReturn(imageBytes);

        when(chatImageService.getImageContentType(JPG))
                .thenReturn("image/jpeg");

        // when & then
        mockMvc.perform(
                        get(API + "/" + JPG)
                                .principal(authentication(1L))
                )
                .andExpect(status().isOk())
                .andExpect(content().contentType(MediaType.IMAGE_JPEG))
                .andExpect(content().bytes(imageBytes));
    }

    // 6. 인증 정보 없이 이미지 조회
    @Test
    void getImage_noAuthentication_shouldReturn401() throws Exception {

        // when & then
        mockMvc.perform(
                        get(API + "/" + PNG)
                )
                .andExpect(status().isUnauthorized());

        verifyNoInteractions(chatService, chatImageService);
    }

    // 7. 인증되지 않은 사용자 이미지 조회
    @Test
    void getImage_unauthenticated_shouldReturn401() throws Exception {

        // given
        UsernamePasswordAuthenticationToken auth =
                new UsernamePasswordAuthenticationToken(
                        "test@test.com",
                        "password"
                );

        // when & then
        mockMvc.perform(
                        get(API + "/" + PNG)
                                .principal(auth)
                )
                .andExpect(status().isUnauthorized());

        verifyNoInteractions(chatService, chatImageService);
    }

    // 8. 인증 정보에 회원 ID가 없는 경우
    @Test
    void getImage_missingMemberId_shouldReturn401() throws Exception {

        // given: 인증은 되었지만 details에 회원 ID가 없음
        UsernamePasswordAuthenticationToken auth =
                new UsernamePasswordAuthenticationToken(
                        "test@test.com",
                        null,
                        List.of()
                );

        // when & then
        mockMvc.perform(
                        get(API + "/" + PNG)
                                .principal(auth)
                )
                .andExpect(status().isUnauthorized());

        verifyNoInteractions(chatService, chatImageService);
    }

    // 9. 잘못된 채팅방 ID
    @Test
    void getImage_invalidRoomId_shouldReturn400() throws Exception {

        // when & then
        mockMvc.perform(
                        get("/api/chat/rooms/abc/images/test.png")
                                .principal(authentication(1L))
                )
                .andExpect(status().isBadRequest());

        verifyNoInteractions(chatService, chatImageService);
    }

    // 10. 이미지 조회 시 채팅방 참여자 검증 실패
    @Test
    void getImage_notRoomMember_shouldReturn403() throws Exception {

        // given
        doThrow(new BusinessException(ErrorCode.CHAT_ROOM_ACCESS_DENIED))
                .when(chatService)
                .validateRoomImage(10L, 1L, PNG);

        // when & then
        mockMvc.perform(
                        get(API + "/" + PNG)
                                .principal(authentication(1L))
                )
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("CHAT_ROOM_ACCESS_DENIED"));

        // 권한 검증 실패 후 파일을 읽지 않아야 한다.
        verifyNoInteractions(chatImageService);
    }

    // 정상 업로드 준비: 파일 저장과 메시지 저장을 모킹한다.
    private ChatMessageResponse prepareUpload(String caption) {
        ChatMessageResponse response = mock(ChatMessageResponse.class);
        when(chatImageService.upload(any())).thenReturn(URL);
        when(chatService.sendImageMessage(10L, 1L, URL, caption))
                .thenReturn(response);
        return response;
    }

    // 최대 길이의 설명은 허용하고 호출 순서를 검증한다.
    @Test
    void uploadImage_maxCaption_success() throws Exception {
        String caption = "a".repeat(2000);
        ChatMessageResponse response = prepareUpload(caption);
        mockMvc.perform(multipart(API).file(imageFile())
                        .param("caption", caption).principal(authentication(1L)))
                .andExpect(status().isCreated());
        InOrder order = inOrder(chatService, chatImageService, messagingTemplate);
        order.verify(chatService).validateRoomMember(10L, 1L);
        order.verify(chatImageService).upload(any());
        order.verify(chatService).sendImageMessage(10L, 1L, URL, caption);
        order.verify(messagingTemplate).convertAndSend(eq("/topic/chat/rooms/10"), same(response));
        verify(chatImageService, never()).delete(anyString());
    }

    // 설명 길이 초과 시 파일을 저장하지 않는다.
    @Test
    void uploadImage_captionTooLong_shouldReturn400() throws Exception {
        mockMvc.perform(multipart(API).file(imageFile())
                        .param("caption", "a".repeat(2001)).principal(authentication(1L)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_CHAT_MESSAGE"));
        verify(chatService).validateRoomMember(10L, 1L);
        verifyNoMoreInteractions(chatService);
        verifyNoInteractions(chatImageService, messagingTemplate);
    }

    // 파일 저장 실패 시 DB 저장 및 실시간 전송을 수행하지 않는다.
    @Test
    void uploadImage_invalidFile_shouldReturn400() throws Exception {
        when(chatImageService.upload(any())).thenThrow(new BusinessException(ErrorCode.INVALID_CHAT_IMAGE));
        mockMvc.perform(multipart(API).file(imageFile()).principal(authentication(1L)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_CHAT_IMAGE"));
        verify(chatService).validateRoomMember(10L, 1L);
        verifyNoMoreInteractions(chatService);
        verify(chatImageService, never()).delete(anyString());
        verifyNoInteractions(messagingTemplate);
    }

    // DB 저장 실패 시 파일을 정리하고 원래 오류를 반환한다.
    @Test
    void uploadImage_databaseFailure_deletesFile() throws Exception {
        when(chatImageService.upload(any())).thenReturn(URL);
        when(chatService.sendImageMessage(10L, 1L, URL, null))
                .thenThrow(new BusinessException(ErrorCode.INTERNAL_SERVER_ERROR));
        mockMvc.perform(multipart(API).file(imageFile()).principal(authentication(1L)))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.code").value("INTERNAL_SERVER_ERROR"));
        InOrder order = inOrder(chatImageService, chatService);
        order.verify(chatImageService).upload(any());
        order.verify(chatService).sendImageMessage(10L, 1L, URL, null);
        order.verify(chatImageService).delete(URL);
        verifyNoInteractions(messagingTemplate);
    }

    // 파일 정리 실패가 최초 예외를 덮어쓰지 않는지 확인한다.
    @Test
    void uploadImage_cleanupFailure_preservesOriginalException() throws Exception {
        BusinessException original = new BusinessException(ErrorCode.CHAT_ROOM_NOT_FOUND);
        BusinessException cleanup = new BusinessException(ErrorCode.INTERNAL_SERVER_ERROR);
        when(chatImageService.upload(any())).thenReturn(URL);
        when(chatService.sendImageMessage(10L, 1L, URL, null)).thenThrow(original);
        doThrow(cleanup).when(chatImageService).delete(URL);
        mockMvc.perform(multipart(API).file(imageFile()).principal(authentication(1L)))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("CHAT_ROOM_NOT_FOUND"));
        org.junit.jupiter.api.Assertions.assertArrayEquals(new Throwable[]{cleanup}, original.getSuppressed());
        verify(chatImageService).delete(URL);
        verifyNoInteractions(messagingTemplate);
    }

    // 실시간 전송 실패에도 저장된 이미지와 성공 응답을 유지한다.
    @Test
    void uploadImage_broadcastFailure_keepsImage() throws Exception {
        ChatMessageResponse response = prepareUpload(null);
        doThrow(new MessagingException("전송 실패")).when(messagingTemplate)
                .convertAndSend(eq("/topic/chat/rooms/10"), same(response));
        mockMvc.perform(multipart(API).file(imageFile()).principal(authentication(1L)))
                .andExpect(status().isCreated());
        verify(chatService).sendImageMessage(10L, 1L, URL, null);
        verify(messagingTemplate).convertAndSend(eq("/topic/chat/rooms/10"), same(response));
        verify(chatImageService, never()).delete(anyString());
    }

    // 인증되지 않은 업로드 요청은 서비스에 전달하지 않는다.
    @Test
    void uploadImage_noAuthentication_shouldReturn401() throws Exception {
        mockMvc.perform(multipart(API).file(imageFile()))
                .andExpect(status().isUnauthorized());
        verifyNoInteractions(chatService, chatImageService, messagingTemplate);
    }

    // 소속 관계 또는 파일명 검증 실패 시 디스크 접근을 차단한다.
    @Test
    void getImage_missingRoom() throws Exception {
        doThrow(new BusinessException(ErrorCode.CHAT_ROOM_NOT_FOUND)).when(chatService)
                .validateRoomImage(10L, 1L, PNG);
        mockMvc.perform(get(API + "/" + PNG).principal(authentication(1L)))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("CHAT_ROOM_NOT_FOUND"));
        verifyNoInteractions(chatImageService, messagingTemplate);
    }

    // 소속 관계 또는 파일명 검증 실패 시 디스크 접근을 차단한다.
    @Test
    void getImage_differentRoomImage() throws Exception {
        doThrow(new BusinessException(ErrorCode.CHAT_IMAGE_NOT_FOUND)).when(chatService)
                .validateRoomImage(10L, 1L, PNG);
        mockMvc.perform(get(API + "/" + PNG).principal(authentication(1L)))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("CHAT_IMAGE_NOT_FOUND"));
        verifyNoInteractions(chatImageService, messagingTemplate);
    }

    // 소속 관계 또는 파일명 검증 실패 시 디스크 접근을 차단한다.
    @Test
    void getImage_invalidFilename() throws Exception {
        doThrow(new BusinessException(ErrorCode.INVALID_CHAT_IMAGE)).when(chatService)
                .validateRoomImage(10L, 1L, "invalid.png");
        mockMvc.perform(get(API + "/" + "invalid.png").principal(authentication(1L)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_CHAT_IMAGE"));
        verifyNoInteractions(chatImageService, messagingTemplate);
    }

    // 권한 검증 후 파일 조회 오류를 올바른 HTTP 상태로 변환한다.
    @Test
    void getImage_missingFile() throws Exception {
        when(chatImageService.readImage(PNG)).thenThrow(new BusinessException(ErrorCode.CHAT_IMAGE_NOT_FOUND));
        mockMvc.perform(get(API + "/" + PNG).principal(authentication(1L)))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("CHAT_IMAGE_NOT_FOUND"));
        verify(chatService).validateRoomImage(10L, 1L, PNG);
        verify(chatImageService, never()).getImageContentType(anyString());
    }

    // 권한 검증 후 파일 조회 오류를 올바른 HTTP 상태로 변환한다.
    @Test
    void getImage_storageFailure() throws Exception {
        when(chatImageService.readImage(PNG)).thenThrow(new BusinessException(ErrorCode.INTERNAL_SERVER_ERROR));
        mockMvc.perform(get(API + "/" + PNG).principal(authentication(1L)))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.code").value("INTERNAL_SERVER_ERROR"));
        verify(chatService).validateRoomImage(10L, 1L, PNG);
        verify(chatImageService, never()).getImageContentType(anyString());
    }

    // 잘못된 인증 details를 차단한다.
    @Test
    void getImage_wrongType_shouldReturn401() throws Exception {
        var auth = authentication(1L);
        auth.setDetails("1");
        mockMvc.perform(get(API + "/" + PNG).principal(auth))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("HTTP_401"));
        verifyNoInteractions(chatService, chatImageService, messagingTemplate);
    }

    // 잘못된 인증 details를 차단한다.
    @Test
    void getImage_zeroId_shouldReturn401() throws Exception {
        var auth = authentication(1L);
        auth.setDetails(0L);
        mockMvc.perform(get(API + "/" + PNG).principal(auth))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("HTTP_401"));
        verifyNoInteractions(chatService, chatImageService, messagingTemplate);
    }

    // 잘못된 인증 details를 차단한다.
    @Test
    void getImage_negativeId_shouldReturn401() throws Exception {
        var auth = authentication(1L);
        auth.setDetails(-1L);
        mockMvc.perform(get(API + "/" + PNG).principal(auth))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("HTTP_401"));
        verifyNoInteractions(chatService, chatImageService, messagingTemplate);
    }

    // 존재하지 않는 채팅방에는 업로드할 수 없다.
    @Test
    void uploadImage_missingRoom_shouldReturn404() throws Exception {
        doThrow(new BusinessException(ErrorCode.CHAT_ROOM_NOT_FOUND)).when(chatService)
                .validateRoomMember(10L, 1L);
        mockMvc.perform(multipart(API).file(imageFile()).principal(authentication(1L)))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("CHAT_ROOM_NOT_FOUND"));
        verifyNoInteractions(chatImageService, messagingTemplate);
    }
}
