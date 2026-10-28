package com.fastvue.security;

import java.util.Collection;
import java.util.List;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.userdetails.UserDetails;

/**
 * 当前登录用户的认证主体。
 *
 * <p>承载用户 id、用户名、密码与权限集合，供 Spring Security 授权判断。</p>
 */
public record LoginUser(
        Long id,
        Long tenantId,
        String username,
        String password,
        boolean enabled,
        List<String> roles,
        List<String> permissions,
        Collection<? extends GrantedAuthority> authorities,
        long sessionVersion)
        implements UserDetails {

    public LoginUser {
        roles = List.copyOf(roles);
        permissions = List.copyOf(permissions);
        authorities = List.copyOf(authorities);
    }

    public LoginUser(
            Long id,
            Long tenantId,
            String username,
            String password,
            boolean enabled,
            List<String> roles,
            List<String> permissions,
            Collection<? extends GrantedAuthority> authorities) {
        this(id, tenantId, username, password, enabled, roles, permissions, authorities, 0L);
    }

    public LoginUser(
            Long id,
            Long tenantId,
            String username,
            String password,
            boolean enabled,
            List<String> roles,
            Collection<? extends GrantedAuthority> authorities) {
        this(
                id,
                tenantId,
                username,
                password,
                enabled,
                roles,
                authorities.stream()
                        .map(GrantedAuthority::getAuthority)
                        .filter(value -> !value.startsWith("ROLE_"))
                        .toList(),
                authorities);
    }

    @Override
    public Collection<? extends GrantedAuthority> getAuthorities() {
        return authorities;
    }

    @Override
    public String getPassword() {
        return password;
    }

    @Override
    public String getUsername() {
        return username;
    }

    @Override
    public boolean isAccountNonExpired() {
        return true;
    }

    @Override
    public boolean isAccountNonLocked() {
        return true;
    }

    @Override
    public boolean isCredentialsNonExpired() {
        return true;
    }

    @Override
    public boolean isEnabled() {
        return enabled;
    }
}
