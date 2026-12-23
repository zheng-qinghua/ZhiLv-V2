package com.zhilv.controller;

import com.zhilv.common.ApiResponse;
import com.zhilv.common.BusinessException;
import com.zhilv.entity.User;
import com.zhilv.repository.UserRepository;
import com.zhilv.service.UserService;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.security.Principal;
import java.time.LocalDateTime;
import java.util.List;

import static com.zhilv.controller.PortalSupport.*;

@RestController
@RequestMapping("/api/user")
public class UserController {
    private final UserRepository users;
    private final UserService service;

    public UserController(UserRepository users, UserService service) {
        this.users = users;
        this.service = service;
    }

    public record Profile(String nickname, String avatar, String departure, String pace, String hotelLevel,
                          List<String> interests, List<String> dietary) {}
    public record Account(String username, boolean admin, LocalDateTime createdAt, Profile profile) {}
    public record PasswordChange(String current, String next) {}

    private List<String> split(String value, String defaults) {
        String choices = value == null ? defaults : value;
        return choices.isEmpty() ? List.of() : List.of(choices.split(","));
    }

    private String join(List<String> values, String... options) {
        if (values == null || values.size() > options.length) throw new BusinessException(400, "请选择有效的偏好");
        return String.join(",", values.stream().map(v -> choice(v, options)).distinct().toList());
    }

    private Account account(User user) {
        var profile = new Profile(user.getNickname() == null ? "" : user.getNickname(),
                user.getAvatar() == null ? "moraine" : user.getAvatar(),
                user.getDeparture() == null ? "" : user.getDeparture(),
                user.getPace() == null ? "轻松" : user.getPace(),
                user.getHotelLevel() == null ? "舒适型" : user.getHotelLevel(),
                split(user.getInterests(), "自然风景,拍照,美食"), split(user.getDietary(), "少辣"));
        return new Account(user.getUsername(), user.isAdmin(), user.getCreatedAt(), profile);
    }

    @GetMapping("/me")
    public ApiResponse<Account> me(Principal actor) {
        return ApiResponse.success(account(users.findByUsername(actor.getName()).orElseThrow()));
    }

    @PutMapping("/me")
    @Transactional
    public ApiResponse<Account> update(Principal actor, @RequestBody Profile body) {
        var user = users.lockByUsername(actor.getName()).orElseThrow();
        user.updateProfile(text(body.nickname(), 24, false), choice(body.avatar(), "moraine", "kyoto", "manarola", "hike"),
                text(body.departure(), 50, false), choice(body.pace(), "轻松", "适中", "紧凑"),
                choice(body.hotelLevel(), "经济型", "舒适型", "高档型"),
                join(body.interests(), "自然风景", "拍照", "美食", "古镇", "休闲"),
                join(body.dietary(), "少辣", "不吃香菜", "不吃葱"));
        return ApiResponse.success(account(user));
    }

    @PutMapping("/password")
    public ApiResponse<Void> password(Principal actor, @RequestBody PasswordChange body) {
        service.changePassword(actor.getName(), body.current(), body.next());
        return ApiResponse.success();
    }
}
