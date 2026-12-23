package com.zhilv.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;

import java.time.LocalDateTime;

/**
 * 用户表:一个用户对应一行。密码存 BCrypt 哈希,绝不存明文。
 */
@Entity
@Table(name = "users")
public class User {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, unique = true, length = 50)
    private String username;

    /** BCrypt 哈希后的密码 */
    @Column(nullable = false, length = 100)
    private String password;

    @Column(name = "is_admin", nullable = false, columnDefinition = "boolean default false")
    private boolean admin;

    @Column(nullable = false, columnDefinition = "int default 0")
    private int sessionVersion;

    @Column(length = 24)
    private String nickname;
    @Column(length = 16)
    private String avatar;
    @Column(length = 50)
    private String departure;
    @Column(length = 12)
    private String pace;
    @Column(length = 12)
    private String hotelLevel;
    private String interests;
    private String dietary;

    public boolean isAdmin() { return admin; }
    public void setAdmin(boolean admin) { this.admin = admin; }
    public int getSessionVersion() { return sessionVersion; }
    public void revokeSessions() { sessionVersion++; }
    public String getNickname() { return nickname; }
    public String getAvatar() { return avatar; }
    public String getDeparture() { return departure; }
    public String getPace() { return pace; }
    public String getHotelLevel() { return hotelLevel; }
    public String getInterests() { return interests; }
    public String getDietary() { return dietary; }

    public void updateProfile(String nickname, String avatar, String departure, String pace,
                              String hotelLevel, String interests, String dietary) {
        this.nickname = nickname;
        this.avatar = avatar;
        this.departure = departure;
        this.pace = pace;
        this.hotelLevel = hotelLevel;
        this.interests = interests;
        this.dietary = dietary;
    }

    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    /** 插入前自动填充创建时间 */
    @PrePersist
    void onCreate() {
        this.createdAt = LocalDateTime.now();
    }

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public String getUsername() {
        return username;
    }

    public void setUsername(String username) {
        this.username = username;
    }

    public String getPassword() {
        return password;
    }

    public void setPassword(String password) {
        this.password = password;
    }

    public LocalDateTime getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(LocalDateTime createdAt) {
        this.createdAt = createdAt;
    }
}
