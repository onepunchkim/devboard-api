package com.example.devboard;

import com.example.devboard.entity.Member;
import com.example.devboard.entity.Post;
import com.example.devboard.repository.MemberRepository;
import com.example.devboard.repository.PostRepository;
import com.example.devboard.service.JwtService;

import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.io.Decoders;
import io.jsonwebtoken.security.Keys;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;

import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;

import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import javax.crypto.SecretKey;

import java.util.Arrays;
import java.util.Date;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
class JwtAuthenticationIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private MemberRepository memberRepository;

    @Autowired
    private PostRepository postRepository;

    @Autowired
    private JwtService jwtService;

    @Autowired
    private PasswordEncoder passwordEncoder;

    // 실제 테스트 프로필에 설정된 JWT 비밀 키
    @Value("${jwt.secret}")
    private String jwtSecret;

    private Member writer;
    private Member anotherMember;

    private Long postId;

    private String writerToken;
    private String anotherMemberToken;

    // =====================================================
    // 테스트 데이터 준비
    // =====================================================

    @BeforeEach
    void setUp() {

        // 게시글 작성자 생성
        writer = new Member(
                "writer@test.com",
                passwordEncoder.encode("password123"),
                "작성자"
        );

        writer = memberRepository.saveAndFlush(writer);

        // 다른 회원 생성
        anotherMember = new Member(
                "another@test.com",
                passwordEncoder.encode("password123"),
                "다른회원"
        );

        anotherMember = memberRepository.saveAndFlush(
                anotherMember
        );

        // 작성자 명의의 게시글 생성
        Post post = new Post(
                "JWT 테스트 게시글",
                "JWT 인증 테스트 내용",
                writer
        );

        post = postRepository.saveAndFlush(post);

        postId = post.getId();

        // 실제 JwtService를 사용하여 JWT 발급
        writerToken = jwtService.generateToken(
                writer.getId(),
                writer.getEmail()
        );

        anotherMemberToken = jwtService.generateToken(
                anotherMember.getId(),
                anotherMember.getEmail()
        );
    }

    // =====================================================
    // 공통 메서드
    // =====================================================

    // JWT Authorization 헤더 생성
    private String bearerToken(String token) {
        return "Bearer " + token;
    }

    // 잘못된 서명으로 JWT 생성
    private String createInvalidToken() {

        byte[] wrongKeyBytes = new byte[64];

        Arrays.fill(wrongKeyBytes, (byte) 1);

        SecretKey wrongKey = Keys.hmacShaKeyFor(
                wrongKeyBytes
        );

        return Jwts.builder()
                .subject(String.valueOf(writer.getId()))
                .claim("email", writer.getEmail())
                .issuedAt(new Date())
                .expiration(
                        new Date(System.currentTimeMillis() + 60000)
                )
                .signWith(wrongKey)
                .compact();
    }

    // 이미 만료된 JWT 생성
    private String createExpiredToken() {

        byte[] keyBytes = Decoders.BASE64.decode(jwtSecret);

        SecretKey secretKey = Keys.hmacShaKeyFor(keyBytes);

        Date now = new Date();

        return Jwts.builder()
                .subject(String.valueOf(writer.getId()))
                .claim("email", writer.getEmail())
                .issuedAt(
                        new Date(now.getTime() - 120000)
                )
                .expiration(
                        new Date(now.getTime() - 60000)
                )
                .signWith(secretKey)
                .compact();
    }

    // 존재하지 않는 회원의 JWT 생성
    private String createNonexistentMemberToken() {

        return jwtService.generateToken(
                Long.MAX_VALUE,
                "notfound@test.com"
        );
    }

    // =====================================================
    // 1. JWT가 없는 요청은 401
    // =====================================================

    @Test
    void noTokenReturns401() throws Exception {

        String requestBody = """
                {
                    "title": "새 게시글",
                    "content": "게시글 내용"
                }
                """;

        mockMvc.perform(post("/api/posts")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(requestBody))
                .andExpect(status().isUnauthorized());
    }

    // =====================================================
    // 2. 잘못된 JWT는 401
    // =====================================================

    @Test
    void invalidTokenReturns401() throws Exception {

        String invalidToken = createInvalidToken();

        mockMvc.perform(post("/api/posts")
                        .header(
                                "Authorization",
                                bearerToken(invalidToken)
                        )
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                    "title": "새 게시글",
                                    "content": "게시글 내용"
                                }
                                """))
                .andExpect(status().isUnauthorized());
    }

    // =====================================================
    // 3. 만료된 JWT는 401
    // =====================================================

    @Test
    void expiredTokenReturns401() throws Exception {

        String expiredToken = createExpiredToken();

        mockMvc.perform(post("/api/posts")
                        .header(
                                "Authorization",
                                bearerToken(expiredToken)
                        )
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                    "title": "새 게시글",
                                    "content": "게시글 내용"
                                }
                                """))
                .andExpect(status().isUnauthorized());
    }

    // =====================================================
    // 4. 존재하지 않는 회원의 JWT는 401
    // =====================================================

    @Test
    void nonexistentMemberTokenReturns401() throws Exception {

        String token = createNonexistentMemberToken();

        mockMvc.perform(get("/api/posts")
                        .header(
                                "Authorization",
                                bearerToken(token)
                        ))
                .andExpect(status().isUnauthorized());
    }

    // =====================================================
    // 5. 정상 JWT로 게시글 작성
    // =====================================================

    @Test
    void validTokenCanCreatePost() throws Exception {

        String requestBody = """
                {
                    "title": "JWT 테스트 게시글",
                    "content": "정상적인 JWT 인증 테스트"
                }
                """;

        mockMvc.perform(post("/api/posts")
                        .header(
                                "Authorization",
                                bearerToken(writerToken)
                        )
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(requestBody))
                .andExpect(status().isOk());
    }

    // =====================================================
    // 6. 정상 JWT로 게시글 조회
    // =====================================================

    @Test
    void validTokenCanGetPost() throws Exception {

        mockMvc.perform(get("/api/posts/{id}", postId)
                        .header(
                                "Authorization",
                                bearerToken(writerToken)
                        ))
                .andExpect(status().isOk());
    }

    // =====================================================
    // 7. 다른 회원의 게시글 수정 거부
    // =====================================================

    @Test
    void anotherMemberCannotUpdatePost() throws Exception {

        String requestBody = """
                {
                    "title": "수정 시도",
                    "content": "다른 회원의 게시글 수정 시도"
                }
                """;

        mockMvc.perform(put("/api/posts/{id}", postId)
                        .header(
                                "Authorization",
                                bearerToken(anotherMemberToken)
                        )
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(requestBody))
                .andExpect(status().isForbidden());
    }

    // =====================================================
    // 8. 다른 회원의 게시글 삭제 거부
    // =====================================================

    @Test
    void anotherMemberCannotDeletePost() throws Exception {

        mockMvc.perform(delete("/api/posts/{id}", postId)
                        .header(
                                "Authorization",
                                bearerToken(anotherMemberToken)
                        ))
                .andExpect(status().isForbidden());
    }

    // =====================================================
    // 9. Bearer 형식이 아닌 인증 헤더 거부
    // =====================================================

    @Test
    void malformedAuthorizationHeaderReturns401()
            throws Exception {

        mockMvc.perform(get("/api/posts")
                        .header(
                                "Authorization",
                                "Basic invalid"
                        ))
                .andExpect(status().isUnauthorized());
    }

    // =====================================================
    // 10. 빈 Bearer 토큰 거부
    // =====================================================

    @Test
    void emptyBearerTokenReturns401() throws Exception {

        mockMvc.perform(get("/api/posts")
                        .header(
                                "Authorization",
                                "Bearer "
                        ))
                .andExpect(status().isUnauthorized());
    }

    // =====================================================
    // 11. JWT 이메일과 실제 회원 이메일 불일치
    // =====================================================

    @Test
    void mismatchedEmailReturns401() throws Exception {

        // 실제 회원 ID를 사용하지만 이메일은 다르게 설정
        String token = jwtService.generateToken(
                writer.getId(),
                "wrong@test.com"
        );

        mockMvc.perform(get("/api/posts")
                        .header(
                                "Authorization",
                                bearerToken(token)
                        ))
                .andExpect(status().isUnauthorized());
    }

    // =====================================================
    // 12. 회원가입 API는 JWT 없이 접근 가능
    // =====================================================

    @Test
    void signupWithoutTokenDoesNotRequireAuthentication()
            throws Exception {

        // 잘못된 회원가입 요청을 보내 인증 차단 여부 확인
        mockMvc.perform(post("/api/members/signup")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isBadRequest());
    }
    // =====================================================
    // 추가 테스트 공통 메서드
    // =====================================================

    // 실제 서명 키를 사용하여 비정상 Claims를 가진 JWT를 생성한다.
    private String createSignedToken(String subject, String email) {
        SecretKey key = Keys.hmacShaKeyFor(Decoders.BASE64.decode(jwtSecret));
        var builder = Jwts.builder()
                .issuedAt(new Date())
                .expiration(new Date(System.currentTimeMillis() + 60000));
        if (subject != null) {
            builder.subject(subject);
        }
        if (email != null) {
            builder.claim("email", email);
        }
        return builder.signWith(key).compact();
    }

    // 잘못된 Claims가 포함된 JWT는 인증에 실패해야 한다.
    private void assertInvalidClaims(String subject, String email) throws Exception {
        mockMvc.perform(get("/api/posts/{id}", postId)
                        .header("Authorization", bearerToken(createSignedToken(subject, email))))
                .andExpect(status().isUnauthorized());
    }

    // 정상 인증 헤더를 사용하면 게시글 조회에 성공해야 한다.
    private void assertValidHeader(String header) throws Exception {
        mockMvc.perform(get("/api/posts/{id}", postId)
                        .header("Authorization", header))
                .andExpect(status().isOk());
    }

    // 13. 소문자 bearer 인증 허용
    @Test
    void lowercaseBearerReturns200() throws Exception {
        assertValidHeader("bearer " + writerToken);
    }

    // 14. 대문자 BEARER 인증 허용
    @Test
    void uppercaseBearerReturns200() throws Exception {
        assertValidHeader("BEARER " + writerToken);
    }

    // 15. JWT 앞뒤 공백 제거 후 인증
    @Test
    void tokenWithWhitespaceReturns200() throws Exception {
        assertValidHeader("Bearer   " + writerToken + "  ");
    }

    // 16. 회원 ID가 0인 JWT 거부
    @Test
    void zeroMemberIdReturns401() throws Exception {
        assertInvalidClaims("0", writer.getEmail());
    }

    // 17. 회원 ID가 음수인 JWT 거부
    @Test
    void negativeMemberIdReturns401() throws Exception {
        assertInvalidClaims("-1", writer.getEmail());
    }

    // 18. Long 범위를 초과한 회원 ID 거부
    @Test
    void overflowingMemberIdReturns401() throws Exception {
        assertInvalidClaims("9223372036854775808", writer.getEmail());
    }

    // 19. 회원 ID가 누락된 JWT 거부
    @Test
    void missingSubjectReturns401() throws Exception {
        assertInvalidClaims(null, writer.getEmail());
    }

    // 20. 이메일이 누락된 JWT 거부
    @Test
    void missingEmailReturns401() throws Exception {
        assertInvalidClaims(writer.getId().toString(), null);
    }

    // 21. 실제 회원 삭제 이후 기존 JWT 거부
    @Test
    void deletedMemberTokenReturns401() throws Exception {
        // 게시글이나 채팅방이 없는 다른 회원을 사용한다.
        assertValidHeader(bearerToken(anotherMemberToken));
        memberRepository.delete(anotherMember);
        memberRepository.flush();

        // 동일한 JWT라도 회원이 삭제되면 접근할 수 없다.
        mockMvc.perform(get("/api/posts/{id}", postId)
                        .header("Authorization", bearerToken(anotherMemberToken)))
                .andExpect(status().isUnauthorized());
    }

    // 22. 비인증 채팅방 목록 조회 차단
    @Test
    void chatRoomsWithoutTokenReturns401() throws Exception {
        mockMvc.perform(get("/api/chat/rooms"))
                .andExpect(status().isUnauthorized());
    }

    // 23. 정상 JWT로 채팅방 목록 조회
    @Test
    void chatRoomsWithTokenReturns200() throws Exception {
        mockMvc.perform(get("/api/chat/rooms")
                        .header("Authorization", bearerToken(writerToken)))
                .andExpect(status().isOk());
    }

    // 24. 비인증 채팅 이미지 저장 경로 직접 접근 차단
    @Test
    void directChatImageWithoutTokenReturns401() throws Exception {
        mockMvc.perform(get("/uploads/chat/test.png"))
                .andExpect(status().isUnauthorized());
    }

    // 25. 정상 JWT가 있어도 채팅 이미지 저장 경로 직접 접근 차단
    @Test
    void directChatImageWithTokenReturns403() throws Exception {
        mockMvc.perform(get("/uploads/chat/test.png")
                        .header("Authorization", bearerToken(writerToken)))
                .andExpect(status().isForbidden());
    }

    // 26. Swagger API 문서 공개 접근 확인
    @Test
    void swaggerWithoutTokenReturns200() throws Exception {
        mockMvc.perform(get("/v3/api-docs"))
                .andExpect(status().isOk());
    }

    // 27. JWT 없이 정상 로그인 가능
    @Test
    void loginWithoutTokenReturns200() throws Exception {
        mockMvc.perform(post("/api/members/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                    "email": "writer@test.com",
                                    "password": "password123"
                                }
                                """))
                .andExpect(status().isOk());
    }

    // 28. 잘못된 JWT의 기존 JSON 응답 형식 유지 확인
    @Test
    void invalidTokenReturnsExpectedJson() throws Exception {
        mockMvc.perform(get("/api/posts/{id}", postId)
                        .header("Authorization", bearerToken(createInvalidToken())))
                .andExpect(status().isUnauthorized())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.status").value(401))
                .andExpect(jsonPath("$.message").value("유효하지 않거나 만료된 토큰입니다."));
    }

    // 29. 인증 정보가 다음 비인증 요청에 남지 않는지 확인
    @Test
    void authenticationDoesNotLeakToNextRequest() throws Exception {
        assertValidHeader(bearerToken(writerToken));
        mockMvc.perform(get("/api/posts/{id}", postId))
                .andExpect(status().isUnauthorized());
    }
}
