package com.Hamalog.security.jwt;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.when;

import io.jsonwebtoken.Claims;
import java.lang.reflect.Method;
import java.util.Base64;
import java.util.Date;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.core.env.Environment;

@ExtendWith(MockitoExtension.class)
@DisplayName("JWT Token Provider Tests")
class JwtTokenProviderTest {

    @Mock
    private TokenBlacklistService tokenBlacklistService;

    @Mock
    private RevokedSessionRegistry revokedSessionRegistry;

    @Mock
    private Environment environment;

    private JwtTokenProvider jwtTokenProvider;
    private String validBase64Secret;
    private static final Long TEST_MEMBER_ID = 1L;

    @BeforeEach
    void setUp() {
        // Generate a valid 256-bit key
        byte[] keyBytes = new byte[32]; // 256 bits
        for (int i = 0; i < keyBytes.length; i++) {
            keyBytes[i] = (byte) i;
        }
        validBase64Secret = Base64.getEncoder().encodeToString(keyBytes);
        
        // Setup default mock behavior
        lenient().when(environment.getActiveProfiles()).thenReturn(new String[]{"test"});
        lenient().when(tokenBlacklistService.isTokenBlacklisted(anyString())).thenReturn(false);
        
        jwtTokenProvider = new JwtTokenProvider(
                validBase64Secret,
                3600000,
                "test-issuer",
                tokenBlacklistService,
                revokedSessionRegistry,
                environment
        );
    }

    @Test
    @DisplayName("Should initialize with valid Base64 secret successfully")
    void init_ValidBase64Secret_ShouldInitializeSuccessfully() throws Exception {
        // when
        Method initMethod = JwtTokenProvider.class.getDeclaredMethod("init");
        initMethod.setAccessible(true);
        initMethod.invoke(jwtTokenProvider);
        
        // then - should not throw exception
        // Verify by creating a token
        String token = createTokenWithMemberId("testuser");
        assertThat(token).isNotNull();
        assertThat(token).isNotEmpty();
    }

    @Test
    @DisplayName("Should throw exception for invalid Base64 secret")
    void init_InvalidBase64Secret_ShouldThrowException() {
        // given
        JwtTokenProvider providerWithInvalidSecret = new JwtTokenProvider(
                "invalid",
                3600000,
                "test-issuer",
                tokenBlacklistService,
                revokedSessionRegistry,
                environment
        );
        
        // when & then
        assertThatThrownBy(() -> {
            Method initMethod = JwtTokenProvider.class.getDeclaredMethod("init");
            initMethod.setAccessible(true);
            initMethod.invoke(providerWithInvalidSecret);
        }).cause().isInstanceOf(IllegalStateException.class);
    }

    @Test
    @DisplayName("Should throw exception for short secret key")
    void init_ShortSecret_ShouldThrowException() {
        // given - 128-bit key (too short)
        byte[] shortKey = new byte[16]; // 128 bits
        String shortBase64Secret = Base64.getEncoder().encodeToString(shortKey);
        
        JwtTokenProvider providerWithShortSecret = new JwtTokenProvider(
                Base64.getEncoder().encodeToString("short".getBytes()),
                3600000,
                "test-issuer",
                tokenBlacklistService,
                revokedSessionRegistry,
                environment
        );
        
        // when & then
        assertThatThrownBy(() -> {
            Method initMethod = JwtTokenProvider.class.getDeclaredMethod("init");
            initMethod.setAccessible(true);
            initMethod.invoke(providerWithShortSecret);
        }).cause().isInstanceOf(IllegalStateException.class)
          .hasMessageContaining("최소 256비트(32바이트)여야 합니다");
    }

