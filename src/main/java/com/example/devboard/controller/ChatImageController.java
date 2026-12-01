package com.example.devboard.controller;

import com.example.devboard.exception.BusinessException;
import com.example.devboard.exception.ErrorCode;

import com.example.devboard.service.ChatImageService;
import com.example.devboard.service.ChatService;
import com.example.devboard.service.ChatService.ChatMessageResponse;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;

import org.springframework.messaging.MessagingException;
import org.springframework.messaging.simp.SimpMessagingTemplate;

import org.springframework.security.core.Authentication;

import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/chat/rooms/{roomId}/images")
@Tag(
        name = "채팅 이미지 API",
        description = "채팅 이미지 업로드, 실시간 메시지 전달 및 이미지 조회 API"
)
public class ChatImageController {

    // =====================================================
    // 1. 로그 및 공통 설정
    // =====================================================

    private static final Logger log =
            LoggerFactory.getLogger(ChatImageController.class);

    // 이미지 설명 최대 길이
    private static final int MAX_CAPTION_LENGTH = 2000;

    // WebSocket 채팅방 구독 경로
    private static final String CHAT_TOPIC_PREFIX =
            "/topic/chat/rooms/";

    // =====================================================
    // 2. 서비스 의존성
    // =====================================================

    private final ChatImageService chatImageService;
    private final ChatService chatService;
    private final SimpMessagingTemplate messagingTemplate;

    // 생성자를 통한 의존성 주입
    public ChatImageController(
            ChatImageService chatImageService,
            ChatService chatService,
            SimpMessagingTemplate messagingTemplate
    ) {
        this.chatImageService = chatImageService;
        this.chatService = chatService;
        this.messagingTemplate = messagingTemplate;
    }

    // =====================================================
    // 3. 인증된 회원 ID 조회
    // =====================================================

    /**
     * JWT 인증 정보에서 로그인한 회원 ID를 조회한다.
     *
     * JWT 필터가 Authentication details에
     * Long 타입 회원 ID를 저장하는 구조를 사용한다.
     */
    private Long getAuthenticatedMemberId(
            Authentication authentication
    ) {

        // 인증 정보가 없거나 인증되지 않은 경우
        if (authentication == null
                || !authentication.isAuthenticated()) {

            throw new ResponseStatusException(
                    HttpStatus.UNAUTHORIZED,
                    "로그인이 필요합니다."
            );
        }

        // JWT 인증 정보에 저장된 회원 ID 조회
        Object details = authentication.getDetails();

        // 회원 ID가 없거나 Long 타입이 아니거나
        // 0 이하의 값인 경우 인증 실패 처리
        if (!(details instanceof Long memberId)
                || memberId <= 0) {

            throw new ResponseStatusException(
                    HttpStatus.UNAUTHORIZED,
                    "유효하지 않은 인증 정보입니다."
            );
        }

        return memberId;
    }

    // =====================================================
    // 4. 채팅 이미지 업로드
    // =====================================================

