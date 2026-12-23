package com.zhilv.repository;

import com.zhilv.entity.Announcement;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

public interface AnnouncementRepository extends JpaRepository<Announcement, Long> {
    Page<Announcement> findByPublishedAtIsNotNull(Pageable pageable);
    long countByPublishedAtIsNotNull();
}
