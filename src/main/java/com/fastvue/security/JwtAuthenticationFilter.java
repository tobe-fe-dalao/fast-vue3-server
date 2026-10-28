package com.fastvue.security;

import com.fastvue.common.exception.ErrorCode;
import com.fastvue.common.response.ApiResponse;
import com.fastvue.infrastructure.tenant.TenantContext;
import com.fastvue.module.tenant.persistence.TenantEntity;
import com.fastvue.module.tenant.persistence.TenantMapper;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtException;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.time.OffsetDateTime;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataAccessException;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.AuthenticationServiceException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.web.authentication.WebAuthenticationDetailsSource;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;
import tools.jackson.databind.ObjectMapper;

/**
 * JWT 认证过滤器。
 *
 * <p>从 {@code Authorization: Bearer <token>} 中解析 Access Token，校验通过后将
 * 认证信息写入 {@link SecurityContextHolder}，供后续授权判断使用。</p>
 */
@Component
@Slf4j
@RequiredArgsConstructor
public class JwtAuthenticationFilter extends OncePerRequestFilter {

    private final JwtTokenProvider jwtTokenProvider;
    private final UserDetailsService userDetailsService;
    private final TenantMapper tenantMapper;
    private final ObjectMapper objectMapper;

    @Override
    protected void doFilterInternal(
            HttpServletRequest request, HttpServletResponse response, FilterChain filterChain)
            throws ServletException, IOException {

        TenantContext.clear();
        try {
            try {
                if (!authenticate(request)) {
                    SecurityContextHolder.clearContext();
                    TenantContext.clear();
                    response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
                    response.setHeader("WWW-Authenticate", "Bearer error=\"invalid_token\"");
                    response.setContentType(MediaType.APPLICATION_JSON_VALUE);
                    response.setCharacterEncoding("UTF-8");
                    objectMapper.writeValue(
                            response.getWriter(), ApiResponse.error(ErrorCode.UNAUTHORIZED));
                    return;
                }
            } catch (AuthenticationServiceException | DataAccessException ex) {
                SecurityContextHolder.clearContext();
                TenantContext.clear();
                log.error("JWT authentication unavailable ({})", ex.getClass().getSimpleName());
                response.setStatus(HttpServletResponse.SC_SERVICE_UNAVAILABLE);
                response.setContentType(MediaType.APPLICATION_JSON_VALUE);
                response.setCharacterEncoding("UTF-8");
                objectMapper.writeValue(
                        response.getWriter(), ApiResponse.error(ErrorCode.SERVICE_UNAVAILABLE));
                return;
            }
            filterChain.doFilter(request, response);
        } finally {
            TenantContext.clear();
        }
    }

    private boolean authenticate(HttpServletRequest request) {
        String header = request.getHeader("Authorization");
        if (header == null) return true;
        if (!header.regionMatches(true, 0, "Bearer ", 0, 7) || header.substring(7).isBlank())
            return false;
        try {
            Claims claims = jwtTokenProvider.parse(header.substring(7));
            if (!"access".equals(claims.get("type"))) return false;
            Long tenantId = claims.get("tenantId", Long.class);
            if (tenantId == null) return false;
            TenantEntity tenant = tenantMapper.selectById(tenantId);
            if (tenant == null
                    || !"active".equals(tenant.getStatus())
                    || tenant.getExpiredAt() != null
                            && tenant.getExpiredAt().isBefore(OffsetDateTime.now())) return false;
            String username = claims.get("username", String.class);
            if (username == null) return false;
            TenantContext.set(tenantId, false);
            UserDetails userDetails = userDetailsService.loadUserByUsername(username);
            if (!(userDetails instanceof LoginUser user)
                    || !userDetails.isEnabled()
                    || !userDetails.isAccountNonLocked()
                    || !userDetails.isAccountNonExpired()
                    || !userDetails.isCredentialsNonExpired()
                    || !tenantId.equals(user.tenantId())
                    || !String.valueOf(user.id()).equals(claims.getSubject())
                    || user.sessionVersion() != JwtTokenProvider.sessionVersion(claims)) {
                TenantContext.clear();
                return false;
            }
            boolean superAdmin =
                    Long.valueOf(1L).equals(user.id())
                            && Long.valueOf(1L).equals(user.tenantId())
                            && user.roles().contains("admin");
            TenantContext.set(tenantId, superAdmin);
            var authentication =
                    new UsernamePasswordAuthenticationToken(
                            userDetails, null, userDetails.getAuthorities());
            authentication.setDetails(new WebAuthenticationDetailsSource().buildDetails(request));
            SecurityContextHolder.getContext().setAuthentication(authentication);
            request.setAttribute("requestTenantId", tenantId);
            request.setAttribute("requestUserId", user.id());
            return true;
        } catch (AuthenticationServiceException ex) {
            throw ex;
        } catch (JwtException
                | IllegalArgumentException
                | org.springframework.security.core.AuthenticationException ex) {
            SecurityContextHolder.clearContext();
            TenantContext.clear();
            return false;
        }
    }
}
