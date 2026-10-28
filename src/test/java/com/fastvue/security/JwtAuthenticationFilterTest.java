package com.fastvue.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.fastvue.infrastructure.tenant.TenantContext;
import com.fastvue.module.tenant.persistence.TenantEntity;
import com.fastvue.module.tenant.persistence.TenantMapper;
import io.jsonwebtoken.Claims;
import jakarta.servlet.FilterChain;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;

/** Regression tests for JWT token-purpose separation. */
@ExtendWith(MockitoExtension.class)
class JwtAuthenticationFilterTest {

    @Mock private JwtTokenProvider jwtTokenProvider;

    @Mock private UserDetailsService userDetailsService;

    @Mock private TenantMapper tenantMapper;

    @Mock private FilterChain filterChain;

    @Mock private Claims claims;

    @Spy
    private tools.jackson.databind.ObjectMapper objectMapper =
            new tools.jackson.databind.ObjectMapper();

    @InjectMocks private JwtAuthenticationFilter filter;

    @AfterEach
    void clearSecurityContext() {
        SecurityContextHolder.clearContext();
        TenantContext.clear();
    }

    @Test
    @DisplayName("Refresh Token 不能建立请求认证")
    void refreshTokenCannotAuthenticateRequest() throws Exception {
        MockHttpServletRequest request = bearerRequest("refresh-token");
        MockHttpServletResponse response = new MockHttpServletResponse();
        when(jwtTokenProvider.parse("refresh-token")).thenReturn(claims);
        when(claims.get("type")).thenReturn("refresh");

        filter.doFilterInternal(request, response, filterChain);

        assertThat(SecurityContextHolder.getContext().getAuthentication()).isNull();
        verifyNoInteractions(userDetailsService);
        assertThat(response.getStatus()).isEqualTo(401);
        verifyNoInteractions(filterChain);
    }

    @Test
    @DisplayName("Access Token 建立请求认证并保留权限")
    void accessTokenAuthenticatesRequest() throws Exception {
        MockHttpServletRequest request = bearerRequest("access-token");
        MockHttpServletResponse response = new MockHttpServletResponse();
        UserDetails user =
                new LoginUser(
                        1L,
                        1L,
                        "admin",
                        "ignored",
                        true,
                        java.util.List.of(),
                        java.util.List.of(
                                new org.springframework.security.core.authority
                                        .SimpleGrantedAuthority("analytics:view")));
        when(jwtTokenProvider.parse("access-token")).thenReturn(claims);
        when(claims.get("type")).thenReturn("access");
        when(claims.getSubject()).thenReturn("1");
        when(claims.get("tenantId", Long.class)).thenReturn(1L);
        when(claims.get("username", String.class)).thenReturn("admin");
        TenantEntity tenant = new TenantEntity();
        tenant.setId(1L);
        tenant.setStatus("active");
        when(tenantMapper.selectById(1L)).thenReturn(tenant);
        when(userDetailsService.loadUserByUsername("admin")).thenReturn(user);

        filter.doFilterInternal(request, response, filterChain);

        assertThat(SecurityContextHolder.getContext().getAuthentication())
                .isNotNull()
                .satisfies(
                        authentication -> {
                            assertThat(authentication.getName()).isEqualTo("admin");
                            assertThat(authentication.getAuthorities())
                                    .extracting("authority")
                                    .containsExactly("analytics:view");
                        });
        verify(filterChain).doFilter(request, response);
        verify(jwtTokenProvider, never()).parse("refresh-token");
    }

    @Test
    @DisplayName("停用租户的 Access Token 不能建立请求认证")
    void disabledTenantCannotAuthenticateRequest() throws Exception {
        MockHttpServletRequest request = bearerRequest("access-token");
        MockHttpServletResponse response = new MockHttpServletResponse();
        TenantEntity tenant = new TenantEntity();
        tenant.setId(9L);
        tenant.setStatus("disabled");
        when(jwtTokenProvider.parse("access-token")).thenReturn(claims);
        when(claims.get("type")).thenReturn("access");
        when(claims.get("tenantId", Long.class)).thenReturn(9L);
        when(tenantMapper.selectById(9L)).thenReturn(tenant);

        filter.doFilterInternal(request, response, filterChain);

        assertThat(SecurityContextHolder.getContext().getAuthentication()).isNull();
        verifyNoInteractions(userDetailsService);
        assertThat(response.getStatus()).isEqualTo(401);
        verifyNoInteractions(filterChain);
    }