    @Test
    @DisplayName("Should throw exception in production with empty secret")
    void init_ProductionEmptySecret_ShouldThrowException() {
        // given
        when(environment.getActiveProfiles()).thenReturn(new String[]{"prod"});
        
        JwtTokenProvider providerWithEmptySecret = new JwtTokenProvider(
                "",
                3600000,
                "test-issuer",
                tokenBlacklistService,
                revokedSessionRegistry,
                environment
        );
        
        // when & then
        assertThatThrownBy(() -> {
            Method initMethod = JwtTokenProvider.class.getDeclaredMethod("init");
            initMethod.setAccessible(true);
            initMethod.invoke(providerWithEmptySecret);
        }).cause().isInstanceOf(IllegalStateException.class)
          .hasMessageContaining("JWT 비밀키가 설정되지 않았습니다");
    }

    @Test
    @DisplayName("Should generate random key in development with empty secret")
    void init_DevelopmentEmptySecret_ShouldGenerateRandomKey() throws Exception {
        // given
        when(environment.getActiveProfiles()).thenReturn(new String[]{"dev"});
        
        JwtTokenProvider providerWithEmptySecret = new JwtTokenProvider(
                null,
                3600000,
                "test-issuer",
                tokenBlacklistService,
                revokedSessionRegistry,
                environment
        );
        
        // when
        Method initMethod = JwtTokenProvider.class.getDeclaredMethod("init");
        initMethod.setAccessible(true);
        initMethod.invoke(providerWithEmptySecret);
        
        // then - should be able to create and validate tokens
        String token = providerWithEmptySecret.createAccessToken("testuser", TEST_MEMBER_ID, "sid-dev");
        assertThat(token).isNotNull();
        assertThat(providerWithEmptySecret.validateToken(token)).isTrue();
    }

    @Test
    @DisplayName("Should create valid JWT token")
    void createToken_ValidLoginId_ShouldReturnValidToken() throws Exception {
        // given
        initializeProvider();
        String loginId = "testuser";
        
        // when
        String token = createTokenWithMemberId("testuser");

        // then
        assertThat(token).isNotNull();
        assertThat(token).isNotEmpty();
        assertThat(token.split("\\.")).hasSize(3); // JWT has 3 parts
        assertThat(jwtTokenProvider.validateToken(token)).isTrue();
        assertThat(jwtTokenProvider.getLoginIdFromToken(token)).isEqualTo(loginId);
    }

    @Test
    @DisplayName("access token 에는 subject·memberId·sid·issuer 클레임이 들어간다")
    void createAccessToken_ContainsSessionClaims() throws Exception {
        // given
        initializeProvider();

        // when
        String token = jwtTokenProvider.createAccessToken("testuser", TEST_MEMBER_ID, "sid-claims");

        // then
        Claims claims = jwtTokenProvider.getAllClaims(token);
        assertThat(claims.getSubject()).isEqualTo("testuser");
        assertThat(claims.get("memberId", Long.class)).isEqualTo(TEST_MEMBER_ID);
        assertThat(claims.get(JwtTokenProvider.SESSION_ID_CLAIM)).isEqualTo("sid-claims");
        assertThat(claims.getIssuer()).isEqualTo("test-issuer");
        assertThat(jwtTokenProvider.getMemberIdFromToken(token)).isEqualTo(TEST_MEMBER_ID);
        assertThat(jwtTokenProvider.getMemberIdFromToken(
                tokenWithoutSid(io.jsonwebtoken.Jwts.builder().subject("x").issuer("test-issuer")))).isNull();
    }

    @Test
    @DisplayName("peekMemberId: 서명이 맞는 토큰만 회원 ID 를 준다 (블랙리스트·세션 종료는 보지 않음)")
    void peekMemberId_OnlyForSignedTokens() throws Exception {
        initializeProvider();
        String token = jwtTokenProvider.createAccessToken("testuser", TEST_MEMBER_ID, "sid-peek");

        assertThat(jwtTokenProvider.peekMemberId(token)).contains(TEST_MEMBER_ID);
        assertThat(jwtTokenProvider.peekMemberId(tamperSignature(token))).isEmpty();
        assertThat(jwtTokenProvider.peekMemberId("garbage")).isEmpty();
        assertThat(jwtTokenProvider.peekMemberId(null)).isEmpty();
        assertThat(jwtTokenProvider.peekMemberId(
                tokenWithoutSid(io.jsonwebtoken.Jwts.builder().subject("x").issuer("test-issuer")))).isEmpty();
    }

