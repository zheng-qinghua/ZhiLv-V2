package com.zhilv;

import com.zhilv.common.BusinessException;
import com.zhilv.config.JwtAuthenticationFilter;
import com.zhilv.config.JwtUtil;
import com.zhilv.config.TokenBlacklist;
import com.zhilv.config.UserBanStore;
import com.zhilv.controller.AdminController;
import com.zhilv.controller.AdminController.Access;
import com.zhilv.controller.CommunityController;
import com.zhilv.entity.User;
import com.zhilv.repository.AnnouncementRepository;
import com.zhilv.repository.FeedbackRepository;
import com.zhilv.repository.TripRepository;
import com.zhilv.repository.UserRepository;
import com.zhilv.service.UserService;
import io.jsonwebtoken.Claims;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class PortalTest {
    private final UserRepository users = mock(UserRepository.class);
    private final UserBanStore bans = mock(UserBanStore.class);
    private final JwtUtil jwt = mock(JwtUtil.class);
    private final FeedbackRepository feedback = mock(FeedbackRepository.class);
    private final AnnouncementRepository notices = mock(AnnouncementRepository.class);
    private final AdminController admin = new AdminController(users, bans, feedback, notices,
            mock(TripRepository.class), mock(JdbcTemplate.class));
    private final User operator = new User();
    private final User member = new User();

    @BeforeEach
    void init() {
        operator.setId(1L);
        operator.setUsername("operator");
        operator.setAdmin(true);
        member.setUsername("traveler");
        member.setId(2L);
        when(users.lockForManagement("operator", 1L)).thenReturn(List.of(operator));
        when(users.lockForManagement("operator", 2L)).thenReturn(List.of(operator, member));
    }

    @AfterEach
    void cleanup() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void cannotLockOutSelfOrBanAnotherAdministrator() {
        assertThrows(BusinessException.class, () -> admin.access(operator::getUsername, 1L, new Access("admin", false)));
        assertThrows(BusinessException.class, () -> admin.access(operator::getUsername, 1L, new Access("banned", true)));
        member.setAdmin(true);
        assertThrows(BusinessException.class, () -> admin.access(operator::getUsername, 2L, new Access("banned", true)));
        verify(bans, never()).ban(anyString());
    }

    @Test
    void rolesAndBansInvalidateSessionsAndRejectBannedPromotions() {
        admin.access(operator::getUsername, 2L, new Access("admin", true));
        assertTrue(member.isAdmin());
        admin.access(operator::getUsername, 2L, new Access("admin", false));
        assertFalse(member.isAdmin());
        admin.access(operator::getUsername, 2L, new Access("banned", true));
        assertEquals(3, member.getSessionVersion());
        verify(bans).ban("traveler");
        when(bans.isBanned("traveler")).thenReturn(true);
        assertThrows(BusinessException.class, () -> admin.access(operator::getUsername, 2L, new Access("admin", true)));
        admin.access(operator::getUsername, 2L, new Access("banned", false));
        verify(bans).unban("traveler");
    }

    @Test
    void passwordChangeRequiresOldPasswordAndRevokesPreviousTokens() throws Exception {
        var service = new UserService(users, jwt, bans);
        var encoder = new BCryptPasswordEncoder();
        String old = UUID.randomUUID().toString(), next = UUID.randomUUID().toString();
        member.setPassword(encoder.encode(old));
        when(users.lockByUsername("traveler")).thenReturn(Optional.of(member));
        assertThrows(BusinessException.class, () -> service.changePassword("traveler", next, old));
        assertEquals(0, member.getSessionVersion());
        service.changePassword("traveler", old, next);
        assertTrue(encoder.matches(next, member.getPassword()));
        assertEquals(1, member.getSessionVersion());

        var filter = new JwtAuthenticationFilter(jwt, mock(TokenBlacklist.class), bans, users);
        var claims = mock(Claims.class);
        when(jwt.parseToken("previous")).thenReturn(claims);
        when(claims.getSubject()).thenReturn("traveler");
        when(claims.get("userId", Long.class)).thenReturn(2L);
        when(claims.get("version", Integer.class)).thenReturn(0);
        when(users.findById(2L)).thenReturn(Optional.of(member));
        var request = new MockHttpServletRequest();
        request.addHeader("Authorization", "Bearer previous");
        filter.doFilter(request, new MockHttpServletResponse(),
                (req, res) -> assertNull(SecurityContextHolder.getContext().getAuthentication()));
    }

    @Test
    void personalListsOnlyReadOwnFeedbackAndPublishedAnnouncements() {
        var community = new CommunityController(feedback, notices, users);
        when(feedback.findByAuthorUsername(eq("traveler"), any())).thenReturn(Page.empty());
        when(notices.findByPublishedAtIsNotNull(any())).thenReturn(Page.empty());
        community.mine(member::getUsername, 0);
        community.published(0);
        verify(feedback).findByAuthorUsername(eq("traveler"), any());
        verify(notices).findByPublishedAtIsNotNull(any());
        verify(feedback, never()).findAll(any(Pageable.class));
        verify(notices, never()).findAll(any(Pageable.class));
    }
}
