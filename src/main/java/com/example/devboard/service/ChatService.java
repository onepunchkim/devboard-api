package com.example.devboard.service;

import com.example.devboard.entity.ChatMessage;
import com.example.devboard.entity.ChatMessage.MessageType;
import com.example.devboard.entity.ChatRoom;
import com.example.devboard.entity.ChatRoomMember;
import com.example.devboard.entity.Member;

import com.example.devboard.exception.BusinessException;
import com.example.devboard.exception.ErrorCode;

import com.example.devboard.repository.ChatMessageRepository;
import com.example.devboard.repository.ChatRoomMemberRepository;
import com.example.devboard.repository.ChatRoomRepository;
import com.example.devboard.repository.MemberRepository;

import jakarta.transaction.Transactional;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.List;

@Service
@Transactional
public class ChatService {

    // =====================================================
    // 1. 채팅 관련 공통 설정
    // =====================================================

    // 채팅 메시지 최대 길이
    private static final int MAX_MESSAGE_LENGTH = 2000;

    // 이미지 URL 최대 길이
    private static final int MAX_IMAGE_URL_LENGTH = 500;

    // 채팅 기록 조회 시 최대 페이지 크기
    private static final int MAX_PAGE_SIZE = 100;

    // DB에 저장되는 채팅 이미지 URL 접두사
    private static final String CHAT_IMAGE_PREFIX =
            "/uploads/chat/";

    // UUID 기반 이미지 파일명 검증 정규식
    private static final String IMAGE_FILENAME_PATTERN =
            "[a-fA-F0-9]{8}-"
                    + "[a-fA-F0-9]{4}-"
                    + "[a-fA-F0-9]{4}-"
                    + "[a-fA-F0-9]{4}-"
                    + "[a-fA-F0-9]{12}"
                    + "\\.(jpg|jpeg|png|webp)";

    // =====================================================
    // 2. Repository 의존성
    // =====================================================

    private final ChatRoomRepository chatRoomRepository;
    private final ChatRoomMemberRepository chatRoomMemberRepository;
    private final MemberRepository memberRepository;
    private final ChatMessageRepository chatMessageRepository;

    // 생성자를 통한 의존성 주입
    public ChatService(
            ChatRoomRepository chatRoomRepository,
            ChatRoomMemberRepository chatRoomMemberRepository,
            MemberRepository memberRepository,
            ChatMessageRepository chatMessageRepository
    ) {
        this.chatRoomRepository = chatRoomRepository;
        this.chatRoomMemberRepository = chatRoomMemberRepository;
        this.memberRepository = memberRepository;
        this.chatMessageRepository = chatMessageRepository;
    }

    // =====================================================
    // 3. 채팅방 생성 또는 기존 채팅방 조회
    // =====================================================

    public ChatRoom createOrGetRoom(
            Long currentMemberId,
            Long targetMemberId
    ) {

        // 필수 회원 ID가 누락되거나 올바르지 않은 경우
        if (currentMemberId == null
                || targetMemberId == null
                || currentMemberId <= 0
                || targetMemberId <= 0) {

            throw new BusinessException(
                    ErrorCode.INVALID_INPUT
            );
        }

        // 자기 자신과의 채팅방 생성 방지
        if (currentMemberId.equals(targetMemberId)) {

            throw new BusinessException(
                    ErrorCode.CHAT_SELF_NOT_ALLOWED
            );
        }

        // 현재 로그인한 회원 조회
        Member currentMember = memberRepository
                .findById(currentMemberId)
                .orElseThrow(() -> new BusinessException(
                        ErrorCode.MEMBER_NOT_FOUND
                ));

        // 상대 회원 조회
        Member targetMember = memberRepository
                .findById(targetMemberId)
                .orElseThrow(() -> new BusinessException(
                        ErrorCode.MEMBER_NOT_FOUND
                ));

        // 회원 ID 순서를 일정하게 유지하여
        // 동일한 두 회원 사이의 중복 채팅방 생성을 방지한다.
        Long lowId = Math.min(
                currentMemberId,
                targetMemberId
        );

        Long highId = Math.max(
                currentMemberId,
                targetMemberId
        );

        // 기존 채팅방이 존재하면 반환하고,
        // 존재하지 않으면 새로운 채팅방을 생성한다.
        return chatRoomRepository
                .findByMemberLow_IdAndMemberHigh_Id(
                        lowId,
                        highId
                )
                .orElseGet(() -> {

                    // 새로운 채팅방 생성
                    ChatRoom room = chatRoomRepository.save(
                            new ChatRoom(
                                    currentMember,
                                    targetMember
                            )
                    );

                    // 현재 회원을 채팅방 참여자로 등록
                    chatRoomMemberRepository.save(
                            new ChatRoomMember(
                                    room,
                                    currentMember
                            )
                    );

                    // 상대 회원을 채팅방 참여자로 등록
                    chatRoomMemberRepository.save(
                            new ChatRoomMember(
                                    room,
                                    targetMember
                            )
                    );

                    return room;
                });
    }

    // =====================================================
    // 4. 내가 참여 중인 채팅방 목록 조회
    // =====================================================

