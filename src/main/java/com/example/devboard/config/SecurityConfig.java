
package com.example.devboard.config;

import com.example.devboard.repository.MemberRepository;
import com.example.devboard.service.JwtService;

import jakarta.servlet.DispatcherType;

import org.springframework.boot.web.servlet.FilterRegistrationBean;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;

import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;

import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.HttpStatusEntryPoint;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;

import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;

import java.util.List;

@Configuration
public class SecurityConfig {

    // =====================================================
    // 1. 공개 HTML 페이지 경로
    // =====================================================

    private static final String[] PUBLIC_PAGES = {
            "/",
            "/index.html",
            "/login.html",
            "/signup.html",
            "/post-detail.html",
            "/write.html",
            "/chat.html"
    };

    // =====================================================
    // 2. 공개 정적 리소스 경로
    // =====================================================

    private static final String[] PUBLIC_RESOURCES = {
            "/css/**",
            "/js/**",
            "/favicon.ico",
            "/favicon_ico/**"
    };

    // =====================================================
    // 3. Swagger 및 OpenAPI 문서 경로
    // =====================================================

    private static final String[] SWAGGER_RESOURCES = {
            "/swagger-ui.html",
            "/swagger-ui/**",
            "/v3/api-docs",
            "/v3/api-docs/**"
    };

    // =====================================================
    // 4. 비밀번호 암호화 설정
    // =====================================================

    @Bean
    public PasswordEncoder passwordEncoder() {

        // 회원 비밀번호를 BCrypt 방식으로 암호화한다.
        return new BCryptPasswordEncoder();
    }

    // =====================================================
    // 5. CORS 설정
    // =====================================================

    @Bean
    public CorsConfigurationSource corsConfigurationSource() {

        CorsConfiguration configuration =
                new CorsConfiguration();

        // 허용할 프론트엔드 개발 서버 주소
        configuration.setAllowedOrigins(
                List.of("http://localhost:5173")
        );

        // 허용할 HTTP 메서드
        configuration.setAllowedMethods(
                List.of(
                        "GET",
                        "HEAD",
                        "POST",
                        "PUT",
                        "PATCH",
                        "DELETE",
                        "OPTIONS"
                )
        );

        // 허용할 요청 헤더
        configuration.setAllowedHeaders(
                List.of(
                        "Authorization",
                        "Content-Type",
                        "Accept"
                )
        );

        // JWT를 Authorization 헤더로 전달하므로
        // 쿠키 기반 인증 정보는 사용하지 않는다.
        configuration.setAllowCredentials(false);

        // CORS 사전 요청 결과를 최대 3600초 동안 캐싱한다.
        configuration.setMaxAge(3600L);

        // 모든 경로에 CORS 설정을 적용한다.
        UrlBasedCorsConfigurationSource source =
                new UrlBasedCorsConfigurationSource();

        source.registerCorsConfiguration(
                "/**",
                configuration
        );

        return source;
    }

    // =====================================================
    // 6. JWT 인증 필터 등록
    // =====================================================

    @Bean
    public JwtAuthenticationFilter jwtAuthenticationFilter(
            JwtService jwtService,
            MemberRepository memberRepository
    ) {

        // JWT 유효성 및 회원 존재 여부를 검증하는 필터
        return new JwtAuthenticationFilter(
                jwtService,
                memberRepository
        );
    }

    // =====================================================
    // 7. JWT 인증 필터의 서블릿 자동 등록 방지
    // =====================================================

    @Bean
    public FilterRegistrationBean<JwtAuthenticationFilter>
    jwtAuthenticationFilterRegistration(
            JwtAuthenticationFilter jwtAuthenticationFilter
    ) {

        // JWT 인증 필터를 서블릿 필터로 자동 등록하면
        // Spring Security 필터 체인과 중복 등록될 수 있다.
        FilterRegistrationBean<JwtAuthenticationFilter> registration =
                new FilterRegistrationBean<>(
                        jwtAuthenticationFilter
                );

        // 서블릿 컨테이너의 자동 필터 등록을 비활성화한다.
        registration.setEnabled(false);

        // JWT 인증 필터는 Spring Security 필터 체인에서만
        // 실행되도록 설정한다.
        return registration;
    }

    // =====================================================
    // 8. Spring Security 설정
    // =====================================================