    @Operation(
            summary = "채팅 이미지 업로드",
            description = """
                    로그인한 채팅방 참여자가 이미지를 업로드합니다.

                    1. JWT 인증 정보로 회원을 확인합니다.
                    2. 채팅방 참여 권한을 검증합니다.
                    3. 이미지 설명의 길이를 검증합니다.
                    4. 이미지 파일을 서버에 저장합니다.
                    5. 이미지 메시지를 데이터베이스에 저장합니다.
                    6. WebSocket 구독자에게 이미지 메시지를 전달합니다.

                    지원 이미지 형식: JPG, JPEG, PNG, WEBP

                    이미지 설명은 선택 사항이며 최대 2000자입니다.

                    DB 저장 실패 시 업로드된 이미지 파일을 정리합니다.

                    WebSocket 전송에 실패하더라도 저장된 메시지는 유지됩니다.

                    WebSocket 전송 경로:
                    /topic/chat/rooms/{roomId}
                    """,
            security = @SecurityRequirement(
                    name = "bearerAuth"
            )
    )
    @ApiResponses({
            @ApiResponse(
                    responseCode = "201",
                    description = "이미지 업로드 및 메시지 저장 성공",
                    content = @Content(
                            mediaType = "application/json",
                            schema = @Schema(
                                    implementation =
                                            ChatMessageResponse.class
                            )
                    )
            ),
            @ApiResponse(
                    responseCode = "400",
                    description = "잘못된 이미지 파일 또는 요청"
            ),
            @ApiResponse(
                    responseCode = "401",
                    description = "JWT 인증 필요"
            ),
            @ApiResponse(
                    responseCode = "403",
                    description = "채팅방 참여 권한 없음"
            ),
            @ApiResponse(
                    responseCode = "404",
                    description = "채팅방을 찾을 수 없음"
            ),
            @ApiResponse(
                    responseCode = "500",
                    description = "이미지 또는 메시지 저장 중 서버 오류"
            )
    })
    @PostMapping(
            consumes = MediaType.MULTIPART_FORM_DATA_VALUE
    )
    public ResponseEntity<ChatMessageResponse> uploadImage(

            @Parameter(
                    description = "이미지를 전송할 채팅방 ID",
                    example = "1"
            )
            @PathVariable Long roomId,

            @Parameter(
                    description = "업로드할 이미지 파일",
                    required = true
            )
            @RequestParam("file")
            MultipartFile file,

            @Parameter(
                    description = "이미지와 함께 전송할 메시지 (최대 2000자)",
                    example = "오늘 찍은 사진입니다."
            )
            @RequestParam(required = false)
            String caption,

            // Spring Security 인증 정보는 Swagger에서 숨긴다.
            @Parameter(hidden = true)
            Authentication authentication
    ) {

        // 1. 로그인한 회원 ID 확인
        Long memberId =
                getAuthenticatedMemberId(authentication);

        // 2. 해당 회원이 채팅방 참여자인지 확인
        // 권한이 없는 회원은 파일을 저장하기 전에 차단한다.
        chatService.validateRoomMember(
                roomId,
                memberId
        );

        // 3. 이미지 설명 유효성 검증
        // 잘못된 설명으로 인해 불필요한 파일이 저장되는 것을 방지한다.
        validateCaption(caption);

        // 4. 이미지 파일을 서버에 저장
        String imageUrl =
                chatImageService.upload(file);

        // 5. 이미지 메시지를 데이터베이스에 저장
        ChatMessageResponse response;

        try {

            response = chatService.sendImageMessage(
                    roomId,
                    memberId,
                    imageUrl,
                    caption
            );

        } catch (RuntimeException e) {

            // 메시지 저장 실패 시 서버에 남은 이미지 파일 정리
            cleanupUploadedImage(imageUrl, e);

            // 최초 발생한 예외를 그대로 전달한다.
            throw e;
        }

        // 6. 채팅방 구독자에게 실시간 이미지 메시지 전달
        // DB 저장이 완료된 이후에 실행한다.
        broadcastImageMessage(
                roomId,
                response
        );

        // 7. 이미지 메시지 저장 성공 응답 반환
        return ResponseEntity
                .status(HttpStatus.CREATED)
                .body(response);
    }

    // =====================================================
    // 5. 이미지 설명 유효성 검사
    // =====================================================

    private void validateCaption(String caption) {

        // 이미지 설명은 선택 사항이므로 null을 허용한다.
        // 단, 최대 길이는 2000자로 제한한다.
        if (caption != null
                && caption.length() > MAX_CAPTION_LENGTH) {

            throw new BusinessException(
                    ErrorCode.INVALID_CHAT_MESSAGE
            );
        }
    }

    // =====================================================
    // 6. DB 저장 실패 시 이미지 파일 정리
    // =====================================================

    /**
     * 이미지 파일은 저장되었지만 DB 저장에 실패한 경우
     * 불필요하게 남은 이미지 파일을 삭제한다.
     */
    private void cleanupUploadedImage(
            String imageUrl,
            RuntimeException originalException
    ) {

        try {

            // 앞서 구현한 ChatImageService 삭제 기능 호출
            chatImageService.delete(imageUrl);

        } catch (RuntimeException cleanupException) {

            // 정리 과정에서 발생한 예외가
            // 최초 발생한 예외를 덮어쓰지 않도록 한다.
            if (originalException != cleanupException) {

                originalException.addSuppressed(
                        cleanupException
                );
            }

            // 이미지 정리 실패 원인을 서버 로그에 기록한다.
            log.error(
                    "채팅 이미지 정리에 실패했습니다. imageUrl={}",
                    imageUrl,
                    cleanupException
            );
        }
    }

    // =====================================================
    // 7. WebSocket 이미지 메시지 전달
    // =====================================================