    public List<ChatRoomSummary> getMyRooms(Long memberId) {

        // 회원 ID 유효성 검증
        if (memberId == null || memberId <= 0) {

            throw new BusinessException(
                    ErrorCode.INVALID_INPUT
            );
        }

        // 실제 존재하는 회원인지 확인
        if (!memberRepository.existsById(memberId)) {

            throw new BusinessException(
                    ErrorCode.MEMBER_NOT_FOUND
            );
        }

        // 회원이 참여 중인 채팅방 목록 조회
        return chatRoomMemberRepository
                .findByMember_Id(memberId)
                .stream()
                .map(roomMember -> {

                    ChatRoom room = roomMember.getChatRoom();

                    // 로그인한 회원이 아닌 상대 회원 조회
                    Member partner;

                    if (room.getMemberLow()
                            .getId()
                            .equals(memberId)) {

                        partner = room.getMemberHigh();

                    } else {

                        partner = room.getMemberLow();
                    }

                    // 채팅방 정보를 응답 DTO로 변환
                    return new ChatRoomSummary(
                            room.getId(),
                            partner.getId(),
                            partner.getNickname(),
                            room.getCreatedAt(),
                            room.getLastMessageAt()
                    );
                })
                .toList();
    }

    // =====================================================
    // 5. 채팅방 참여 권한 검증
    // =====================================================

    public ChatRoomMember validateRoomMember(
            Long roomId,
            Long memberId
    ) {

        // 필수 입력값 검증
        if (roomId == null
                || memberId == null
                || roomId <= 0
                || memberId <= 0) {

            throw new BusinessException(
                    ErrorCode.INVALID_INPUT
            );
        }

        // 채팅방이 실제로 존재하는지 확인
        // 존재하지 않으면 HTTP 404에 해당하는 예외 발생
        if (!chatRoomRepository.existsById(roomId)) {

            throw new BusinessException(
                    ErrorCode.CHAT_ROOM_NOT_FOUND
            );
        }

        // 해당 회원이 채팅방 참여자인지 확인
        // 참여자가 아니면 HTTP 403에 해당하는 예외 발생
        return chatRoomMemberRepository
                .findByChatRoom_IdAndMember_Id(
                        roomId,
                        memberId
                )
                .orElseThrow(() -> new BusinessException(
                        ErrorCode.CHAT_ROOM_ACCESS_DENIED
                ));
    }

    // =====================================================
    // 6. 텍스트 메시지 전송
    // =====================================================

    public ChatMessageResponse sendMessage(
            Long roomId,
            Long senderId,
            String content
    ) {

        // 텍스트 메시지 저장
        // 이미지 URL은 사용하지 않으므로 null 전달
        return saveMessage(
                roomId,
                senderId,
                content,
                MessageType.TEXT,
                null
        );
    }

    // =====================================================
    // 7. 이미지 메시지 전송
    // =====================================================

    public ChatMessageResponse sendImageMessage(
            Long roomId,
            Long senderId,
            String imageUrl,
            String caption
    ) {

        // 이미지 메시지도 일반 메시지와 동일한
        // 권한 검증 및 저장 절차를 사용한다.
        return saveMessage(
                roomId,
                senderId,
                caption,
                MessageType.IMAGE,
                imageUrl
        );
    }

    // =====================================================
    // 8. 메시지 공통 저장 처리
    // =====================================================

    private ChatMessageResponse saveMessage(
            Long roomId,
            Long senderId,
            String content,
            MessageType messageType,
            String imageUrl
    ) {

        // 발신자가 채팅방 참여자인지 확인
        validateRoomMember(
                roomId,
                senderId
        );

        // 메시지 내용 및 이미지 경로 검증
        validateMessageContent(
                content,
                messageType,
                imageUrl
        );

        // 메시지를 저장할 채팅방 조회
        ChatRoom room = chatRoomRepository
                .findById(roomId)
                .orElseThrow(() -> new BusinessException(
                        ErrorCode.CHAT_ROOM_NOT_FOUND
                ));

        // 메시지를 전송하는 회원 조회
        Member sender = memberRepository
                .findById(senderId)
                .orElseThrow(() -> new BusinessException(
                        ErrorCode.MEMBER_NOT_FOUND
                ));

        // 채팅 메시지 엔티티 생성
        ChatMessage message = new ChatMessage(
                room,
                sender,
                content,
                messageType,
                imageUrl
        );

        // 메시지를 데이터베이스에 저장
        ChatMessage savedMessage =
                chatMessageRepository.save(message);

        // 채팅방의 마지막 메시지 시간 갱신
        // JPA 변경 감지(Dirty Checking)를 통해 반영된다.
        room.updateLastMessageAt(
                savedMessage.getCreatedAt()
        );

        // 저장된 메시지를 응답 DTO로 변환
        return toResponse(savedMessage);
    }

    // =====================================================
    // 9. 메시지 내용 유효성 검사
    // =====================================================

