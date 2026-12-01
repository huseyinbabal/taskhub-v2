package com.huseyin.taskhub.project;

import java.util.Optional;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

interface ProjectRepository extends JpaRepository<Project, Long> {

    /** Includes owned projects, because the owner is always a member. */
    @Query("select p from Project p where :userId member of p.memberIds")
    Page<Project> findByMember(Long userId, Pageable pageable);

    /** Empty when the project doesn't exist. */
    @Query(
            "select case when :userId member of p.memberIds then true else false end from Project p where p.id = :projectId")
    Optional<Boolean> findMembership(Long projectId, Long userId);

    /** Memberships go with it (ON DELETE CASCADE). */
    @Modifying
    @Query("delete from Project p where p.id = :projectId")
    void deleteProject(Long projectId);

    /** One atomic statement, so adding the same user twice, even concurrently, is a no-op. */
    @Modifying
    @Query(
            value =
                    "insert into project_members (project_id, user_id) values (:projectId, :userId) on conflict do nothing",
            nativeQuery = true)
    void addMember(Long projectId, Long userId);

    /** Returns how many rows were removed: 0 when the user wasn't a member. */
    @Modifying
    @Query(
            value = "delete from project_members where project_id = :projectId and user_id = :userId",
            nativeQuery = true)
    int removeMember(Long projectId, Long userId);
}
