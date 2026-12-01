package com.example.devboard.service;

import com.example.devboard.exception.BusinessException;
import com.example.devboard.exception.ErrorCode;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;

@Service
public class ChatImageService {

    // =====================================================
    // 1. 로그 및 이미지 관련 공통 설정
    // =====================================================

    private static final Logger log =
            LoggerFactory.getLogger(ChatImageService.class);

    // 서버에서 허용하는 이미지 확장자
    private static final Set<String> ALLOWED_EXTENSIONS =
            Set.of("jpg", "jpeg", "png", "webp");

    // DB에 저장되는 이미지 URL 접두사
    private static final String CHAT_IMAGE_PREFIX =
            "/uploads/chat/";

    // UUID 기반 이미지 파일명 검증 패턴
    // UUID의 8-4-4-4-12 구조와 허용 확장자를 검사한다.
    private static final Pattern IMAGE_FILENAME_PATTERN =
            Pattern.compile(
                    "[a-fA-F0-9]{8}-"
                            + "[a-fA-F0-9]{4}-"
                            + "[a-fA-F0-9]{4}-"
                            + "[a-fA-F0-9]{4}-"
                            + "[a-fA-F0-9]{12}"
                            + "\\.(jpg|jpeg|png|webp)"
            );

    // 이미지 저장 디렉터리
    private final Path uploadDirectory;

    // 이미지 최대 업로드 크기
    private final long maxSize;

    // =====================================================
    // 2. 생성자 및 설정값 주입
    // =====================================================

    public ChatImageService(
            @Value("${chat.image.upload-dir:./uploads/chat}")
            String uploadDir,

            @Value("${chat.image.max-size:5242880}")
            long maxSize
    ) {

        // 상대 경로를 절대 경로로 변환하고 정규화한다.
        this.uploadDirectory = Paths.get(uploadDir)
                .toAbsolutePath()
                .normalize();

        this.maxSize = maxSize;
    }

    // =====================================================
    // 3. 이미지 업로드
    // =====================================================

    /**
     * 이미지 파일을 검증하고 서버에 저장한다.
     *
     * @param file 업로드할 이미지 파일
     * @return DB에 저장할 이미지 URL
     */
    public String upload(MultipartFile file) {

        // 파일 존재 여부 및 크기 검증
        validateFile(file);

        // 원본 파일의 확장자 추출
        String extension = extractExtension(
                file.getOriginalFilename()
        );

        // 파일 시그니처를 이용하여 이미지 형식 확인
        String detectedType = detectImageType(file);

        // 확장자와 파일 시그니처가 일치하지 않으면 차단
        if (!isMatchingType(extension, detectedType)) {

            throw new BusinessException(
                    ErrorCode.INVALID_CHAT_IMAGE
            );
        }

        // 원본 파일명 대신 UUID 기반 파일명 생성
        String storedFilename =
                UUID.randomUUID() + "." + extension;

        // 안전한 최종 저장 경로 생성
        Path destination = resolveImagePath(storedFilename);

        // 임시 파일 경로
        Path temporaryFile = null;

        try {

            // 이미지 저장 디렉터리가 없으면 생성
            Files.createDirectories(uploadDirectory);

            // 업로드 디렉터리 자체가 심볼릭 링크이면 차단
            if (Files.isSymbolicLink(uploadDirectory)) {

                throw new IOException(
                        "이미지 저장 디렉터리가 심볼릭 링크입니다."
                );
            }

            // 최종 파일에 바로 저장하지 않고 임시 파일에 먼저 저장
            temporaryFile = Files.createTempFile(
                    uploadDirectory,
                    "chat-upload-",
                    ".tmp"
            );

            // 이미지 데이터를 임시 파일에 저장
            try (InputStream inputStream = file.getInputStream()) {

                Files.copy(
                        inputStream,
                        temporaryFile,
                        StandardCopyOption.REPLACE_EXISTING
                );
            }

            // 실제 저장된 파일의 크기도 확인한다.
            long storedSize = Files.size(temporaryFile);

            if (storedSize == 0 || storedSize > maxSize) {

                throw new BusinessException(
                        ErrorCode.INVALID_CHAT_IMAGE
                );
            }

            // 저장이 정상적으로 완료되면 최종 경로로 이동한다.
            // 기존 파일을 덮어쓰지 않는다.
            Files.move(
                    temporaryFile,
                    destination
            );

            // DB에 저장할 이미지 URL 반환
            return CHAT_IMAGE_PREFIX + storedFilename;

        } catch (IOException e) {

            // 실제 서버 오류는 로그에 기록한다.
            log.error(
                    "채팅 이미지 저장에 실패했습니다. filename={}",
                    storedFilename,
                    e
            );

            // 파일 시스템 장애는 HTTP 500으로 처리
            throw new BusinessException(
                    ErrorCode.INTERNAL_SERVER_ERROR
            );

        } finally {

            // 저장 실패 또는 예외 발생 시 남은 임시 파일 정리
            // 정상적으로 이동되었다면 임시 파일은 존재하지 않는다.
            deleteTemporaryFile(temporaryFile);
        }
    }

