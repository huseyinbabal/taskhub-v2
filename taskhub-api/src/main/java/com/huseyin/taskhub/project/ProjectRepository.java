package com.huseyin.taskhub.project;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

interface ProjectRepository extends JpaRepository<Project, Long> {

    /** Includes owned projects, because the owner is always a member. */
    @Query("select p from Project p where :userId member of p.memberIds")
    Page<Project> findByMember(Long userId, Pageable pageable);

    @Query("select count(p) > 0 from Project p where p.id = :projectId and :userId member of p.memberIds")
    boolean isMember(Long projectId, Long userId);
}
