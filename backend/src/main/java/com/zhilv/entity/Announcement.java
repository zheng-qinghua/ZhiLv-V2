package com.zhilv.entity;

import jakarta.persistence.*;
import java.time.LocalDateTime;

@Entity
@Table(name = "announcements")
public class Announcement {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(nullable = false, length = 60)
    private String title;
    @Column(nullable = false, length = 2000)
    private String content;
    private LocalDateTime createdAt = LocalDateTime.now();
    private LocalDateTime publishedAt;

    public void update(String title, String content, boolean publish) {
        this.title = title;
        this.content = content;
        if (!publish) publishedAt = null;
        else if (publishedAt == null) publishedAt = LocalDateTime.now();
    }

    public Long getId() { return id; }
    public String getTitle() { return title; }
    public String getContent() { return content; }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public LocalDateTime getPublishedAt() { return publishedAt; }
}