    // =====================================================
    // 4. 업로드 파일 유효성 검증
    // =====================================================

    private void validateFile(MultipartFile file) {

        // 파일이 없거나 비어 있는 경우 차단
        if (file == null || file.isEmpty()) {

            throw new BusinessException(
                    ErrorCode.INVALID_CHAT_IMAGE
            );
        }

        // 설정된 최대 업로드 크기를 초과하면 차단
        if (file.getSize() > maxSize) {

            throw new BusinessException(
                    ErrorCode.INVALID_CHAT_IMAGE
            );
        }
    }

    // =====================================================
    // 5. 이미지 확장자 추출 및 검증
    // =====================================================

    private String extractExtension(String filename) {

        // 파일명이 없거나 확장자가 없는 경우 차단
        if (filename == null || !filename.contains(".")) {

            throw new BusinessException(
                    ErrorCode.INVALID_CHAT_IMAGE
            );
        }

        // 마지막 점(.) 이후의 문자열을 확장자로 사용
        // Locale.ROOT를 사용하여 실행 환경에 따른 차이를 방지
        String extension = filename
                .substring(filename.lastIndexOf('.') + 1)
                .toLowerCase(Locale.ROOT);

        // 허용하지 않는 확장자 차단
        if (!ALLOWED_EXTENSIONS.contains(extension)) {

            throw new BusinessException(
                    ErrorCode.INVALID_CHAT_IMAGE
            );
        }

        return extension;
    }

    // =====================================================
    // 6. 이미지 파일 시그니처 검증
    // =====================================================

    private String detectImageType(MultipartFile file) {

        try (InputStream inputStream = file.getInputStream()) {

            // 이미지 파일의 처음 12바이트를 읽는다.
            byte[] header = inputStream.readNBytes(12);

            // JPEG 시그니처: FF D8 FF
            if (header.length >= 3
                    && (header[0] & 0xFF) == 0xFF
                    && (header[1] & 0xFF) == 0xD8
                    && (header[2] & 0xFF) == 0xFF) {

                return "jpeg";
            }

            // PNG 시그니처
            if (header.length >= 8
                    && (header[0] & 0xFF) == 0x89
                    && header[1] == 0x50
                    && header[2] == 0x4E
                    && header[3] == 0x47
                    && header[4] == 0x0D
                    && header[5] == 0x0A
                    && header[6] == 0x1A
                    && header[7] == 0x0A) {

                return "png";
            }

            // WEBP 시그니처: RIFF....WEBP
            if (header.length >= 12
                    && header[0] == 0x52
                    && header[1] == 0x49
                    && header[2] == 0x46
                    && header[3] == 0x46
                    && header[8] == 0x57
                    && header[9] == 0x45
                    && header[10] == 0x42
                    && header[11] == 0x50) {

                return "webp";
            }

            // 지원하지 않는 파일 형식
            return "unknown";

        } catch (IOException e) {

            log.error(
                    "업로드 이미지의 시그니처를 읽을 수 없습니다.",
                    e
            );

            throw new BusinessException(
                    ErrorCode.INTERNAL_SERVER_ERROR
            );
        }
    }

    // =====================================================
    // 7. 확장자와 파일 시그니처 일치 여부 검증
    // =====================================================

    private boolean isMatchingType(
            String extension,
            String detectedType
    ) {

        return switch (extension) {

            case "jpg", "jpeg" ->
                    detectedType.equals("jpeg");

            case "png" ->
                    detectedType.equals("png");

            case "webp" ->
                    detectedType.equals("webp");

            default -> false;
        };
    }

    // =====================================================
    // 8. 이미지 파일명 및 경로 검증
    // =====================================================

    private Path resolveImagePath(String filename) {

        // UUID 기반 파일명과 허용 확장자를 검사한다.
        if (filename == null
                || !IMAGE_FILENAME_PATTERN
                .matcher(filename)
                .matches()) {

            throw new BusinessException(
                    ErrorCode.INVALID_CHAT_IMAGE
            );
        }

        // 정규화된 이미지 경로 생성
        Path imagePath = uploadDirectory
                .resolve(filename)
                .normalize();

        // 업로드 디렉터리 외부 접근 차단
        if (!imagePath.startsWith(uploadDirectory)) {

            throw new BusinessException(
                    ErrorCode.INVALID_CHAT_IMAGE
            );
        }

        return imagePath;
    }

    // =====================================================
    // 9. 저장된 이미지 조회
    // =====================================================

