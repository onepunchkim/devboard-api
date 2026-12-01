package com.example.devboard.service;

import com.example.devboard.exception.BusinessException;
import com.example.devboard.exception.ErrorCode;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class ChatImageServiceTest {

    @TempDir
    Path tempDir;

    private ChatImageService chatImageService;

    // 테스트용 실제 이미지 파일 시그니처
    private static final byte[] JPEG_HEADER = {
            (byte) 0xFF, (byte) 0xD8, (byte) 0xFF
    };

    private static final byte[] PNG_HEADER = {
            (byte) 0x89, 0x50, 0x4E, 0x47,
            0x0D, 0x0A, 0x1A, 0x0A
    };

    private static final byte[] WEBP_HEADER = {
            0x52, 0x49, 0x46, 0x46,
            0x00, 0x00, 0x00, 0x00,
            0x57, 0x45, 0x42, 0x50
    };

    @BeforeEach
    void setUp() {
        // 각 테스트마다 별도의 임시 업로드 디렉터리 사용
        chatImageService = new ChatImageService(
                tempDir.toString(),
                1024
        );
    }

    // 테스트용 MultipartFile 생성
    private MockMultipartFile createFile(
            String filename,
            byte[] content
    ) {
        return new MockMultipartFile(
                "file",
                filename,
                "application/octet-stream",
                content
        );
    }

    // ==============================
    // upload() 정상 테스트
    // ==============================

    @Test
    void uploadJpegSuccessfully() {
        MockMultipartFile file =
                createFile("test.jpg", JPEG_HEADER);

        String imageUrl = chatImageService.upload(file);

        assertTrue(imageUrl.startsWith("/uploads/chat/"));
        assertTrue(imageUrl.endsWith(".jpg"));

        String savedFilename =
                imageUrl.substring(imageUrl.lastIndexOf('/') + 1);

        assertTrue(Files.exists(tempDir.resolve(savedFilename)));
    }

    @Test
    void uploadJpegExtensionSuccessfully() {
        MockMultipartFile file =
                createFile("test.jpeg", JPEG_HEADER);

        String imageUrl = chatImageService.upload(file);

        assertTrue(imageUrl.endsWith(".jpeg"));
    }

    @Test
    void uploadPngSuccessfully() {
        MockMultipartFile file =
                createFile("test.png", PNG_HEADER);

        String imageUrl = chatImageService.upload(file);

        assertTrue(imageUrl.endsWith(".png"));
    }

    @Test
    void uploadWebpSuccessfully() {
        MockMultipartFile file =
                createFile("test.webp", WEBP_HEADER);

        String imageUrl = chatImageService.upload(file);

        assertTrue(imageUrl.endsWith(".webp"));
    }

    // ==============================
    // upload() 예외 테스트
    // ==============================

    @Test
    void uploadRejectsNullFile() {
        assertError(ErrorCode.INVALID_CHAT_IMAGE,
                () -> chatImageService.upload(null)
        );
    }

    @Test
    void uploadRejectsEmptyFile() {
        MockMultipartFile file =
                createFile("empty.jpg", new byte[0]);

        assertError(ErrorCode.INVALID_CHAT_IMAGE,
                () -> chatImageService.upload(file)
        );
    }

    @Test
    void uploadRejectsFileExceedingMaxSize() {
        byte[] largeContent = new byte[1025];

        MockMultipartFile file =
                createFile("large.jpg", largeContent);

        assertError(ErrorCode.INVALID_CHAT_IMAGE,
                () -> chatImageService.upload(file)
        );
    }

    @Test
    void uploadRejectsMissingFilename() {
        MockMultipartFile file =
                createFile(null, JPEG_HEADER);

        assertError(ErrorCode.INVALID_CHAT_IMAGE,
                () -> chatImageService.upload(file)
        );
    }

    @Test
    void uploadRejectsFilenameWithoutExtension() {
        MockMultipartFile file =
                createFile("test", JPEG_HEADER);

        assertError(ErrorCode.INVALID_CHAT_IMAGE,
                () -> chatImageService.upload(file)
        );
    }

    @Test
    void uploadRejectsUnsupportedExtension() {
        MockMultipartFile file =
                createFile("test.gif", JPEG_HEADER);

        assertError(ErrorCode.INVALID_CHAT_IMAGE,
                () -> chatImageService.upload(file)
        );
    }

    @Test
    void uploadRejectsMismatchedImageType() {
        // PNG 시그니처인데 확장자는 JPG
        MockMultipartFile file =
                createFile("test.jpg", PNG_HEADER);

        assertError(ErrorCode.INVALID_CHAT_IMAGE,
                () -> chatImageService.upload(file)
        );
    }

    @Test
    void uploadRejectsUnknownImageType() {
        MockMultipartFile file =
                createFile("test.jpg", new byte[]{
                        0x01, 0x02, 0x03, 0x04
                });

        assertError(ErrorCode.INVALID_CHAT_IMAGE,
                () -> chatImageService.upload(file)
        );
    }

    @Test
    void uploadRejectsUnsupportedExtensionWithValidHeader() {
        MockMultipartFile file =
                createFile("test.gif", PNG_HEADER);

        assertError(ErrorCode.INVALID_CHAT_IMAGE,
                () -> chatImageService.upload(file)
        );
    }

    // ==============================
    // detectImageType() 간접 검증
    // ==============================

    @Test
    void uploadRejectsFileWithShortUnknownHeader() {
        MockMultipartFile file =
                createFile("test.png", new byte[]{0x01, 0x02});

        assertError(ErrorCode.INVALID_CHAT_IMAGE,
                () -> chatImageService.upload(file)
        );
    }

    // ==============================
    // readImage() 테스트
    // ==============================

    @Test
    void readImageSuccessfully() throws IOException {
        String filename = UUID.randomUUID() + ".jpg";

        // 임시 업로드 디렉터리에 이미지 파일 생성
        Files.write(
                tempDir.resolve(filename),
                JPEG_HEADER
        );

        byte[] result = chatImageService.readImage(filename);

        assertArrayEquals(JPEG_HEADER, result);
    }

    @Test
    void readImageRejectsNullFilename() {
        assertError(ErrorCode.INVALID_CHAT_IMAGE,
                () -> chatImageService.readImage(null)
        );
    }

    @Test
    void readImageRejectsInvalidFilename() {
        assertError(ErrorCode.INVALID_CHAT_IMAGE,
                () -> chatImageService.readImage("../test.jpg")
        );
    }

    @Test
    void readImageRejectsUnsupportedExtension() {
        String filename = UUID.randomUUID() + ".gif";

        assertError(ErrorCode.INVALID_CHAT_IMAGE,
                () -> chatImageService.readImage(filename)
        );
    }

    @Test
    void readImageRejectsMissingFile() {
        String filename = UUID.randomUUID() + ".jpg";

        assertError(ErrorCode.CHAT_IMAGE_NOT_FOUND,
                () -> chatImageService.readImage(filename)
        );
    }

    // ==============================
    // getImageContentType() 테스트
    // ==============================

    @Test
    void getImageContentTypeForJpg() {
        assertEquals(
                "image/jpeg",
                chatImageService.getImageContentType("test.jpg")
        );
    }

    @Test
    void getImageContentTypeForJpeg() {
        assertEquals(
                "image/jpeg",
                chatImageService.getImageContentType("test.jpeg")
        );
    }

    @Test
    void getImageContentTypeForPng() {
        assertEquals(
                "image/png",
                chatImageService.getImageContentType("test.png")
        );
    }

    @Test
    void getImageContentTypeForWebp() {
        assertEquals(
                "image/webp",
                chatImageService.getImageContentType("test.webp")
        );
    }

    @Test
    void getImageContentTypeRejectsUnsupportedExtension() {
        assertError(ErrorCode.INVALID_CHAT_IMAGE,
                () -> chatImageService.getImageContentType("test.gif")
        );
    }

    @Test
    void getImageContentTypeIgnoresUppercaseExtension() {
        assertEquals(
                "image/png",
                chatImageService.getImageContentType("test.PNG")
        );
    }

    // ==============================
    // 파일 읽기 실패 테스트
    // ==============================

    @Test
    void uploadWrapsInputStreamIOException() throws IOException {
        MultipartFile file = new MockMultipartFile(
                "file",
                "test.jpg",
                "image/jpeg",
                JPEG_HEADER
        ) {
            @Override
            public InputStream getInputStream() throws IOException {
                throw new IOException("파일 읽기 실패");
            }
        };

        BusinessException exception = assertThrows(
                BusinessException.class,
                () -> chatImageService.upload(file)
        );

        assertEquals(
                ErrorCode.INTERNAL_SERVER_ERROR,
                exception.getErrorCode()
        );
    }

    @Test
    void upload_shouldThrowExceptionWhenStorageDirectoryCannotBeCreated()
            throws IOException {

        // given: 업로드 디렉터리로 사용할 위치에 일반 파일 생성
        Path blockingFile = tempDir.resolve("blocked");
        Files.writeString(blockingFile, "일반 파일");

        // 일반 파일은 디렉터리로 사용할 수 없음
        ChatImageService service = new ChatImageService(
                blockingFile.toString(),
                1024
        );

        MockMultipartFile file = createFile(
                "test.jpg",
                JPEG_HEADER
        );

        // when: 이미지 저장 시도
        BusinessException exception = assertThrows(
                BusinessException.class,
                () -> service.upload(file)
        );

        // then: 서버 내부 오류 코드 확인
        assertEquals(
                ErrorCode.INTERNAL_SERVER_ERROR,
                exception.getErrorCode()
        );
        // 원본 IOException은 서비스 로그에 기록된다.
    }

    @Test
    void uploadRejectsCorruptedPngSignature() {

        // given: 정상 PNG 시그니처를 복사
        byte[] corruptedHeader = PNG_HEADER.clone();

        // PNG 시그니처의 마지막 바이트 변경
        corruptedHeader[7] = 0x01;

        MockMultipartFile file = createFile(
                "corrupted.png",
                corruptedHeader
        );

        // when & then: 손상된 PNG 시그니처 거부
        BusinessException exception = assertThrows(
                BusinessException.class,
                () -> chatImageService.upload(file)
        );

        assertEquals(
                ErrorCode.INVALID_CHAT_IMAGE,
                exception.getErrorCode()
        );
    }

    @Test
    void uploadRejectsCorruptedWebpSignature() {

        // given: WEBP 시그니처와 거의 같지만 마지막 바이트가 잘못된 파일
        byte[] corruptedHeader = WEBP_HEADER.clone();

        // 정상 WEBP 시그니처의 마지막 문자 P를 다른 값으로 변경
        corruptedHeader[11] = 0x00;

        MockMultipartFile file = createFile(
                "corrupted.webp",
                corruptedHeader
        );

        // when: 손상된 이미지 업로드 시도
        BusinessException exception = assertThrows(
                BusinessException.class,
                () -> chatImageService.upload(file)
        );

        // then: 실제 파일 형식과 확장자가 일치하지 않아 거부
        assertEquals(
                ErrorCode.INVALID_CHAT_IMAGE,
                exception.getErrorCode()
        );
    }


    // =====================================================
    // 추가 1. JPEG 시그니처의 각 바이트 손상 검증
    // =====================================================

    @Test
    void uploadRejectsCorruptedJpegSignatureBytes() {

        // JPEG의 첫 3바이트를 하나씩 변경하여 검증
        for (int i = 0; i < JPEG_HEADER.length; i++) {

            byte[] corruptedHeader = JPEG_HEADER.clone();

            // 정상 시그니처와 다른 값으로 변경
            corruptedHeader[i] = 0x00;

            MockMultipartFile file = createFile(
                    "corrupted.jpg",
                    corruptedHeader
            );

            // 잘못된 JPEG 시그니처는 업로드 거부
            BusinessException exception =
                    assertThrows(BusinessException.class,
                            () -> chatImageService.upload(file)
                    );

            assertEquals(
                    ErrorCode.INVALID_CHAT_IMAGE,
                    exception.getErrorCode()
            );
        }
    }

    // =====================================================
    // 추가 2. PNG 시그니처의 각 바이트 손상 검증
    // =====================================================

    @Test
    void uploadRejectsEveryCorruptedPngSignatureByte() {

        // PNG 시그니처 8바이트를 각각 검증
        for (int i = 0; i < PNG_HEADER.length; i++) {

            byte[] corruptedHeader = PNG_HEADER.clone();

            // 해당 위치의 바이트를 변경
            corruptedHeader[i] = 0x00;

            MockMultipartFile file = createFile(
                    "corrupted.png",
                    corruptedHeader
            );

            // 손상된 PNG 파일은 거부되어야 함
            assertError(ErrorCode.INVALID_CHAT_IMAGE,
                    () -> chatImageService.upload(file)
            );
        }
    }

    // =====================================================
    // 추가 3. WEBP 시그니처의 각 바이트 손상 검증
    // =====================================================

    @Test
    void uploadRejectsEveryCorruptedWebpSignatureByte() {

        // WEBP 형식 식별에 사용되는 바이트 위치
        int[] signaturePositions = {
                0, 1, 2, 3, 8, 9, 10, 11
        };

        for (int position : signaturePositions) {

            byte[] corruptedHeader = WEBP_HEADER.clone();

            // RIFF 또는 WEBP 식별 바이트 변경
            corruptedHeader[position] = 0x00;

            MockMultipartFile file = createFile(
                    "corrupted.webp",
                    corruptedHeader
            );

            // 잘못된 WEBP 시그니처는 거부
            assertError(ErrorCode.INVALID_CHAT_IMAGE,
                    () -> chatImageService.upload(file)
            );
        }
    }

    // =====================================================
    // 추가 4. 짧은 파일 헤더 검증
    // =====================================================

    @Test
    void uploadRejectsTruncatedImageHeaders() {

        // 빈 파일은 기존 테스트에서 검증했으므로
        // 여기서는 1바이트 이상인 불완전한 헤더를 검사
        for (int length = 1; length < 8; length++) {

            byte[] shortHeader =
                    java.util.Arrays.copyOf(PNG_HEADER, length);

            MockMultipartFile file = createFile(
                    "short.png",
                    shortHeader
            );

            assertError(ErrorCode.INVALID_CHAT_IMAGE,
                    () -> chatImageService.upload(file)
            );
        }
    }

    // =====================================================
    // 추가 5. 대문자 이미지 확장자 업로드 검증
    // =====================================================

    @Test
    void uploadAcceptsUppercaseExtension() {

        // given: 대문자 PNG 확장자
        MockMultipartFile file = createFile(
                "photo.PNG",
                PNG_HEADER
        );

        // when
        String imageUrl = chatImageService.upload(file);

        // then: 확장자가 소문자로 정규화되어 저장
        assertTrue(imageUrl.endsWith(".png"));

        String filename = imageUrl.substring(
                imageUrl.lastIndexOf('/') + 1
        );

        assertTrue(
                Files.isRegularFile(tempDir.resolve(filename))
        );
    }

    // =====================================================
    // 추가 6. 업로드 후 이미지 데이터 일치 검증
    // =====================================================

    @Test
    void uploadedImageShouldBeReadableWithSameContent() {

        // given
        MockMultipartFile file = createFile(
                "photo.png",
                PNG_HEADER
        );

        // when: 이미지 업로드
        String imageUrl = chatImageService.upload(file);

        String filename = imageUrl.substring(
                imageUrl.lastIndexOf('/') + 1
        );

        // 저장된 이미지 조회
        byte[] result = chatImageService.readImage(filename);

        // then: 업로드한 바이트와 조회한 바이트가 일치
        assertArrayEquals(PNG_HEADER, result);
    }


    // 공통 예외 검증: 예외 타입뿐 아니라 오류 코드까지 확인한다.
    private void assertError(ErrorCode code, org.junit.jupiter.api.function.Executable action) {
        BusinessException exception = assertThrows(BusinessException.class, action);
        assertEquals(code, exception.getErrorCode());
    }

    // 최대 허용 크기와 정확히 일치하는 파일은 저장할 수 있다.
    @Test
    void uploadAcceptsExactMaxSize() throws IOException {
        byte[] content = java.util.Arrays.copyOf(PNG_HEADER, 1024);
        String url = chatImageService.upload(createFile("limit.png", content));
        assertEquals(1024, Files.size(tempDir.resolve(url.substring(url.lastIndexOf('/') + 1))));
    }

    // 정상 저장 이후 임시 파일이 남지 않아야 한다.
    @Test
    void uploadLeavesOnlyFinalFile() throws IOException {
        chatImageService.upload(createFile("photo.png", PNG_HEADER));
        try (var files = Files.list(tempDir)) {
            assertEquals(1, files.count());
        }
    }

    // 첫 번째 스트림(시그니처 검사)은 성공하고 두 번째 스트림(저장)은 실패한다.
    @Test
    void uploadCleansTemporaryFileWhenCopyFails() throws IOException {
        MultipartFile file = new MockMultipartFile("file", "photo.png", "image/png", PNG_HEADER) {
            private int calls;

            @Override
            public InputStream getInputStream() throws IOException {
                if (++calls == 1) {
                    return new ByteArrayInputStream(PNG_HEADER);
                }
                return new InputStream() {
                    private boolean first = true;
                    @Override
                    public int read() throws IOException {
                        if (first) {
                            first = false;
                            return 0x89;
                        }
                        throw new IOException("저장 중 읽기 실패");
                    }
                };
            }
        };
        assertError(ErrorCode.INTERNAL_SERVER_ERROR, () -> chatImageService.upload(file));
        try (var files = Files.list(tempDir)) {
            assertEquals(0, files.count());
        }
    }

    // UUID 구간 구분자가 없는 파일명은 거부한다.
    @Test
    void readImageRejectsMalformedUuid() {
        assertError(ErrorCode.INVALID_CHAT_IMAGE,
                () -> chatImageService.readImage("a".repeat(36) + ".png"));
    }

    // 일반 파일 대신 디렉터리를 읽지 못하도록 한다.
    @Test
    void readImageRejectsDirectory() throws IOException {
        String filename = UUID.randomUUID() + ".png";
        Files.createDirectory(tempDir.resolve(filename));
        assertError(ErrorCode.CHAT_IMAGE_NOT_FOUND, () -> chatImageService.readImage(filename));
    }

    // 저장된 이미지를 삭제한다.
    @Test
    void deleteRemovesUploadedImage() {
        String url = chatImageService.upload(createFile("photo.png", PNG_HEADER));
        String filename = url.substring(url.lastIndexOf('/') + 1);
        chatImageService.delete(url);
        assertFalse(Files.exists(tempDir.resolve(filename)));
    }

    // 이미 삭제된 파일을 다시 삭제해도 정상 종료한다.
    @Test
    void deleteIsIdempotent() {
        String url = chatImageService.upload(createFile("photo.png", PNG_HEADER));
        chatImageService.delete(url);
        assertDoesNotThrow(() -> chatImageService.delete(url));
    }

    // null 및 잘못된 URL 접두사를 차단한다.
    @Test
    void deleteRejectsInvalidUrl() {
        assertError(ErrorCode.INVALID_CHAT_IMAGE, () -> chatImageService.delete(null));
        assertError(ErrorCode.INVALID_CHAT_IMAGE, () -> chatImageService.delete("/uploads/post/photo.png"));
    }

    // 경로 조작을 통한 삭제를 차단한다.
    @Test
    void deleteRejectsPathTraversal() {
        assertError(ErrorCode.INVALID_CHAT_IMAGE, () -> chatImageService.delete("/uploads/chat/../secret.png"));
    }

    // 이미지 이름을 가진 디렉터리를 삭제하지 않는다.
    @Test
    void deleteRejectsDirectory() throws IOException {
        String filename = UUID.randomUUID() + ".png";
        Path directory = Files.createDirectory(tempDir.resolve(filename));
        assertError(ErrorCode.INVALID_CHAT_IMAGE, () -> chatImageService.delete("/uploads/chat/" + filename));
        assertTrue(Files.isDirectory(directory));
    }

    // 심볼릭 링크를 통한 파일 읽기 및 삭제를 차단한다.
    @Test
    void rejectsSymbolicLinkReadAndDelete() throws IOException {
        Path target = Files.write(tempDir.resolve("target.png"), PNG_HEADER);
        String filename = UUID.randomUUID() + ".png";
        Path link = tempDir.resolve(filename);
        try {
            Files.createSymbolicLink(link, target);
        } catch (IOException | UnsupportedOperationException | SecurityException e) {
            // Windows 권한 또는 파일 시스템 제한이 있으면 이 테스트만 건너뛴다.
            Assumptions.assumeTrue(false, "심볼릭 링크 생성 불가: " + e.getMessage());
        }
        assertError(ErrorCode.CHAT_IMAGE_NOT_FOUND, () -> chatImageService.readImage(filename));
        assertError(ErrorCode.INVALID_CHAT_IMAGE, () -> chatImageService.delete("/uploads/chat/" + filename));
        assertTrue(Files.isSymbolicLink(link));
        assertArrayEquals(PNG_HEADER, Files.readAllBytes(target));
    }
}
