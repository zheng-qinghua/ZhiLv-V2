package com.zhilv.controller;

import com.zhilv.common.ApiResponse;
import com.zhilv.common.BusinessException;
import com.zhilv.entity.Announcement;
import com.zhilv.entity.Feedback;
import com.zhilv.repository.AnnouncementRepository;
import com.zhilv.repository.FeedbackRepository;
import com.zhilv.repository.UserRepository;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Sort;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.security.Principal;

import static com.zhilv.controller.PortalSupport.*;

@RestController
@RequestMapping("/api")
public class CommunityController {
    private final FeedbackRepository feedback;
    private final AnnouncementRepository notices;
    private final UserRepository users;

    public CommunityController(FeedbackRepository feedback, AnnouncementRepository notices, UserRepository users) {
        this.feedback = feedback;
        this.notices = notices;
        this.users = users;
    }

    public record Submission(String category, int rating, String content) {}
    public record Response(String reply) {}
    public record Publication(String title, String content, Boolean published) {}

    @PostMapping("/feedback")
    public ApiResponse<Void> submit(Principal actor, @RequestBody Submission body) {
        if (body.rating() < 1 || body.rating() > 5) throw new BusinessException(400, "请选择 1 至 5 星");
        var user = users.findByUsername(actor.getName()).orElseThrow();
        feedback.save(new Feedback(user, choice(body.category(), "功能建议", "问题反馈", "使用体验"),
                body.rating(), text(body.content(), 1000, true)));
        return ApiResponse.success();
    }

    @GetMapping("/feedback")
    public ApiResponse<Page<Feedback.View>> mine(Principal actor, @RequestParam(defaultValue = "0") int page) {
        return ApiResponse.success(feedback.findByAuthorUsername(actor.getName(), newestFirst(page)).map(Feedback::view));
    }

    @GetMapping("/admin/feedback")
    public ApiResponse<Page<Feedback.View>> all(@RequestParam(defaultValue = "0") int page,
                                                @RequestParam(defaultValue = "false") boolean pending) {
        var items = pending ? feedback.findByReplyIsNull(newestFirst(page)) : feedback.findAll(newestFirst(page));
        return ApiResponse.success(items.map(Feedback::view));
    }

    @PutMapping("/admin/feedback/{id}/reply")
    @Transactional
    public ApiResponse<Void> reply(@PathVariable Long id, @RequestBody Response body) {
        var item = feedback.findById(id).orElseThrow(() -> new BusinessException(404, "反馈不存在"));
        item.respond(text(body.reply(), 1000, true));
        return ApiResponse.success();
    }

    @GetMapping("/announcements")
    public ApiResponse<Page<Announcement>> published(@RequestParam(defaultValue = "0") int page) {
        return ApiResponse.success(notices.findByPublishedAtIsNotNull(
                pageRequest(page, Sort.by("publishedAt", "id").descending())));
    }

    @GetMapping("/admin/announcements")
    public ApiResponse<Page<Announcement>> list(@RequestParam(defaultValue = "0") int page) {
        return ApiResponse.success(notices.findAll(newestFirst(page)));
    }

    @PostMapping("/admin/announcements")
    public ApiResponse<Announcement> create(@RequestBody Publication body) {
        return save(new Announcement(), body);
    }

    @PutMapping("/admin/announcements/{id}")
    @Transactional
    public ApiResponse<Announcement> edit(@PathVariable Long id, @RequestBody Publication body) {
        return save(notices.findById(id).orElseThrow(() -> new BusinessException(404, "公告不存在")), body);
    }

    private ApiResponse<Announcement> save(Announcement item, Publication body) {
        if (body.published() == null) throw new BusinessException(400, "请选择发布状态");
        item.update(text(body.title(), 60, true), text(body.content(), 2000, true), body.published());
        return ApiResponse.success(notices.save(item));
    }
}
