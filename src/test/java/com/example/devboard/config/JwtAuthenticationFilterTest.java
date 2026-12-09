package com.example.devboard.config;

import com.example.devboard.entity.Member;
import com.example.devboard.repository.MemberRepository;
import com.example.devboard.service.JwtService;

import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtException;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContext;

import jakarta.servlet.FilterChain;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class JwtAuthenticationFilterTest {

    // JWT 서비스 Mock
    @Mock
    private JwtService jwtService;

    // 회원 Repository Mock
    @Mock
    private MemberRepository memberRepository;

    // 다음 필터 Mock
    @Mock
    private FilterChain filterChain;

    // 테스트 대상 JWT 인증 필터
    @InjectMocks
    private JwtAuthenticationFilter jwtAuthenticationFilter;

    private MockHttpServletRequest request;
    private MockHttpServletResponse response;

    // =====================================================
    // 테스트 실행 전 초기화
    // =====================================================

    @BeforeEach
    void setUp() {

        // 테스트 간 인증 정보 공유 방지
        SecurityContextHolder.clearContext();

        request = new MockHttpServletRequest();
        response = new MockHttpServletResponse();
    }

    @AfterEach
    void tearDown() {

        // 테스트 종료 후 인증 정보 제거
        SecurityContextHolder.clearContext();
    }

    // =====================================================
    // 공통 Claims 생성 메서드
    // =====================================================

    private Claims claims(String memberId, String email) {

        Claims claims = mock(Claims.class);

        when(claims.getSubject()).thenReturn(memberId);

        // email이 null인 테스트에서는 불필요한 스텁을 피함
        if (email != null) {
            when(claims.get("email", String.class))
                    .thenReturn(email);
        }

        return claims;
    }

    // =====================================================
    // 1. Authorization 헤더가 없으면 다음 필터로 전달
    // =====================================================

    @Test
    void noAuthorizationHeader_shouldContinueFilterChain()
            throws Exception {

        // when
        jwtAuthenticationFilter.doFilter(
                request,
                response,
                filterChain
        );

        // then
        verify(filterChain).doFilter(request, response);

        verifyNoInteractions(jwtService, memberRepository);

        assertNull(
                SecurityContextHolder.getContext()
                        .getAuthentication()
        );
    }

    // =====================================================
    // 2. Bearer 형식이 아니면 401 반환
    // =====================================================

    @Test
    void invalidAuthorizationPrefix_shouldReturn401()
            throws Exception {

        // given: 잘못된 인증 헤더
        request.addHeader(
                "Authorization",
                "Basic test-token"
        );

        // when
        jwtAuthenticationFilter.doFilter(
                request,
                response,
                filterChain
        );

        // then
        assertUnauthorized();

        // JWT 검증 서비스는 호출되지 않아야 함
        verifyNoInteractions(jwtService, memberRepository);
    }

    // =====================================================
    // 3. 정상 JWT 인증 성공
    // =====================================================

    @Test
    void validToken_shouldAuthenticateMember()
            throws Exception {

        // given
        request.addHeader(
                "Authorization",
                "Bearer valid-token"
        );

        Claims claims = claims("1", "test@test.com");

        Member member = mock(Member.class);

        when(jwtService.extractClaims("valid-token"))
                .thenReturn(claims);

        when(memberRepository.findById(1L))
                .thenReturn(Optional.of(member));

        when(member.getId()).thenReturn(1L);

        when(member.getEmail())
                .thenReturn("test@test.com");

        // when
        jwtAuthenticationFilter.doFilter(
                request,
                response,
                filterChain
        );

        // then: 인증 정보 확인
        Authentication authentication =
                SecurityContextHolder.getContext()
                        .getAuthentication();

        assertNotNull(authentication);

        assertEquals(
                "test@test.com",
                authentication.getName()
        );

        assertEquals(
                1L,
                authentication.getDetails()
        );

        // ROLE_USER 권한 확인
        assertTrue(
                authentication.getAuthorities()
                        .stream()
                        .anyMatch(authority ->
                                authority.getAuthority()
                                        .equals("ROLE_USER"))
        );

        // 인증 성공 시 다음 필터 실행
        verify(filterChain).doFilter(request, response);

        // Mock 응답의 기본 상태는 200
        assertEquals(200, response.getStatus());
    }

    // =====================================================
    // 4. 잘못된 JWT는 401
    // =====================================================

    @Test
    void invalidToken_shouldReturn401()
            throws Exception {

        // given
        request.addHeader(
                "Authorization",
                "Bearer invalid-token"
        );

        when(jwtService.extractClaims("invalid-token"))
                .thenThrow(
                        new IllegalArgumentException("유효하지 않은 토큰")
                );

        // when
        jwtAuthenticationFilter.doFilter(
                request,
                response,
                filterChain
        );

        // then
        assertUnauthorized();
    }

    // =====================================================
    // 5. 회원 ID가 없는 토큰은 401
    // =====================================================

    @Test
    void missingMemberId_shouldReturn401()
            throws Exception {

        // given
        request.addHeader(
                "Authorization",
                "Bearer missing-id"
        );

        Claims claims = claims(null, "test@test.com");

        when(jwtService.extractClaims("missing-id"))
                .thenReturn(claims);

        // when
        jwtAuthenticationFilter.doFilter(
                request,
                response,
                filterChain
        );

        // then
        assertUnauthorized();
    }

    // =====================================================
    // 6. 이메일이 없는 토큰은 401
    // =====================================================

    @Test
    void missingEmail_shouldReturn401()
            throws Exception {

        // given
        request.addHeader(
                "Authorization",
                "Bearer missing-email"
        );

        Claims claims = claims("1", null);

        when(jwtService.extractClaims("missing-email"))
                .thenReturn(claims);

        // when
        jwtAuthenticationFilter.doFilter(
                request,
                response,
                filterChain
        );

        // then
        assertUnauthorized();
    }

    // =====================================================
    // 7. 회원 ID가 숫자가 아니면 401
    // =====================================================

    @Test
    void invalidMemberId_shouldReturn401()
            throws Exception {

        // given
        request.addHeader(
                "Authorization",
                "Bearer invalid-id"
        );

        Claims claims = claims("abc", "test@test.com");

        when(jwtService.extractClaims("invalid-id"))
                .thenReturn(claims);

        // when
        jwtAuthenticationFilter.doFilter(
                request,
                response,
                filterChain
        );

        // then
        assertUnauthorized();
    }

    // =====================================================
    // 8. 탈퇴한 회원의 JWT는 401
    // =====================================================

    @Test
    void deletedMember_shouldReturn401()
            throws Exception {

        // given
        request.addHeader(
                "Authorization",
                "Bearer deleted-member"
        );

        Claims claims = claims("1", "test@test.com");

        when(jwtService.extractClaims("deleted-member"))
                .thenReturn(claims);

        // DB에 회원이 존재하지 않음
        when(memberRepository.findById(1L))
                .thenReturn(Optional.empty());

        // when
        jwtAuthenticationFilter.doFilter(
                request,
                response,
                filterChain
        );

        // then
        assertUnauthorized();

        verify(memberRepository).findById(1L);
    }

    // =====================================================
    // 9. JWT 이메일과 DB 이메일이 다르면 401
    // =====================================================

    @Test
    void emailMismatch_shouldReturn401()
            throws Exception {

        // given
        request.addHeader(
                "Authorization",
                "Bearer mismatch-token"
        );

        Claims claims = claims("1", "wrong@test.com");

        Member member = mock(Member.class);

        when(jwtService.extractClaims("mismatch-token"))
                .thenReturn(claims);

        when(memberRepository.findById(1L))
                .thenReturn(Optional.of(member));

        when(member.getEmail())
                .thenReturn("real@test.com");

        // when
        jwtAuthenticationFilter.doFilter(
                request,
                response,
                filterChain
        );

        // then
        assertUnauthorized();
    }

    // =====================================================
    // 10. 빈 Bearer 토큰은 401
    // =====================================================

    @Test
    void emptyBearerToken_shouldReturn401()
            throws Exception {

        // given
        request.addHeader(
                "Authorization",
                "Bearer "
        );

        // when
        jwtAuthenticationFilter.doFilter(
                request,
                response,
                filterChain
        );

        // then
        assertUnauthorized();

        verifyNoInteractions(jwtService, memberRepository);
    }

    // =====================================================
    // 11. 빈 Authorization 헤더는 다음 필터로 전달
    // =====================================================

    @Test
    void blankAuthorizationHeader_shouldContinueFilterChain()
            throws Exception {

        // given
        request.addHeader(
                "Authorization",
                "   "
        );

        // when
        jwtAuthenticationFilter.doFilter(
                request,
                response,
                filterChain
        );

        // then
        verify(filterChain).doFilter(request, response);

        verifyNoInteractions(jwtService, memberRepository);
    }

    // =====================================================
    // 인증 실패 공통 검증
    // =====================================================

    private void assertUnauthorized() throws Exception {

        // HTTP 401 확인
        assertEquals(401, response.getStatus());

        // 공통 오류 메시지 확인
        assertTrue(
                response.getContentAsString()
                        .contains("유효하지 않거나 만료된 토큰입니다.")
        );

        // 인증 정보가 저장되지 않았는지 확인
        assertNull(
                SecurityContextHolder.getContext()
                        .getAuthentication()
        );

        // 인증 실패 시 다음 필터로 진행하지 않아야 함
        verifyNoInteractions(filterChain);
    }

    // 정상 토큰과 DB 회원을 준비한다.
    private void stubValidMember() {
        Claims validClaims = claims("1", "test@test.com");
        when(jwtService.extractClaims("valid-token")).thenReturn(validClaims);
        Member member = mock(Member.class);
        when(member.getId()).thenReturn(1L);
        when(member.getEmail()).thenReturn("test@test.com");
        when(memberRepository.findById(1L)).thenReturn(Optional.of(member));
    }

    // 인증 성공 및 다음 필터 실행을 검증한다.
    private void assertValidHeader(String header) throws Exception {
        request.addHeader("Authorization", header);
        stubValidMember();
        jwtAuthenticationFilter.doFilter(request, response, filterChain);
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        assertNotNull(authentication);
        assertTrue(authentication.isAuthenticated());
        assertEquals("test@test.com", authentication.getName());
        assertEquals(1L, authentication.getDetails());
        assertEquals(200, response.getStatus());
        verify(filterChain).doFilter(request, response);
    }

    // 잘못된 Claims는 DB 조회 이전에 차단되어야 한다.
    private void assertInvalidClaims(String id, String email) throws Exception {
        request.addHeader("Authorization", "Bearer invalid-token");
        Claims invalidClaims = claims(id, email);
        when(jwtService.extractClaims("invalid-token")).thenReturn(invalidClaims);
        jwtAuthenticationFilter.doFilter(request, response, filterChain);
        assertUnauthorized();
        verifyNoInteractions(memberRepository);
    }

    // DB 장애는 인증 실패로 변환하지 않는다.
    private void assertDatabaseFailure(RuntimeException failure) throws Exception {
        request.addHeader("Authorization", "Bearer valid-token");
        Claims validClaims = claims("1", "test@test.com");
        when(jwtService.extractClaims("valid-token")).thenReturn(validClaims);
        when(memberRepository.findById(1L)).thenThrow(failure);
        assertSame(failure, assertThrows(RuntimeException.class,
                () -> jwtAuthenticationFilter.doFilter(request, response, filterChain)));
        assertNotEquals(401, response.getStatus());
        assertNull(SecurityContextHolder.getContext().getAuthentication());
        verifyNoInteractions(filterChain);
    }

    // 기존 인증 정보를 설정하여 실패 시 제거되는지 확인한다.
    private SecurityContext existingContext() {
        SecurityContext context = SecurityContextHolder.createEmptyContext();
        context.setAuthentication(new UsernamePasswordAuthenticationToken(
                "previous@test.com", null, java.util.List.of()));
        SecurityContextHolder.setContext(context);
        return context;
    }

    // 12. 소문자 인증 방식 허용
    @Test
    void lowercaseBearer_shouldAuthenticate() throws Exception {
        assertValidHeader("bearer valid-token");
    }

    // 13. 대문자 인증 방식 허용
    @Test
    void uppercaseBearer_shouldAuthenticate() throws Exception {
        assertValidHeader("BEARER valid-token");
    }

    // 14. 토큰 앞뒤 공백 제거
    @Test
    void tokenWhitespace_shouldAuthenticate() throws Exception {
        assertValidHeader("Bearer   valid-token  ");
    }

    // 15. 잘못된 회원 정보 차단
    @Test
    void zeroMemberId_shouldReturn401() throws Exception {
        assertInvalidClaims("0", "test@test.com");
    }

    // 16. 잘못된 회원 정보 차단
    @Test
    void negativeMemberId_shouldReturn401() throws Exception {
        assertInvalidClaims("-1", "test@test.com");
    }

    // 17. 잘못된 회원 정보 차단
    @Test
    void overflowMemberId_shouldReturn401() throws Exception {
        assertInvalidClaims("9223372036854775808", "test@test.com");
    }

    // 18. 잘못된 회원 정보 차단
    @Test
    void blankMemberId_shouldReturn401() throws Exception {
        assertInvalidClaims("   ", "test@test.com");
    }

    // 19. 잘못된 회원 정보 차단
    @Test
    void blankEmail_shouldReturn401() throws Exception {
        assertInvalidClaims("1", "   ");
    }

    // 20. JWT 라이브러리 예외 차단
    @Test
    void jwtException_shouldReturn401() throws Exception {
        request.addHeader("Authorization", "Bearer invalid-token");
        when(jwtService.extractClaims("invalid-token")).thenThrow(new JwtException("Invalid JWT"));
        jwtAuthenticationFilter.doFilter(request, response, filterChain);
        assertUnauthorized();
        verifyNoInteractions(memberRepository);
    }

    // 21. DB 장애 예외 전파
    @Test
    void databaseFailure_shouldPropagate() throws Exception {
        assertDatabaseFailure(new DataAccessResourceFailureException("DB unavailable"));
    }

    // 22. DB 영역 IllegalArgumentException 전파
    @Test
    void databaseIllegalArgument_shouldPropagate() throws Exception {
        assertDatabaseFailure(new IllegalArgumentException("Repository failure"));
    }

    // 23. 기존 Context를 변경하지 않고 새 Context 등록
    @Test
    void validToken_shouldCreateNewContext() throws Exception {
        SecurityContext previous = existingContext();
        assertValidHeader("Bearer valid-token");
        assertNotSame(previous, SecurityContextHolder.getContext());
        assertEquals("previous@test.com", previous.getAuthentication().getName());
    }

    // 24. 잘못된 헤더에서 기존 인증 제거
    @Test
    void invalidHeader_shouldClearContext() throws Exception {
        existingContext();
        request.addHeader("Authorization", "Basic invalid");
        jwtAuthenticationFilter.doFilter(request, response, filterChain);
        assertUnauthorized();
        verifyNoInteractions(jwtService, memberRepository);
    }

    // 25. 잘못된 JWT에서 기존 인증 제거
    @Test
    void invalidJwt_shouldClearContext() throws Exception {
        existingContext();
        request.addHeader("Authorization", "Bearer invalid-token");
        when(jwtService.extractClaims("invalid-token")).thenThrow(new JwtException("Invalid JWT"));
        jwtAuthenticationFilter.doFilter(request, response, filterChain);
        assertUnauthorized();
        verifyNoInteractions(memberRepository);
    }
}