    @Bean
    public SecurityFilterChain securityFilterChain(
            HttpSecurity http,
            JwtAuthenticationFilter jwtAuthenticationFilter,
            CorsConfigurationSource corsConfigurationSource
    ) throws Exception {

        http

                // =================================================
                // 8-1. CORS 설정
                // =================================================

                // 등록한 CORS 설정을 명시적으로 적용한다.
                .cors(cors -> cors.configurationSource(
                        corsConfigurationSource
                ))

                // =================================================
                // 8-2. 기본 인증 방식 비활성화
                // =================================================

                // Authorization 헤더 기반 JWT 인증을 사용하므로
                // CSRF 보호를 비활성화한다.
                .csrf(csrf -> csrf.disable())

                // Spring Security 기본 로그인 페이지 비활성화
                .formLogin(form -> form.disable())

                // HTTP Basic 인증 비활성화
                .httpBasic(basic -> basic.disable())

                // =================================================
                // 8-3. 인증 및 접근 거부 처리
                // =================================================

                .exceptionHandling(exception -> exception

                        // 인증되지 않은 사용자의 요청은 401 반환
                        .authenticationEntryPoint(
                                new HttpStatusEntryPoint(
                                        HttpStatus.UNAUTHORIZED
                                )
                        )

                        // 인증된 사용자의 접근 권한이 부족하면
                        // 403 Forbidden 반환
                        .accessDeniedHandler(
                                (request,
                                 response,
                                 accessDeniedException) ->

                                        response.sendError(
                                                HttpStatus.FORBIDDEN.value()
                                        )
                        )
                )

                // =================================================
                // 8-4. 세션 정책
                // =================================================

                // Spring Security 인증 상태를
                // HTTP 세션에 저장하지 않는다.
                //
                // 각 HTTP 요청에서 JWT를 검증하는
                // Stateless 인증 방식을 사용한다.
                .sessionManagement(session ->
                        session.sessionCreationPolicy(
                                SessionCreationPolicy.STATELESS
                        )
                )

                // =================================================
                // 8-5. API 및 리소스 접근 권한 설정
                // =================================================

                .authorizeHttpRequests(auth -> auth

                        // -----------------------------------------
                        // 1. 오류 디스패치 허용
                        // -----------------------------------------

                        // 서버 내부 오류 처리 과정에서 발생하는
                        // ERROR 디스패치가 보안 정책에 의해
                        // 다시 차단되지 않도록 설정한다.
                        //
                        // 일반적인 외부 HTTP 요청을 허용하는
                        // 설정은 아니다.
                        .dispatcherTypeMatchers(
                                DispatcherType.ERROR
                        ).permitAll()

                        // -----------------------------------------
                        // 2. 채팅 이미지 직접 접근 차단
                        // -----------------------------------------

                        // 채팅 이미지 파일은 인증 여부와 관계없이
                        // 저장 경로를 통한 직접 접근을 차단한다.
                        //
                        // 반드시 ChatImageController를 통해
                        // 다음 정보를 검증해야 한다.
                        //
                        // 1. JWT 인증
                        // 2. 채팅방 참여 권한
                        // 3. 이미지의 채팅방 소속 관계
                        //
                        // Spring Security는 먼저 일치하는 규칙을
                        // 적용하므로 공개 리소스보다 앞에 배치한다.
                        .requestMatchers(
                                "/uploads/chat",
                                "/uploads/chat/**"
                        ).denyAll()

                        // -----------------------------------------
                        // 3. 프론트엔드 HTML 페이지 공개
                        // -----------------------------------------

                        // HTML 페이지 자체는 로그인하지 않은
                        // 사용자도 접근할 수 있도록 허용한다.
                        //
                        // 실제 데이터 조회 및 변경은
                        // JWT 인증이 필요한 API를 통해 처리한다.
                        .requestMatchers(
                                HttpMethod.GET,
                                PUBLIC_PAGES
                        ).permitAll()

                        // HTML 페이지의 응답 헤더 조회 허용
                        .requestMatchers(
                                HttpMethod.HEAD,
                                PUBLIC_PAGES
                        ).permitAll()

                        // -----------------------------------------
                        // 4. 정적 리소스 공개
                        // -----------------------------------------

                        // CSS, JavaScript, Favicon 조회 허용
                        .requestMatchers(
                                HttpMethod.GET,
                                PUBLIC_RESOURCES
                        ).permitAll()

                        // 정적 리소스의 응답 헤더 조회 허용
                        .requestMatchers(
                                HttpMethod.HEAD,
                                PUBLIC_RESOURCES
                        ).permitAll()

                        // -----------------------------------------
                        // 5. 게시글 이미지 공개
                        // -----------------------------------------

                        // 게시글 이미지는 공개 리소스로 제공한다.
                        //
                        // 채팅 이미지와는 별도의 저장 경로를
                        // 사용하므로 채팅 이미지가 노출되지 않는다.
                        .requestMatchers(
                                HttpMethod.GET,
                                "/uploads/post-images/**"
                        ).permitAll()

                        // 게시글 이미지 응답 헤더 조회 허용
                        .requestMatchers(
                                HttpMethod.HEAD,
                                "/uploads/post-images/**"
                        ).permitAll()

                        // -----------------------------------------
                        // 6. Swagger 및 OpenAPI 문서 공개
                        // -----------------------------------------

                        // 개발 및 API 테스트를 위해
                        // Swagger 문서 접근을 허용한다.
                        //
                        // Swagger에서 보호된 API를 실행할 경우에는
                        // 기존과 동일하게 JWT 인증이 필요하다.
                        //
                        // 운영 환경 배포 시에는 별도의 프로필이나
                        // 접근 권한을 적용하는 것을 권장한다.
                        .requestMatchers(
                                HttpMethod.GET,
                                SWAGGER_RESOURCES
                        ).permitAll()

                        .requestMatchers(
                                HttpMethod.HEAD,
                                SWAGGER_RESOURCES
                        ).permitAll()

                        // -----------------------------------------
                        // 7. WebSocket Handshake 허용
                        // -----------------------------------------

                        // WebSocket의 최초 HTTP 연결 요청을 허용한다.
                        //
                        // 실제 STOMP CONNECT 인증은
                        // JwtStompInterceptor에서 수행한다.
                        //
                        // 세션 정보 등록:
                        // JwtStompSessionInterceptor
                        //
                        // 메시지 수신 권한 검증:
                        // JwtStompOutboundInterceptor
                        .requestMatchers(
                                HttpMethod.GET,
                                "/ws"
                        ).permitAll()

                        // -----------------------------------------
                        // 8. 회원가입 및 로그인 공개
                        // -----------------------------------------

                        // 회원가입과 로그인은
                        // POST 요청에 대해서만 공개한다.
                        .requestMatchers(
                                HttpMethod.POST,
                                "/api/members/signup",
                                "/api/members/login"
                        ).permitAll()

                        // -----------------------------------------
                        // 9. 회원 탈퇴 API 보호
                        // -----------------------------------------

                        // 회원 탈퇴는 인증된 회원만 요청할 수 있다.
                        //
                        // 실제 탈퇴 처리 전 비밀번호 검증은
                        // MemberService에서 수행한다.
                        .requestMatchers(
                                HttpMethod.DELETE,
                                "/api/members/me"
                        ).authenticated()

                        // -----------------------------------------
                        // 10. 접속 회원 조회 API 보호
                        // -----------------------------------------

                        // 로그인한 회원만 접속 회원 목록을
                        // 조회할 수 있도록 설정한다.
                        .requestMatchers(
                                HttpMethod.GET,
                                "/api/members/online"
                        ).authenticated()

                        // -----------------------------------------
                        // 11. 게시글 및 하위 API 보호
                        // -----------------------------------------

                        // 게시글 관련 API는 JWT 인증이 필요하다.
                        //
                        // 게시글 목록 및 상세 조회
                        // 게시글 작성, 수정, 삭제
                        // 게시글 이미지 업로드 및 삭제
                        // 게시글 댓글 작성 및 조회
                        // 게시글 좋아요 등록, 취소 및 조회
                        //
                        // 게시글 소유권 등의 세부 접근 권한은
                        // 각 Service에서 검증한다.
                        .requestMatchers(
                                "/api/posts/**"
                        ).authenticated()

                        // -----------------------------------------
                        // 12. 댓글 API 보호
                        // -----------------------------------------

                        // 댓글 수정 및 삭제 요청은
                        // JWT 인증이 필요하다.
                        //
                        // 댓글 작성자 여부는
                        // CommentService에서 검증한다.
                        .requestMatchers(
                                "/api/comments/**"
                        ).authenticated()

                        // -----------------------------------------
                        // 13. 채팅 API 보호
                        // -----------------------------------------

                        // 채팅방 생성 및 목록 조회
                        // 채팅 메시지 전송 및 조회
                        // 채팅 이미지 업로드 및 조회
                        //
                        // 모든 채팅 API는 JWT 인증이 필요하다.
                        //
                        // 실제 채팅방 참여 여부 및 이미지 접근 권한은
                        // ChatService에서 추가로 검증한다.
                        .requestMatchers(
                                "/api/chat/**"
                        ).authenticated()

                        // -----------------------------------------
                        // 14. 미등록 경로 접근 차단
                        // -----------------------------------------

                        // Default Deny 정책
                        //
                        // 위에서 명시적으로 공개하거나
                        // 인증 대상으로 등록하지 않은 요청은
                        // 기본적으로 접근을 차단한다.
                        //
                        // 새로운 API 또는 리소스를 추가할 때는
                        // 필요한 접근 권한을 명시적으로 설정한다.
                        .anyRequest().denyAll()
                )

                // =================================================
                // 8-6. JWT 인증 필터 등록
                // =================================================

                // UsernamePasswordAuthenticationFilter보다
                // JWT 인증 필터를 먼저 실행한다.
                //
                // JWT 검증에 성공하면 SecurityContext에
                // 인증된 회원 정보를 등록한다.
                .addFilterBefore(
                        jwtAuthenticationFilter,
                        UsernamePasswordAuthenticationFilter.class
                );

        return http.build();
    }
}