    @Test
    @DisplayName("租户用户即使持有同名 admin 角色也不获得跨租户权限")
    void tenantAdminRoleCannotBecomeSystemSuperAdministrator() throws Exception {
        MockHttpServletRequest request = bearerRequest("tenant-access-token");
        MockHttpServletResponse response = new MockHttpServletResponse();
        TenantEntity tenant = new TenantEntity();
        tenant.setId(9L);
        tenant.setStatus("active");
        LoginUser user =
                new LoginUser(
                        7L,
                        9L,
                        "tenant-user",
                        "ignored",
                        true,
                        java.util.List.of("admin"),
                        java.util.List.of());
        when(jwtTokenProvider.parse("tenant-access-token")).thenReturn(claims);
        when(claims.get("type")).thenReturn("access");
        when(claims.get("tenantId", Long.class)).thenReturn(9L);
        when(claims.get("username", String.class)).thenReturn("tenant-user");
        when(claims.getSubject()).thenReturn("7");
        when(tenantMapper.selectById(9L)).thenReturn(tenant);
        when(userDetailsService.loadUserByUsername("tenant-user")).thenReturn(user);
        doAnswer(
                        invocation -> {
                            assertThat(TenantContext.tenantId()).isEqualTo(9L);
                            assertThat(TenantContext.isSuperAdmin()).isFalse();
                            return null;
                        })
                .when(filterChain)
                .doFilter(request, response);

        filter.doFilterInternal(request, response, filterChain);

        assertThat(TenantContext.tenantId()).isNull();
    }

    @Test
    void missingUserClearsTenantBeforePublicHandlerRuns() throws Exception {
        var request = bearerRequest("deleted-user");
        var response = new MockHttpServletResponse();
        when(jwtTokenProvider.parse("deleted-user")).thenReturn(claims);
        when(claims.get("type")).thenReturn("access");
        when(claims.get("tenantId", Long.class)).thenReturn(9L);
        when(claims.get("username", String.class)).thenReturn("gone");
        TenantEntity tenant = new TenantEntity();
        tenant.setId(9L);
        tenant.setStatus("active");
        when(tenantMapper.selectById(9L)).thenReturn(tenant);
        when(userDetailsService.loadUserByUsername("gone"))
                .thenThrow(
                        new org.springframework.security.core.userdetails.UsernameNotFoundException(
                                "gone"));
        filter.doFilterInternal(request, response, filterChain);
        assertThat(response.getStatus()).isEqualTo(401);
        verifyNoInteractions(filterChain);
        assertThat(TenantContext.tenantId()).isNull();
    }

    @Test
    void anonymousDownstreamFailureStillCleansTenant() {
        org.assertj.core.api.Assertions.assertThatThrownBy(
                        () ->
                                filter.doFilterInternal(
                                        new MockHttpServletRequest(),
                                        new MockHttpServletResponse(),
                                        (req, res) -> {
                                            TenantContext.set(9L, false);
                                            throw new jakarta.servlet.ServletException("failure");
                                        }))
                .isInstanceOf(jakarta.servlet.ServletException.class);
        assertThat(TenantContext.tenantId()).isNull();
    }

    @Test
    void authenticationServiceFailureReturns503WithoutRunningTheHandler() throws Exception {
        prepareAccessToken();
        when(userDetailsService.loadUserByUsername("admin"))
                .thenThrow(
                        new org.springframework.security.authentication
                                .InternalAuthenticationServiceException("private backend details"));
        var response = new MockHttpServletResponse();

        filter.doFilterInternal(bearerRequest("access-token"), response, filterChain);

        assertUnavailable(response);
    }

    @Test
    void userDatabaseFailureReturns503WithoutRunningTheHandler() throws Exception {
        prepareAccessToken();
        when(userDetailsService.loadUserByUsername("admin"))
                .thenThrow(
                        new org.springframework.dao.DataAccessResourceFailureException(
                                "private JDBC details"));
        var response = new MockHttpServletResponse();

        filter.doFilterInternal(bearerRequest("access-token"), response, filterChain);

        assertUnavailable(response);
    }

    @Test
    void tenantDatabaseFailureReturns503WithoutRunningTheHandler() throws Exception {
        when(jwtTokenProvider.parse("access-token")).thenReturn(claims);
        when(claims.get("type")).thenReturn("access");
        when(claims.get("tenantId", Long.class)).thenReturn(1L);
        when(tenantMapper.selectById(1L))
                .thenThrow(
                        new org.springframework.dao.DataAccessResourceFailureException(
                                "private JDBC details"));
        var response = new MockHttpServletResponse();

        filter.doFilterInternal(bearerRequest("access-token"), response, filterChain);

        assertUnavailable(response);
        verifyNoInteractions(userDetailsService);
    }

