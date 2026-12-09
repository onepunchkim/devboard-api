package com.example.devboard.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.ResourceHandlerRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

import java.nio.file.Path;
import java.nio.file.Paths;

/**
 * Spring MVC 정적 리소스 설정 클래스.
 *
 * 게시글 이미지 파일에 대한 정적 리소스 접근을 제공한다.
 *
 * 채팅 이미지는 보안상의 이유로 정적 리소스로 등록하지 않는다.
 * 반드시 ChatImageController를 통해 인증 및 접근 권한을
 * 검증한 후 조회해야 한다.
 */
@Configuration
public class WebConfig implements WebMvcConfigurer {

    // =====================================================
    // 1. 정적 리소스 경로 설정
    // =====================================================

    // 게시글 이미지에 접근할 수 있는 URL 패턴
    private static final String POST_IMAGE_RESOURCE_PATTERN =
            "/uploads/post-images/**";

    // 게시글 이미지가 실제로 저장되는 디렉터리
    private final Path postImageUploadPath;

    // =====================================================
    // 2. 생성자 및 이미지 저장 경로 초기화
    // =====================================================

    /**
     * application.yml에 설정된 게시글 이미지 저장 경로를 주입한다.
     *
     * 상대 경로를 절대 경로로 변환하고 정규화하여
     * 일관된 파일 시스템 경로를 사용한다.
     */
    public WebConfig(
            @Value("${file.upload-dir}") String uploadDir
    ) {

        this.postImageUploadPath = Paths.get(uploadDir)
                .toAbsolutePath()
                .normalize();
    }

    // =====================================================
    // 3. 정적 리소스 매핑
    // =====================================================

    @Override
    public void addResourceHandlers(
            ResourceHandlerRegistry registry
    ) {

        // 게시글 이미지 저장 경로를 파일 URI로 변환한다.
        String resourceLocation =
                postImageUploadPath.toUri().toString();

        // 디렉터리가 아직 생성되지 않은 경우에도
        // 리소스 경로가 디렉터리로 처리되도록
        // 마지막에 슬래시(/)가 존재하는지 확인한다.
        if (!resourceLocation.endsWith("/")) {
            resourceLocation += "/";
        }

        // 게시글 이미지 정적 리소스 매핑
        registry.addResourceHandler(
                        POST_IMAGE_RESOURCE_PATTERN
                )
                .addResourceLocations(resourceLocation);

        // 주의:
        // /uploads/chat/** 경로는 등록하지 않는다.
        //
        // 채팅 이미지는 반드시 다음 API를 통해 조회한다.
        //
        // GET /api/chat/rooms/{roomId}/images/{filename}
        //
        // 해당 API에서 JWT 인증, 채팅방 참여 권한,
        // 이미지 소속 관계를 검증한다.
    }
}