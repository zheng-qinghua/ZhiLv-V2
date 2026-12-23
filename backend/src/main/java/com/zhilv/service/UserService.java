package com.zhilv.service;

import com.zhilv.common.BusinessException;
import com.zhilv.config.JwtUtil;
import com.zhilv.config.UserBanStore;
import com.zhilv.dto.AuthResponse;
import com.zhilv.entity.User;
import com.zhilv.repository.UserRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;

/**
 * 注册/登录业务:密码 BCrypt 哈希存储,登录成功签发 JWT。
 * 校验失败抛 BusinessException,由全局异常处理器统一转成 JSON。
 */
@Service
public class UserService {

    private static final Logger log = LoggerFactory.getLogger(UserService.class);

    private final UserRepository userRepository;
    private final JwtUtil jwtUtil;
    private final UserBanStore userBanStore;
    private final BCryptPasswordEncoder passwordEncoder = new BCryptPasswordEncoder();

    public UserService(UserRepository userRepository, JwtUtil jwtUtil, UserBanStore userBanStore) {
        this.userRepository = userRepository;
        this.jwtUtil = jwtUtil;
        this.userBanStore = userBanStore;
    }

    public void register(String username, String password) {
        if (userRepository.existsByUsername(username)) {
            log.warn("[auth] 注册失败,用户名已存在 username={}", username);
            throw new BusinessException(400, "用户名已存在");
        }
        User user = new User();
        user.setUsername(username);
        user.setPassword(passwordEncoder.encode(password));
        User saved = userRepository.save(user);
        log.info("[auth] 注册成功 username={} id={}", saved.getUsername(), saved.getId());
    }

    public AuthResponse login(String username, String password) {
        User user = userRepository.findByUsername(username)
                .orElseThrow(() -> {
                    log.warn("[auth] 登录失败,用户不存在 username={}", username);
                    return new BusinessException(401, "用户名或密码错误");
                });
        if (!passwordEncoder.matches(password, user.getPassword())) {
            log.warn("[auth] 登录失败,密码错误 username={}", username);
            throw new BusinessException(401, "用户名或密码错误");
        }
        if (userBanStore.isBanned(user.getUsername())) {
            throw new BusinessException(403, "账号已被封禁，请联系管理员");
        }
        String token = jwtUtil.generateToken(user.getUsername(), user.getId(), user.getSessionVersion());
        log.info("[auth] 登录成功 username={} id={}", user.getUsername(), user.getId());
        return new AuthResponse(token, user.getUsername());
    }

    @Transactional
    public void changePassword(String username, String current, String next) {
        User user = userRepository.lockByUsername(username).orElseThrow();
        if (current == null || !passwordEncoder.matches(current, user.getPassword())) {
            throw new BusinessException(400, "当前密码不正确");
        }
        if (next == null || next.isBlank() || next.length() < 8
                || next.getBytes(StandardCharsets.UTF_8).length > 72) {
            throw new BusinessException(400, "新密码至少 8 个字符，最多 72 字节");
        }
        if (passwordEncoder.matches(next, user.getPassword())) {
            throw new BusinessException(400, "新密码应与当前密码不同");
        }
        user.setPassword(passwordEncoder.encode(next));
        user.revokeSessions();
    }
}