    /**
     * 저장된 이미지의 바이너리 데이터를 반환한다.
     *
     * 채팅방 참여 권한 및 이미지 소속 관계 검증은
     * ChatService에서 먼저 수행해야 한다.
     */
    public byte[] readImage(String filename) {

        // 안전한 파일 경로 생성
        Path imagePath = resolveImagePath(filename);

        try {

            // 업로드 디렉터리의 심볼릭 링크 접근 차단
            if (Files.isSymbolicLink(uploadDirectory)) {

                throw new IOException(
                        "이미지 저장 디렉터리가 심볼릭 링크입니다."
                );
            }

            // 파일 존재 여부 확인
            if (Files.notExists(
                    imagePath,
                    LinkOption.NOFOLLOW_LINKS
            )) {

                throw new BusinessException(
                        ErrorCode.CHAT_IMAGE_NOT_FOUND
                );
            }

            // 심볼릭 링크 또는 일반 파일이 아닌 경로 차단
            if (!Files.isRegularFile(
                    imagePath,
                    LinkOption.NOFOLLOW_LINKS
            )) {

                throw new BusinessException(
                        ErrorCode.CHAT_IMAGE_NOT_FOUND
                );
            }

            // 심볼릭 링크를 따라가지 않고 파일을 읽는다.
            try (InputStream inputStream = Files.newInputStream(
                    imagePath,
                    LinkOption.NOFOLLOW_LINKS
            )) {

                return inputStream.readAllBytes();
            }

        } catch (NoSuchFileException e) {

            // 파일 조회 도중 삭제된 경우에도 404 반환
            throw new BusinessException(
                    ErrorCode.CHAT_IMAGE_NOT_FOUND
            );

        } catch (IOException e) {

            log.error(
                    "채팅 이미지 조회에 실패했습니다. filename={}",
                    filename,
                    e
            );

            throw new BusinessException(
                    ErrorCode.INTERNAL_SERVER_ERROR
            );
        }
    }

    // =====================================================
    // 10. 이미지 Content-Type 반환
    // =====================================================

    public String getImageContentType(String filename) {

        // 확장자 추출 및 허용 여부 확인
        String extension = extractExtension(filename);

        // 이미지 형식에 맞는 Content-Type 반환
        return switch (extension) {

            case "jpg", "jpeg" -> "image/jpeg";

            case "png" -> "image/png";

            case "webp" -> "image/webp";

            default -> throw new BusinessException(
                    ErrorCode.INVALID_CHAT_IMAGE
            );
        };
    }

    // =====================================================
    // 11. 저장된 이미지 삭제 (신규)
    // =====================================================

    /**
     * DB에 저장되는 이미지 URL을 전달받아 파일을 삭제한다.
     *
     * 이미지 업로드 후 DB 저장에 실패했을 때
     * 불필요하게 남은 이미지 파일을 정리하기 위해 사용한다.
     *
     * @param imageUrl /uploads/chat/{filename}
     */
    public void delete(String imageUrl) {

        // 이미지 URL 접두사 검증
        if (imageUrl == null
                || !imageUrl.startsWith(CHAT_IMAGE_PREFIX)) {

            throw new BusinessException(
                    ErrorCode.INVALID_CHAT_IMAGE
            );
        }

        // URL에서 실제 파일명 추출
        String filename = imageUrl.substring(
                CHAT_IMAGE_PREFIX.length()
        );

        // 파일명 및 저장 경로 검증
        Path imagePath = resolveImagePath(filename);

        try {

            // 업로드 디렉터리의 심볼릭 링크 접근 차단
            if (Files.isSymbolicLink(uploadDirectory)) {

                throw new IOException(
                        "이미지 저장 디렉터리가 심볼릭 링크입니다."
                );
            }

            // 파일이 이미 존재하지 않으면 정상 종료
            if (Files.notExists(
                    imagePath,
                    LinkOption.NOFOLLOW_LINKS
            )) {

                return;
            }

            // 디렉터리 및 심볼릭 링크 삭제 방지
            if (!Files.isRegularFile(
                    imagePath,
                    LinkOption.NOFOLLOW_LINKS
            )) {

                throw new BusinessException(
                        ErrorCode.INVALID_CHAT_IMAGE
                );
            }

            // 이미지 파일 삭제
            boolean deleted = Files.deleteIfExists(imagePath);

            if (deleted) {

                log.debug(
                        "채팅 이미지 삭제 완료. filename={}",
                        filename
                );
            }

        } catch (IOException e) {

            log.error(
                    "채팅 이미지 삭제에 실패했습니다. filename={}",
                    filename,
                    e
            );

            throw new BusinessException(
                    ErrorCode.INTERNAL_SERVER_ERROR
            );
        }
    }

    // =====================================================
    // 12. 임시 파일 정리 (신규)
    // =====================================================

    private void deleteTemporaryFile(Path temporaryFile) {

        // 임시 파일이 생성되지 않았다면 종료
        if (temporaryFile == null) {

            return;
        }

        try {

            // 임시 파일이 존재하는 경우에만 삭제
            Files.deleteIfExists(temporaryFile);

        } catch (IOException e) {

            // 정리 실패로 기존 예외가 덮어쓰이지 않도록
            // 별도의 예외를 발생시키지 않고 로그만 기록한다.
            log.warn(
                    "채팅 이미지 임시 파일 정리에 실패했습니다. path={}",
                    temporaryFile,
                    e
            );
        }
    }
}