package com.zhilv.repository;

import com.zhilv.entity.Trip;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.List;

public interface TripRepository extends JpaRepository<Trip, Long> {
    String FILTER = """
            from trips where user_id = :userId
              and (:onlyFavorites = false or favorite = true)
              and (:source = '' or source = :source)
              and (:keyword = '' or locate(lower(:keyword), lower(concat_ws(' ', title, destination,
                  special_notes, summary, source, start_date, end_date))) > 0)
            """;

    @Query(value = "select * " + FILTER + " order by created_at desc, id desc",
           countQuery = "select count(*) " + FILTER, nativeQuery = true)
    Page<Trip> search(Long userId, boolean onlyFavorites, String source, String keyword, Pageable pageable);

    /** 按用户查历史行程,新的排前面(不分页) */
    List<Trip> findByUserIdOrderByCreatedAtDesc(Long userId);

    /** 按用户分页查历史行程,新的排前面 */
    Page<Trip> findByUserIdOrderByCreatedAtDesc(Long userId, Pageable pageable);
}
