package com.example.devboard.config;

import com.example.devboard.entity.Member;
import com.example.devboard.repository.MemberRepository;
import com.example.devboard.service.JwtService;

import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtException;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import org.springframework.http.HttpHeaders;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.List;

/**
 * JWT 기반 HTTP 요청 인증 필터.
 *
 * 1. Authorization 헤더에서 JWT 추출
 * 2. JWT 서명 및 만료 시간 검증
 * 3. JWT 회원 정보 검증
 * 4. 실제 회원 존재 여부 및 이메일 일치 확인
 * 5. Spring Security 인증 정보 등록
 *
 * 인증 실패 시 HTTP 401 응답을 반환한다.
 */
public class JwtAuthenticationFilter extends OncePerRequestFilter {

    // =====================================================
    // 1. 공통 상수 및 의존성
    // =====================================================

    // Authorization 헤더의 Bearer 인증 접두사
    private static final String BEARER_PREFIX = "Bearer ";

    // 일반 회원 권한
    private static final String ROLE_USER = "ROLE_USER";

    private final JwtService jwtService;
    private final MemberRepository memberRepository;

    // =====================================================
    // 2. 생성자 주입
    // =====================================================

    public JwtAuthenticationFilter(
            JwtService jwtService,
            MemberRepository memberRepository
    ) {
        this.jwtService = jwtService;
        this.memberRepository = memberRepository;
    }

    // =====================================================
    // 3. JWT 인증 필터
    // =====================================================

    @Override
    protected void doFilterInternal(
            HttpServletRequest request,
            HttpServletResponse response,
            FilterChain filterChain
    ) throws ServletException, IOException {

        // Authorization 요청 헤더 조회
        String authorization =
                request.getHeader(HttpHeaders.AUTHORIZATION);

        // 인증 헤더가 없는 경우 다음 필터로 전달한다.
        // 보호된 API는 SecurityConfig에서 접근을 차단한다.
        if (authorization == null || authorization.isBlank()) {

            filterChain.doFilter(request, response);
            return;
        }

        // Bearer 인증 방식인지 확인한다.
        // HTTP 인증 방식 이름은 대소문자를 구분하지 않는다.
        if (!authorization.regionMatches(
                true,
                0,
                BEARER_PREFIX,
                0,
                BEARER_PREFIX.length()
        )) {

            sendUnauthorizedResponse(response);
            return;
        }

        // Bearer 접두사를 제거하고 실제 JWT를 추출한다.
        String token = authorization
                .substring(BEARER_PREFIX.length())
                .trim();

        // 빈 토큰은 인증 실패로 처리한다.
        if (token.isEmpty()) {

            sendUnauthorizedResponse(response);
            return;
        }

        // =================================================
        // 4. JWT 및 회원 정보 검증
        // =================================================

        JwtMemberInfo memberInfo;

        try {

            // JWT 검증 및 회원 정보 추출
            memberInfo = extractMemberInfo(token);

        } catch (JwtException | IllegalArgumentException e) {

            // 만료, 위변조, 잘못된 회원 정보 등
            // JWT 자체의 오류는 401로 처리한다.
            sendUnauthorizedResponse(response);
            return;
        }

        // =================================================
        // 5. 실제 회원 존재 여부 확인
        // =================================================

        // DB 조회는 JWT 검증 예외 처리 범위 밖에서 실행한다.
        // DB 장애를 잘못된 JWT로 처리하지 않도록 분리한다.
        Member member = memberRepository
                .findById(memberInfo.memberId())
                .orElse(null);

        // 존재하지 않거나 탈퇴한 회원의 JWT 차단
        if (member == null) {

            sendUnauthorizedResponse(response);
            return;
        }

        // JWT 이메일과 실제 회원 이메일 비교
        if (!memberInfo.email().equals(member.getEmail())) {

            sendUnauthorizedResponse(response);
            return;
        }

        // =================================================
        // 6. Spring Security 인증 정보 등록
        // =================================================

        registerAuthentication(member);

        // 인증 성공 시 다음 필터로 전달한다.
        filterChain.doFilter(request, response);
    }