    /**
     * DB에 저장된 이미지 메시지를 WebSocket으로 전달한다.
     *
     * 실시간 전달에 실패하더라도 이미 저장된
     * 이미지 파일과 메시지는 삭제하지 않는다.
     */
    private void broadcastImageMessage(
            Long roomId,
            ChatMessageResponse response
    ) {

        try {

            // 해당 채팅방의 구독자에게 메시지 전달
            messagingTemplate.convertAndSend(
                    CHAT_TOPIC_PREFIX + roomId,
                    response
            );

        } catch (MessagingException e) {

            // DB 저장은 완료되었으므로 이미지를 삭제하지 않는다.
            // 실시간 전달 실패는 서버 로그에 기록한다.
            log.error(
                    "채팅 이미지 실시간 전송에 실패했습니다. "
                            + "roomId={}, messageId={}",
                    roomId,
                    response.messageId(),
                    e
            );
        }
    }

    // =====================================================
    // 8. 채팅 이미지 조회
    // =====================================================

    @Operation(
            summary = "채팅 이미지 조회",
            description = """
                    채팅방에 저장된 이미지를 조회합니다.

                    1. JWT 인증 정보를 확인합니다.
                    2. 채팅방 참여 권한을 검증합니다.
                    3. 요청한 이미지가 해당 채팅방에 속하는지 검증합니다.
                    4. 이미지 파일을 읽어 반환합니다.

                    다른 채팅방에 등록된 이미지는 조회할 수 없습니다.

                    이미지 형식에 맞는 Content-Type을 반환하며,
                    민감한 이미지의 캐시 저장을 방지합니다.
                    """,
            security = @SecurityRequirement(
                    name = "bearerAuth"
            )
    )
    @ApiResponses({
            @ApiResponse(
                    responseCode = "200",
                    description = "이미지 조회 성공",
                    content = @Content(
                            mediaType = "image/*",
                            schema = @Schema(
                                    type = "string",
                                    format = "binary"
                            )
                    )
            ),
            @ApiResponse(
                    responseCode = "400",
                    description = "잘못된 이미지 파일명 또는 요청"
            ),
            @ApiResponse(
                    responseCode = "401",
                    description = "JWT 인증 필요"
            ),
            @ApiResponse(
                    responseCode = "403",
                    description = "채팅방 참여 권한 없음"
            ),
            @ApiResponse(
                    responseCode = "404",
                    description = "채팅방 또는 해당 채팅방의 이미지를 찾을 수 없음"
            ),
            @ApiResponse(
                    responseCode = "500",
                    description = "이미지 조회 중 서버 오류"
            )
    })
    @GetMapping("/{filename:.+}")
    public ResponseEntity<byte[]> getImage(

            @Parameter(
                    description = "이미지가 속한 채팅방 ID",
                    example = "1"
            )
            @PathVariable Long roomId,

            @Parameter(
                    description = "조회할 UUID 기반 이미지 파일명",
                    example = "12345678-1234-1234-1234-123456789abc.png"
            )
            @PathVariable String filename,

            @Parameter(hidden = true)
            Authentication authentication
    ) {

        // 1. 로그인한 회원 ID 확인
        Long memberId =
                getAuthenticatedMemberId(authentication);

        // 2. 채팅방 참여 권한 및 이미지 소속 관계 검증
        // 다른 채팅방의 이미지에 접근하는 것을 방지한다.
        chatService.validateRoomImage(
                roomId,
                memberId,
                filename
        );

        // 3. 권한 검증이 완료된 이미지 파일 읽기
        byte[] imageBytes =
                chatImageService.readImage(filename);

        // 4. 이미지 확장자에 맞는 Content-Type 설정
        MediaType contentType =
                MediaType.parseMediaType(
                        chatImageService.getImageContentType(
                                filename
                        )
                );

        // 5. 이미지 응답 반환
        return ResponseEntity.ok()

                // 실제 이미지 형식에 맞는 Content-Type 설정
                .contentType(contentType)

                // 민감한 채팅 이미지의 캐시 저장 방지
                .cacheControl(CacheControl.noStore())

                // 브라우저가 Content-Type을 임의로 추측하지 않도록 설정
                .header(
                        "X-Content-Type-Options",
                        "nosniff"
                )

                // 이미지 데이터 반환
                .body(imageBytes);
    }
}