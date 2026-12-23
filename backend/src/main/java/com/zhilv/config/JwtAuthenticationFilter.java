package com.zhilv.config;

import com.zhilv.repository.UserRepository;
import io.jsonwebtoken.Claims;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.List;

/**
 * JWT 过滤器:每个请求进来先看有没有 Authorization: Bearer xxx。
 * token 合法 → 把"用户名"装进 Spring Security 的认证上下文;
 * 没有 token / token 非法 → 不装,后续访问受保护接口会被拦截返回 401。
 * 注意:不标 @Component,只挂在 SecurityConfig 的过滤器链上,避免被容器重复执行。
 */
public class JwtAuthenticationFilter extends OncePerRequestFilter {

    private final JwtUtil jwtUtil;
    private final TokenBlacklist tokenBlacklist;
    private final UserBanStore userBanStore;
    private final UserRepository users;

    public JwtAuthenticationFilter(JwtUtil jwtUtil, TokenBlacklist tokenBlacklist, UserBanStore userBanStore,
                                   UserRepository users) {
        this.jwtUtil = jwtUtil;
        this.tokenBlacklist = tokenBlacklist;
        this.userBanStore = userBanStore;
        this.users = users;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String header = request.getHeader("Authorization");
        if (header != null && header.startsWith("Bearer ")) {
            String token = header.substring(7);
            try {
                Claims claims = jwtUtil.parseToken(token);
                var user = users.findById(claims.get("userId", Long.class)).orElseThrow();
                Integer version = claims.get("version", Integer.class);
                if (!user.getUsername().equals(claims.getSubject())
                        || user.getSessionVersion() != (version == null ? 0 : version)
                        || tokenBlacklist.contains(token) || userBanStore.isBanned(user.getUsername())) {
                    // token 已登出拉黑,或所属账号被封禁:即使 JWT 没过期也视为未登录
                    SecurityContextHolder.clearContext();
                } else {
                    // 每次从数据库确认管理员权限，撤销角色后旧令牌也会立即失去管理权限。
                    var role = new SimpleGrantedAuthority(user.isAdmin() ? "ROLE_ADMIN" : "ROLE_USER");
                    var authentication = new UsernamePasswordAuthenticationToken(claims.getSubject(), null, List.of(role));
                    SecurityContextHolder.getContext().setAuthentication(authentication);
                }
            } catch (Exception e) {
                // token 非法或过期:清空上下文,访问受保护接口自然返回 401
                SecurityContextHolder.clearContext();
            }
        }
        chain.doFilter(request, response);
    }
}
