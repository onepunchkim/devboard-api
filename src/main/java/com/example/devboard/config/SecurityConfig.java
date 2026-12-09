package com.example.devboard.config;

import com.example.devboard.repository.MemberRepository;
import com.example.devboard.service.JwtService;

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
    // 1. 비밀번호 암호화 설정
    // =====================================================

    @Bean
    public PasswordEncoder passwordEncoder() {

        // 회원 비밀번호를 BCrypt 방식으로 암호화한다.
        return new BCryptPasswordEncoder();
    }

    // =====================================================
    // 2. CORS 설정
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
    // 3. JWT 인증 필터 등록
    // =====================================================

    @Bean
    public JwtAuthenticationFilter jwtAuthenticationFilter(
            JwtService jwtService,
            MemberRepository memberRepository
    ) {

        // JWT 유효성과 회원 존재 여부를 검증하는 필터
        return new JwtAuthenticationFilter(
                jwtService,
                memberRepository
        );
    }

    // =====================================================
    // 4. Spring Security 설정
    // =====================================================

    @Bean
    public SecurityFilterChain securityFilterChain(
            HttpSecurity http,
            JwtAuthenticationFilter jwtAuthenticationFilter,
            CorsConfigurationSource corsConfigurationSource
    ) throws Exception {

        http

                // 등록한 CORS 설정을 명시적으로 적용한다.
                .cors(cors -> cors.configurationSource(
                        corsConfigurationSource
                ))

                // Authorization 헤더 기반 JWT 인증을 사용하므로
                // CSRF 보호를 비활성화한다.
                .csrf(csrf -> csrf.disable())

                // 세션 기반 로그인 비활성화
                .formLogin(form -> form.disable())

                // HTTP Basic 인증 비활성화
                .httpBasic(basic -> basic.disable())

                // =================================================
                // 5. 인증 및 접근 거부 처리
                // =================================================

                .exceptionHandling(exception -> exception

                        // 인증되지 않은 사용자의 요청은 401
                        .authenticationEntryPoint(
                                new HttpStatusEntryPoint(
                                        HttpStatus.UNAUTHORIZED
                                )
                        )

                        // 인증된 사용자의 접근 권한이 부족하면 403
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
                // 6. 세션 정책
                // =================================================

                // Spring Security 인증 상태를 세션에 저장하지 않는다.
                .sessionManagement(session ->
                        session.sessionCreationPolicy(
                                SessionCreationPolicy.STATELESS
                        )
                )

                // =================================================
                // 7. API 및 리소스 접근 권한 설정
                // =================================================

                .authorizeHttpRequests(auth -> auth

                        // -----------------------------------------
                        // 7-1. 채팅 이미지 직접 접근 차단
                        // -----------------------------------------

                        // 채팅 이미지 파일은 인증 여부와 관계없이
                        // 저장 경로를 통한 직접 접근을 허용하지 않는다.
                        //
                        // 반드시 ChatImageController를 통해
                        // JWT 인증, 채팅방 참여 권한,
                        // 이미지 소속 관계를 검증해야 한다.
                        //
                        // Spring Security는 먼저 일치하는 규칙을
                        // 적용하므로 공개 리소스보다 앞에 배치한다.
                        .requestMatchers(
                                "/uploads/chat",
                                "/uploads/chat/**"
                        ).denyAll()

                        // -----------------------------------------
                        // 7-2. 정적 리소스 및 Swagger 공개
                        // -----------------------------------------

                        .requestMatchers(
                                "/",
                                "/index.html",
                                "/login.html",
                                "/signup.html",
                                "/post-detail.html",
                                "/write.html",
                                "/css/**",
                                "/js/**",
                                "/favicon.ico",
                                "/favicon_ico/**",
                                "/swagger-ui.html",
                                "/swagger-ui/**",
                                "/v3/api-docs",
                                "/v3/api-docs/**"
                        ).permitAll()

                        // -----------------------------------------
                        // 7-3. 회원가입 및 로그인 공개
                        // -----------------------------------------

                        // 회원가입과 로그인은 POST 요청만 공개한다.
                        .requestMatchers(
                                HttpMethod.POST,
                                "/api/members/signup",
                                "/api/members/login"
                        ).permitAll()

                        // -----------------------------------------
                        // 7-4. 게시글 API 보호
                        // -----------------------------------------

                        // 게시글 조회, 작성, 수정, 삭제 및
                        // 게시글 하위 API는 인증이 필요하다.
                        .requestMatchers(
                                "/api/posts/**"
                        ).authenticated()

                        // -----------------------------------------
                        // 7-5. 댓글 API 보호
                        // -----------------------------------------

                        .requestMatchers(
                                "/api/comments/**"
                        ).authenticated()

                        // -----------------------------------------
                        // 7-6. 채팅 API 보호
                        // -----------------------------------------

                        // 채팅방 생성 및 조회
                        // 채팅 메시지 전송 및 조회
                        // 채팅 이미지 업로드 및 조회
                        .requestMatchers(
                                "/api/chat/**"
                        ).authenticated()

                        // -----------------------------------------
                        // 7-7. 회원 관련 API 보호
                        // -----------------------------------------

                        .requestMatchers(
                                "/api/members/me",
                                "/api/members/online"
                        ).authenticated()

                        // -----------------------------------------
                        // 7-8. 그 외 모든 API 보호
                        // -----------------------------------------

                        // 앞으로 추가되는 API도 기본적으로
                        // JWT 인증이 필요하도록 설정한다.
                        .requestMatchers(
                                "/api/**"
                        ).authenticated()

                        // -----------------------------------------
                        // 7-9. 기존 프론트엔드 경로 유지
                        // -----------------------------------------

                        // WebSocket 연결 경로와 정적 리소스 설정을
                        // 모두 확인한 후 denyAll 정책으로 변경할 예정이다.
                        //
                        // 현재는 기존 기능과의 호환성을 위해 유지한다.
                        .anyRequest()
                        .permitAll()
                )

                // =================================================
                // 8. JWT 인증 필터 등록
                // =================================================

                // UsernamePasswordAuthenticationFilter보다
                // JWT 인증 필터를 먼저 실행한다.
                .addFilterBefore(
                        jwtAuthenticationFilter,
                        UsernamePasswordAuthenticationFilter.class
                );

        return http.build();
    }
}