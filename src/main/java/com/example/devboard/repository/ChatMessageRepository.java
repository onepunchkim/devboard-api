package com.example.devboard.repository;

import com.example.devboard.entity.ChatMessage;
import com.example.devboard.entity.ChatMessage.MessageType;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface ChatMessageRepository
        extends JpaRepository<ChatMessage, Long> {

    // =====================================================
    // 1. 채팅 메시지 목록 조회
    // =====================================================

    // 특정 채팅방의 메시지를 최신순으로 조회한다.
    // 메시지 ID를 기준으로 내림차순 정렬하며 페이징을 지원한다.
    Page<ChatMessage> findByChatRoom_IdOrderByIdDesc(
            Long roomId,
            Pageable pageable
    );

    // =====================================================
    // 2. 특정 채팅 메시지 조회
    // =====================================================

    // 메시지 ID와 채팅방 ID가 모두 일치하는 메시지를 조회한다.
    // 다른 채팅방의 메시지를 조회하지 못하도록 제한한다.
    Optional<ChatMessage> findByIdAndChatRoom_Id(
            Long messageId,
            Long roomId
    );

    // =====================================================
    // 3. 채팅 이미지 소속 관계 검증 (신규 추가)
    // =====================================================

    // 해당 이미지가 요청한 채팅방에 등록되어 있는지 확인한다.
    //
    // 검증 조건:
    // 1. 채팅방 ID가 일치해야 한다.
    // 2. 메시지 종류가 IMAGE여야 한다.
    // 3. 저장된 이미지 URL이 일치해야 한다.
    //
    // 세 조건을 모두 만족하는 메시지가 존재하면 true를 반환한다.
    // 다른 채팅방의 이미지에 접근하는 것을 방지하기 위해 사용한다.
    boolean existsByChatRoom_IdAndMessageTypeAndImageUrl(
            Long roomId,
            MessageType messageType,
            String imageUrl
    );
}