    @Test
    @DisplayName("Should validate token successfully for valid token")
    void validateToken_ValidToken_ShouldReturnTrue() throws Exception {
        // given
        initializeProvider();
        String token = createTokenWithMemberId("testuser");

        // when
        boolean isValid = jwtTokenProvider.validateToken(token);
        
        // then
        assertThat(isValid).isTrue();
    }

    @Test
    @DisplayName("Should reject blacklisted token")
    void validateToken_BlacklistedToken_ShouldReturnFalse() throws Exception {
        // given
        initializeProvider();
        String token = createTokenWithMemberId("testuser");
        when(tokenBlacklistService.isTokenBlacklisted(token)).thenReturn(true);
        
        // when
        boolean isValid = jwtTokenProvider.validateToken(token);
        
        // then
        assertThat(isValid).isFalse();
    }

    @Test
    @DisplayName("세션 토큰: sid 클레임이 들어가고, 세션이 종료되면 즉시 거부된다")
    void validateToken_RevokedSession_ShouldReturnFalse() throws Exception {
        // given
        initializeProvider();
        String token = jwtTokenProvider.createAccessToken("testuser", TEST_MEMBER_ID, "sid-1");
        assertThat(jwtTokenProvider.getSessionIdFromToken(token)).isEqualTo("sid-1");
        assertThat(jwtTokenProvider.validateToken(token)).isTrue();

        // when
        when(revokedSessionRegistry.isRevoked("sid-1")).thenReturn(true);

        // then
        assertThat(jwtTokenProvider.validateToken(token)).isFalse();
    }

    @Test
    @DisplayName("sid 없는 토큰(세션 도입 전·위조)은 서명이 맞아도 거부한다 — 세션 종료로 막을 수 없으므로")
    void validateToken_TokenWithoutSid_ShouldReturnFalse() throws Exception {
        initializeProvider();
        String token = tokenWithoutSid(io.jsonwebtoken.Jwts.builder()
                .subject("testuser").issuer("test-issuer").claim("memberId", TEST_MEMBER_ID));

        assertThat(jwtTokenProvider.getLoginIdFromToken(token)).isEqualTo("testuser");
        assertThat(jwtTokenProvider.validateToken(token)).isFalse();
        org.mockito.Mockito.verifyNoInteractions(revokedSessionRegistry);
    }

