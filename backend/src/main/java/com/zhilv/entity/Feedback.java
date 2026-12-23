package com.zhilv.entity;

import jakarta.persistence.*;
import java.time.LocalDateTime;

@Entity
@Table(name = "feedback", indexes = @Index(columnList = "user_id, id"))
public class Feedback {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "user_id")
    private User author;
    @Column(nullable = false, length = 16)
    private String category;
    private int rating;
    @Column(length = 1000, nullable = false)
    private String content;
    @Column(length = 1000)
    private String reply;
    private LocalDateTime createdAt = LocalDateTime.now();
    private LocalDateTime repliedAt;

    protected Feedback() {}
    public Feedback(User author, String category, int rating, String content) {
        this.author = author;
        this.category = category;
        this.rating = rating;
        this.content = content;
    }

    public void respond(String text) {
        reply = text;
        repliedAt = LocalDateTime.now();
    }

    public record View(Long id, String username, String category, int rating, String content,
                       String reply, LocalDateTime createdAt, LocalDateTime repliedAt) {}

    public View view() {
        return new View(id, author.getUsername(), category, rating, content, reply, createdAt, repliedAt);
    }
}