    // =====================================================
    // 7. JWT 회원 정보 추출 및 검증
    // =====================================================

    /**
     * JWT를 검증하고 인증에 필요한 회원 정보를 추출한다.
     *
     * @param token 클라이언트가 전달한 JWT
     * @return 검증된 회원 ID와 이메일
     */
    private JwtMemberInfo extractMemberInfo(String token) {

        // JWT 서명 및 만료 시간 검증
        Claims claims = jwtService.extractClaims(token);

        // JWT subject: 회원 ID
        String subject = claims.getSubject();

        // JWT email claim: 회원 이메일
        String email = claims.get("email", String.class);

        // 필수 회원 정보 누락 검증
        if (subject == null || subject.isBlank()
                || email == null || email.isBlank()) {

            throw new IllegalArgumentException(
                    "JWT에 회원 정보가 없습니다."
            );
        }

        // JWT subject를 Long 타입으로 변환한다.
        // 숫자가 아니거나 Long 범위를 초과하면
        // NumberFormatException이 발생한다.
        Long memberId = Long.valueOf(subject);

        // 회원 ID는 반드시 양수여야 한다.
        if (memberId <= 0) {

            throw new IllegalArgumentException(
                    "JWT 회원 ID가 올바르지 않습니다."
            );
        }

        // 검증된 회원 정보를 반환한다.
        return new JwtMemberInfo(memberId, email);
    }

    // =====================================================
    // 8. Spring Security 인증 정보 등록
    // =====================================================

    /**
     * 검증된 회원 정보를 기반으로 인증 객체를 생성하고
     * SecurityContext에 등록한다.
     */
    private void registerAuthentication(Member member) {

        // 인증된 회원의 Authentication 객체 생성
        UsernamePasswordAuthenticationToken authentication =
                new UsernamePasswordAuthenticationToken(
                        member.getEmail(),
                        null,
                        List.of(
                                new SimpleGrantedAuthority(
                                        ROLE_USER
                                )
                        )
                );

        // Controller에서 사용할 Long 타입 회원 ID 저장
        authentication.setDetails(member.getId());

        // 새로운 SecurityContext를 생성한다.
        SecurityContext context =
                SecurityContextHolder.createEmptyContext();

        // 인증 객체 등록
        context.setAuthentication(authentication);

        // 현재 요청의 SecurityContext로 설정한다.
        SecurityContextHolder.setContext(context);
    }

    // =====================================================
    // 9. JWT 인증 실패 응답
    // =====================================================

    /**
     * 인증 실패 시 기존 인증 정보를 제거하고
     * HTTP 401 JSON 응답을 반환한다.
     */
    private void sendUnauthorizedResponse(
            HttpServletResponse response
    ) throws IOException {

        // 기존 인증 정보 제거
        SecurityContextHolder.clearContext();

        // HTTP 401 Unauthorized
        response.setStatus(
                HttpServletResponse.SC_UNAUTHORIZED
        );

        // JSON 응답 및 문자 인코딩 설정
        response.setContentType(
                "application/json;charset=UTF-8"
        );

        // 기존 프론트엔드 및 테스트와의 호환성을 위해
        // 기존 인증 실패 응답 형식을 유지한다.
        response.getWriter().write(
                """
                {
                    "status": 401,
                    "message": "유효하지 않거나 만료된 토큰입니다."
                }
                """
        );
    }

    // =====================================================
    // 10. JWT 내부 회원 정보 DTO
    // =====================================================

    /**
     * JWT에서 추출한 회원 정보를 전달하기 위한 내부 DTO.
     *
     * 인증 필터 내부에서만 사용한다.
     */
    private record JwtMemberInfo(
            Long memberId,
            String email
    ) {}
}