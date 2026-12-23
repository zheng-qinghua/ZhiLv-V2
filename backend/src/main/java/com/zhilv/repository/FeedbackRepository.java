package com.zhilv.repository;

import com.zhilv.entity.Feedback;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;

public interface FeedbackRepository extends JpaRepository<Feedback, Long> {
    @EntityGraph(attributePaths = "author")
    Page<Feedback> findByAuthorUsername(String username, Pageable pageable);

    @Override
    @EntityGraph(attributePaths = "author")
    Page<Feedback> findAll(Pageable pageable);

    @EntityGraph(attributePaths = "author")
    Page<Feedback> findByReplyIsNull(Pageable pageable);
    long countByReplyIsNull();
}
