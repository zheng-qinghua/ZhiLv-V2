package com.zhilv.controller;

import com.zhilv.common.ApiResponse;
import com.zhilv.common.BusinessException;
import com.zhilv.config.UserBanStore;
import com.zhilv.entity.User;
import com.zhilv.repository.*;
import org.springframework.data.domain.Page;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.security.Principal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.*;

import static com.zhilv.controller.PortalSupport.*;

@RestController
@RequestMapping("/api/admin")
public class AdminController {
    private final UserRepository users;
    private final UserBanStore bans;
    private final FeedbackRepository feedback;
    private final AnnouncementRepository notices;
    private final TripRepository trips;
    private final JdbcTemplate sql;

    public AdminController(UserRepository users, UserBanStore bans, FeedbackRepository feedback,
                           AnnouncementRepository notices, TripRepository trips, JdbcTemplate sql) {
        this.users = users;
        this.bans = bans;
        this.feedback = feedback;
        this.notices = notices;
        this.trips = trips;
        this.sql = sql;
    }

    @GetMapping("/user-count")
    public ApiResponse<Long> userCount() {
        return ApiResponse.success(users.count());
    }

    public record Member(Long id, String username, String nickname, LocalDateTime createdAt,
                         boolean admin, boolean banned) {}
    public record Access(String field, Boolean value) {}

    private Member member(User user) {
        return new Member(user.getId(), user.getUsername(), user.getNickname(), user.getCreatedAt(),
                user.isAdmin(), bans.isBanned(user.getUsername()));
    }

    @GetMapping("/users")
    public ApiResponse<Page<Member>> members(@RequestParam(defaultValue = "") String q,
                                             @RequestParam(defaultValue = "0") int page) {
        String keyword = text(q, 50, false);
        return ApiResponse.success(users.findByUsernameContainingOrNicknameContaining(
                keyword, keyword, newestFirst(page)).map(this::member));
    }

    @PutMapping("/users/{id}")
    @Transactional
    public ApiResponse<Member> access(Principal actor, @PathVariable Long id, @RequestBody Access body) {
        if (body.value() == null) throw new BusinessException(400, "请选择目标状态");
        var locked = users.lockForManagement(actor.getName(), id);
        var operator = locked.stream().filter(u -> u.getUsername().equals(actor.getName())).findFirst().orElseThrow();
        if (!operator.isAdmin() || bans.isBanned(actor.getName())) throw new BusinessException(403, "无管理权限");
        if (operator.getId().equals(id)) throw new BusinessException(400, "不能修改自己的权限或封禁状态");
        var user = locked.stream().filter(u -> u.getId().equals(id)).findFirst()
                .orElseThrow(() -> new BusinessException(404, "用户不存在"));
        if ("admin".equals(body.field())) {
            if (body.value() && bans.isBanned(user.getUsername())) throw new BusinessException(400, "请先解除封禁");
            if (user.isAdmin() != body.value()) {
                user.setAdmin(body.value());
                user.revokeSessions();
            }
        } else if ("banned".equals(body.field())) {
            if (user.isAdmin() && body.value()) throw new BusinessException(400, "请先撤销管理员权限");
            if (body.value()) {
                user.revokeSessions();
                bans.ban(user.getUsername());
            } else bans.unban(user.getUsername());
        } else throw new BusinessException(400, "不支持的操作");
        return ApiResponse.success(member(user));
    }

    public record Day(LocalDate date, long users, long trips, long chat, long form, long favorites) {}
    public record Ratings(long count, Double average, long pending) {}
    public record Destination(String name, long count) {}
    public record Stats(long users, long trips, long pending, long published,
                        List<Day> trend, List<Destination> destinations, Ratings ratings) {}

    @GetMapping("/overview")
    public ApiResponse<Stats> overview(@RequestParam(defaultValue = "7") int days) {
        if (days != 7 && days != 30) throw new BusinessException(400, "请选择近 7 天或 30 天");
        LocalDate start = LocalDate.now().minusDays(days - 1);
        LocalDate end = start.plusDays(days);
        Map<LocalDate, Day> trend = new LinkedHashMap<>();
        for (int i = 0; i < days; i++) {
            var day = start.plusDays(i);
            trend.put(day, new Day(day, 0, 0, 0, 0, 0));
        }
        sql.query("""
                select date(created_at) d, count(*) people, 0 plans, 0 chats, 0 forms, 0 stars
                from users where created_at >= ? and created_at < ? group by d
                union all
                select date(created_at) d, 0, count(*), sum(source='CHAT'), sum(source='FORM'), sum(favorite)
                from trips where created_at >= ? and created_at < ? group by d
                """, row -> {
            LocalDate date = row.getDate(1).toLocalDate();
            Day prior = trend.get(date);
            trend.put(date, new Day(date, prior.users() + row.getLong(2), prior.trips() + row.getLong(3),
                    prior.chat() + row.getLong(4), prior.form() + row.getLong(5), prior.favorites() + row.getLong(6)));
        }, start, end, start, end);
        var top = sql.query("""
                select destination, count(*) n from trips where trim(destination) <> ''
                and created_at >= ? and created_at < ?
                group by destination order by n desc, destination limit 5
                """, (row, i) -> new Destination(row.getString(1), row.getLong(2)), start, end);
        var ratings = sql.queryForObject("""
                select count(*), avg(rating), count(*) - count(reply) from feedback
                where created_at >= ? and created_at < ?
                """, (row, i) -> new Ratings(row.getLong(1), row.getObject(2, Double.class), row.getLong(3)), start, end);
        return ApiResponse.success(new Stats(users.count(), trips.count(), feedback.countByReplyIsNull(),
                notices.countByPublishedAtIsNotNull(), List.copyOf(trend.values()), top, ratings));
    }
}