    @Test
    void downstreamDatabaseFailureIsNotReclassifiedAsAuthenticationFailure() {
        var response = new MockHttpServletResponse();
        var failure = new org.springframework.dao.DataAccessResourceFailureException("downstream");

        assertThatThrownBy(
                        () ->
                                filter.doFilterInternal(
                                        new MockHttpServletRequest(),
                                        response,
                                        (req, res) -> {
                                            throw failure;
                                        }))
                .isSameAs(failure);
        assertThat(response.getContentAsByteArray()).isEmpty();
        assertThat(TenantContext.tenantId()).isNull();
    }

    @Test
    void invalidBearerIsRejectedBeforeAnAnonymousPublicHandlerRuns() throws Exception {
        var request = bearerRequest("invalid");
        request.setRequestURI("/api/v1/public/blog");
        when(jwtTokenProvider.parse("invalid"))
                .thenThrow(new io.jsonwebtoken.MalformedJwtException("invalid"));
        var response = new MockHttpServletResponse();
        filter.doFilterInternal(request, response, filterChain);
        assertThat(response.getStatus()).isEqualTo(401);
        assertThat(response.getHeader("WWW-Authenticate")).contains("Bearer", "invalid_token");
        verifyNoInteractions(filterChain);
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(
            strings = {
                "Bearer",
                "Bearer ",
                "Bearer invalid",
                "bearer invalid",
                "bEaReR invalid",
                "Basic abc"
            })
    void malformedAuthorizationCannotReachPublicHandlers(String header) throws Exception {
        var request = new MockHttpServletRequest("GET", "/api/v1/public/blog");
        request.addHeader("Authorization", header);
        org.mockito.Mockito.lenient()
                .when(jwtTokenProvider.parse("invalid"))
                .thenThrow(new io.jsonwebtoken.MalformedJwtException("invalid"));
        var response = new MockHttpServletResponse();
        filter.doFilterInternal(request, response, filterChain);
        assertThat(response.getStatus()).isEqualTo(401);
        verifyNoInteractions(filterChain);
    }

    @Test
    void olderSessionVersionCannotAuthenticate() throws Exception {
        prepareAccessToken();
        when(claims.getSubject()).thenReturn("1");
        var user =
                new LoginUser(
                        1L,
                        1L,
                        "admin",
                        "hash",
                        true,
                        java.util.List.of(),
                        java.util.List.of(),
                        java.util.List.of(),
                        2L);
        when(userDetailsService.loadUserByUsername("admin")).thenReturn(user);
        var response = new MockHttpServletResponse();
        filter.doFilterInternal(bearerRequest("access-token"), response, filterChain);
        assertThat(response.getStatus()).isEqualTo(401);
        verifyNoInteractions(filterChain);
    }

    @Test
    void anonymousPublicRequestContinuesWithoutAuthentication() throws Exception {
        var request = new MockHttpServletRequest("GET", "/api/v1/public/blog");
        var response = new MockHttpServletResponse();
        filter.doFilterInternal(request, response, filterChain);
        verify(filterChain).doFilter(request, response);
        verifyNoInteractions(jwtTokenProvider, userDetailsService, tenantMapper);
    }

    private void prepareAccessToken() {
        when(jwtTokenProvider.parse("access-token")).thenReturn(claims);
        when(claims.get("type")).thenReturn("access");
        when(claims.get("tenantId", Long.class)).thenReturn(1L);
        when(claims.get("username", String.class)).thenReturn("admin");
        var tenant = new TenantEntity();
        tenant.setId(1L);
        tenant.setStatus("active");
        when(tenantMapper.selectById(1L)).thenReturn(tenant);
    }

    private void assertUnavailable(MockHttpServletResponse response) throws Exception {
        assertThat(response.getStatus()).isEqualTo(503);
        assertThat(response.getContentType()).startsWith("application/json");
        assertThat(objectMapper.readTree(response.getContentAsByteArray()).path("code").asInt())
                .isEqualTo(503);
        assertThat(response.getContentAsString()).doesNotContain("private", "JDBC", "backend");
        assertThat(SecurityContextHolder.getContext().getAuthentication()).isNull();
        assertThat(TenantContext.tenantId()).isNull();
        verifyNoInteractions(filterChain);
    }

    private MockHttpServletRequest bearerRequest(String token) {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader("Authorization", "Bearer " + token);
        return request;
    }
}