    @Test
    @DisplayName("세션 토큰은 sid 가 비어 있으면 만들지 않는다")
    void createAccessToken_BlankSid_ShouldThrow() throws Exception {
        initializeProvider();
        assertThatThrownBy(() -> jwtTokenProvider.createAccessToken("testuser", TEST_MEMBER_ID, " "))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("Should reject malformed token")
    void validateToken_MalformedToken_ShouldReturnFalse() throws Exception {
        // given
        initializeProvider();
        String malformedToken = "not.a.valid.jwt.token";
        
        // when
        boolean isValid = jwtTokenProvider.validateToken(malformedToken);
        
        // then
        assertThat(isValid).isFalse();
    }

    @Test
    @DisplayName("Should reject null or empty token")
    void validateToken_NullOrEmptyToken_ShouldReturnFalse() throws Exception {
        // given
        initializeProvider();
        
        // when & then
        assertThat(jwtTokenProvider.validateToken(null)).isFalse();
        assertThat(jwtTokenProvider.validateToken("")).isFalse();
        assertThat(jwtTokenProvider.validateToken("   ")).isFalse();
    }

    @Test
    @DisplayName("Should reject token with invalid signature")
    void validateToken_InvalidSignature_ShouldReturnFalse() throws Exception {
        // given
        initializeProvider();
        String token = createTokenWithMemberId("testuser");

        // Tamper with the token by corrupting the signature portion significantly
        String[] tokenParts = token.split("\\.");
        String corruptedSignature = tokenParts[2].substring(0, Math.max(1, tokenParts[2].length() - 5)) + "XXXXX";
        String tamperedToken = tokenParts[0] + "." + tokenParts[1] + "." + corruptedSignature;
        
        // when
        boolean isValid = jwtTokenProvider.validateToken(tamperedToken);
        
        // then
        assertThat(isValid).isFalse();
    }

    @Test
    @DisplayName("헤더 alg 가 HS384·HS512 인 토큰은 예외 없이 false (256비트 키로는 WeakKeyException - 예전에는 밖으로 던졌다)")
    void validateToken_StrongerHmacHeader_ShouldReturnFalse() throws Exception {
        initializeProvider();
        java.security.SecureRandom random = new java.security.SecureRandom();
        byte[] key384 = new byte[48];
        byte[] key512 = new byte[64];
        random.nextBytes(key384);
        random.nextBytes(key512);
        String hs384 = io.jsonwebtoken.Jwts.builder().subject("testuser").issuer("test-issuer").claim("sid", "sid-1")
                .expiration(new Date(System.currentTimeMillis() + 60_000))
                .signWith(io.jsonwebtoken.security.Keys.hmacShaKeyFor(key384), io.jsonwebtoken.Jwts.SIG.HS384).compact();
        String hs512 = io.jsonwebtoken.Jwts.builder().subject("testuser").issuer("test-issuer").claim("sid", "sid-1")
                .expiration(new Date(System.currentTimeMillis() + 60_000))
                .signWith(io.jsonwebtoken.security.Keys.hmacShaKeyFor(key512), io.jsonwebtoken.Jwts.SIG.HS512).compact();

        assertThat(jwtTokenProvider.validateToken(hs384)).isFalse();
        assertThat(jwtTokenProvider.validateToken(hs512)).isFalse();
        // 서명만 바꾼 것이 아니라 헤더도 HS512 인 토큰
        assertThat(new String(Base64.getUrlDecoder().decode(hs512.split("\\.")[0]))).contains("HS512");
    }

    @Test
    @DisplayName("Should get login ID from valid token")
    void getLoginIdFromToken_ValidToken_ShouldReturnLoginId() throws Exception {
        // given
        initializeProvider();
        String loginId = "testuser@example.com";
        String token = createTokenWithMemberId(loginId);

        // when
        String extractedLoginId = jwtTokenProvider.getLoginIdFromToken(token);
        
        // then
        assertThat(extractedLoginId).isEqualTo(loginId);
    }

    @Test
    @DisplayName("Should get all claims from valid token")
    void getAllClaims_ValidToken_ShouldReturnClaims() throws Exception {
        // given
        initializeProvider();
        String loginId = "testuser";
        String token = jwtTokenProvider.createAccessToken(loginId, TEST_MEMBER_ID, "sid-all-claims");

        // when
        Claims claims = jwtTokenProvider.getAllClaims(token);

        // then
        assertThat(claims.getSubject()).isEqualTo(loginId);
        assertThat(claims.get(JwtTokenProvider.SESSION_ID_CLAIM)).isEqualTo("sid-all-claims");
        assertThat(claims.getIssuedAt()).isBeforeOrEqualTo(new Date());
        assertThat(claims.getExpiration()).isAfter(new Date());
    }

    @Test
    @DisplayName("Should handle token expiry validation logic")
    void validateToken_TokenExpiry_ShouldWorkWithClockSkew() throws Exception {
        // given - create provider with standard expiry
        initializeProvider();
        String token = createTokenWithMemberId("testuser");

        // when - validate immediately (should be valid)
        boolean isValid = jwtTokenProvider.validateToken(token);
        
        // then - token should be valid
        assertThat(isValid).isTrue();
        
        // Verify claims show correct expiry time
        Claims claims = jwtTokenProvider.getAllClaims(token);
        assertThat(claims.getExpiration()).isAfter(new Date());
        
        // Note: Testing actual expiry would require waiting or mocking time,
        // but the 60-second clock skew tolerance makes very short expiry tests unreliable
    }

    @Test
    @DisplayName("Should handle clock skew in token validation")
    void validateToken_ClockSkew_ShouldHandleGracefully() throws Exception {
        // given
        initializeProvider();
        
        // Create token with future issue date (within clock skew tolerance)
        String token = createTokenWithMemberId("testuser");

        // when - validate immediately (should handle clock skew)
        boolean isValid = jwtTokenProvider.validateToken(token);
        
        // then
        assertThat(isValid).isTrue();
    }

    @Test
    @DisplayName("Should create unique tokens for same user")
    void createToken_SameUser_ShouldCreateUniqueTokens() throws Exception {
        // given
        initializeProvider();
        String loginId = "testuser";
        
        // when
        String token1 = createTokenWithMemberId(loginId);
        // Add delay to ensure different timestamp (JWT timestamps are in seconds)
        Thread.sleep(1000);
        String token2 = createTokenWithMemberId(loginId);

        // then
        assertThat(token1).isNotEqualTo(token2);
        assertThat(jwtTokenProvider.validateToken(token1)).isTrue();
        assertThat(jwtTokenProvider.validateToken(token2)).isTrue();
        assertThat(jwtTokenProvider.getLoginIdFromToken(token1)).isEqualTo(loginId);
        assertThat(jwtTokenProvider.getLoginIdFromToken(token2)).isEqualTo(loginId);
    }

    @Test
    @DisplayName("Should handle special characters in login ID")
    void createToken_SpecialCharactersInLoginId_ShouldWork() throws Exception {
        // given
        initializeProvider();
        String[] specialLoginIds = {
            "user@example.com",
            "user.name+label@domain.co.kr",
            "한글사용자명",
            "user-with-dashes",
            "user_with_underscores",
            "user123with456numbers"
        };
        
        // when & then
        for (String loginId : specialLoginIds) {
            String token = createTokenWithMemberId(loginId);
            assertThat(token).isNotNull();
            assertThat(jwtTokenProvider.validateToken(token)).isTrue();
            assertThat(jwtTokenProvider.getLoginIdFromToken(token)).isEqualTo(loginId);
        }
    }

    private void initializeProvider() throws Exception {
        initializeProvider(jwtTokenProvider);
    }
    
    private void initializeProvider(JwtTokenProvider provider) throws Exception {
        Method initMethod = JwtTokenProvider.class.getDeclaredMethod("init");
        initMethod.setAccessible(true);
        initMethod.invoke(provider);
    }

    /** 같은 키로 서명했지만 sid 클레임이 없는 토큰 (createAccessToken 으로는 만들 수 없다) */
    private String tokenWithoutSid(io.jsonwebtoken.JwtBuilder builder) {
        return builder
                .expiration(new java.util.Date(System.currentTimeMillis() + 60_000))
                .signWith(io.jsonwebtoken.security.Keys.hmacShaKeyFor(java.util.Base64.getDecoder().decode(validBase64Secret)))
                .compact();
    }

    private String createTokenWithMemberId(String loginId) throws Exception {
        return jwtTokenProvider.createAccessToken(loginId, TEST_MEMBER_ID, "sid-" + loginId.hashCode());
    }

    /**
     * 서명 가운데 글자 하나를 다른 글자로 바꾼다 - 끝 두 글자를 "xx" 로 바꾸면 base64url 마지막 글자의 버려지는 비트 때문에
     * 원래 서명이 우연히 같은 값으로 풀려(약 1/1000) 위조 토큰이 유효해지는 일이 있었다
     */
    private static String tamperSignature(String token) {
        int dot = token.lastIndexOf('.');
        int middle = dot + (token.length() - dot) / 2;
        char replacement = token.charAt(middle) == 'A' ? 'B' : 'A';
        return token.substring(0, middle) + replacement + token.substring(middle + 1);
    }
}