    private void validateMessageContent(
            String content,
            MessageType messageType,
            String imageUrl
    ) {

        // 메시지 종류가 누락된 경우
        if (messageType == null) {

            throw new BusinessException(
                    ErrorCode.INVALID_CHAT_MESSAGE
            );
        }

        // 텍스트 메시지는 반드시 내용이 존재해야 한다.
        if (messageType == MessageType.TEXT
                && (content == null || content.isBlank())) {

            throw new BusinessException(
                    ErrorCode.INVALID_CHAT_MESSAGE
            );
        }

        // 텍스트 메시지와 이미지 설명 모두
        // 최대 2000자까지만 허용한다.
        if (content != null
                && content.length() > MAX_MESSAGE_LENGTH) {

            throw new BusinessException(
                    ErrorCode.INVALID_CHAT_MESSAGE
            );
        }

        // 이미지 메시지는 이미지 URL이 반드시 필요하다.
        if (messageType == MessageType.IMAGE
                && (imageUrl == null || imageUrl.isBlank())) {

            throw new BusinessException(
                    ErrorCode.INVALID_CHAT_IMAGE
            );
        }

        // DB 컬럼의 최대 길이를 초과하는 URL 차단
        if (imageUrl != null
                && imageUrl.length() > MAX_IMAGE_URL_LENGTH) {

            throw new BusinessException(
                    ErrorCode.INVALID_CHAT_IMAGE
            );
        }
    }

    // =====================================================
    // 10. 채팅 기록 조회
    // =====================================================

    public Page<ChatMessageResponse> getMessages(
            Long roomId,
            Long memberId,
            int page,
            int size
    ) {

        // 채팅방 참여 권한 확인
        validateRoomMember(
                roomId,
                memberId
        );

        // 페이지 번호는 0 이상이어야 한다.
        if (page < 0) {

            throw new BusinessException(
                    ErrorCode.INVALID_PAGE
            );
        }

        // 페이지 크기는 1~100 사이만 허용한다.
        if (size < 1 || size > MAX_PAGE_SIZE) {

            throw new BusinessException(
                    ErrorCode.INVALID_PAGE
            );
        }

        // 메시지 ID를 기준으로 최신순 정렬
        Pageable pageable = PageRequest.of(
                page,
                size,
                Sort.by(
                        Sort.Direction.DESC,
                        "id"
                )
        );

        // 채팅 기록 조회 후 응답 DTO로 변환
        return chatMessageRepository
                .findByChatRoom_IdOrderByIdDesc(
                        roomId,
                        pageable
                )
                .map(this::toResponse);
    }

    // =====================================================
    // 11. 채팅 이미지 접근 권한 검증 (신규)
    // =====================================================

    /**
     * 요청한 이미지가 해당 채팅방에 속하는지 검증한다.
     *
     * 1. 채팅방 존재 여부 확인
     * 2. 회원의 채팅방 참여 여부 확인
     * 3. 이미지 파일명 형식 검증
     * 4. 이미지 메시지의 소속 관계 검증
     *
     * 다른 채팅방의 이미지에 접근하는 것을 방지한다.
     */
    public void validateRoomImage(
            Long roomId,
            Long memberId,
            String filename
    ) {

        // 채팅방 참여 권한 검증
        validateRoomMember(
                roomId,
                memberId
        );

        // UUID 기반 파일명 및 허용 확장자 검증
        if (filename == null
                || !filename.matches(IMAGE_FILENAME_PATTERN)) {

            throw new BusinessException(
                    ErrorCode.INVALID_CHAT_IMAGE
            );
        }

        // DB에 저장된 이미지 URL 형식으로 변환
        String imageUrl =
                CHAT_IMAGE_PREFIX + filename;

        // 요청한 채팅방에 해당 이미지가 등록되어 있는지 확인
        boolean exists = chatMessageRepository
                .existsByChatRoom_IdAndMessageTypeAndImageUrl(
                        roomId,
                        MessageType.IMAGE,
                        imageUrl
                );

        // 다른 채팅방의 이미지이거나
        // 등록되지 않은 이미지인 경우 접근 차단
        if (!exists) {

            throw new BusinessException(
                    ErrorCode.CHAT_IMAGE_NOT_FOUND
            );
        }
    }

    // =====================================================
    // 12. 메시지 응답 DTO 변환
    // =====================================================

    private ChatMessageResponse toResponse(
            ChatMessage message
    ) {

        return new ChatMessageResponse(
                message.getId(),
                message.getChatRoom().getId(),
                message.getSender().getId(),
                message.getSender().getNickname(),
                message.getContent(),
                message.getMessageType(),
                message.getImageUrl(),
                message.getCreatedAt()
        );
    }

    // =====================================================
    // 13. 채팅방 목록 응답 DTO
    // =====================================================

    public record ChatRoomSummary(
            Long roomId,
            Long partnerMemberId,
            String partnerNickname,
            LocalDateTime createdAt,
            LocalDateTime lastMessageAt
    ) {}

    // =====================================================
    // 14. 채팅 메시지 응답 DTO
    // =====================================================

    public record ChatMessageResponse(
            Long messageId,
            Long roomId,
            Long senderId,
            String senderNickname,
            String content,
            MessageType messageType,
            String imageUrl,
            LocalDateTime createdAt
    ) {}
}