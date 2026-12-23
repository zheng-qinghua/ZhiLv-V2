package com.zhilv.config;

import io.jsonwebtoken.Claims;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import jakarta.annotation.PostConstruct;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.util.Date;
import java.util.UUID;

/**
 * JWT 工具:登录成功后签发 token,后续请求带 token 由过滤器解析校验。
 * 密钥/过期时间从配置读(走环境变量),key 只初始化一次。
 */
@Component
public class JwtUtil {

    @Value("${app.jwt.secret}")
    private String secret;

    @Value("${app.jwt.expiration}")
    private long expiration;

    private SecretKey key;

    @PostConstruct
    void init() {
        // 密钥不能再有"开发默认值":application.properties 会进公开仓库,写死等于公开。
        // 没配时必须在这里拦住并把话说明白 —— 否则 jjwt 只在真正签名时才抛
        // "The signing key's size is 0 bits",看不出是环境变量没给。
        if (secret == null || secret.isBlank()) {
            throw new IllegalStateException(
                    "缺少 JWT_SECRET:JWT 签名密钥必须由环境变量提供(>=32 字符)。"
                            + "本地运行前先执行 setx JWT_SECRET \"你的密钥\",然后重开终端再启动。");
        }
        this.key = Keys.hmacShaKeyFor(secret.getBytes(StandardCharsets.UTF_8));
    }

    /** 签发 token:把用户名和 userId 装进去 */
    public String generateToken(String username, Long userId, int sessionVersion) {
        Date now = new Date();
        return Jwts.builder()
                .subject(username)
                .id(UUID.randomUUID().toString())
                .claim("version", sessionVersion)
                .claim("userId", userId)
                .issuedAt(now)
                .expiration(new Date(now.getTime() + expiration))
                .signWith(key)
                .compact();
    }

    /** 解析 token,返回里面的内容(含用户名、过期时间),token 非法会抛异常 */
    public Claims parseToken(String token) {
        return Jwts.parser()
                .verifyWith(key)
                .build()
                .parseSignedClaims(token)
                .getPayload();
    }
}
