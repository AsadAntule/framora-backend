package com.framora.repository;

import com.framora.domain.ChangeRequest;
import com.framora.domain.ChangeStatus;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface ChangeRequestRepository extends JpaRepository<ChangeRequest, Long> {

    Optional<ChangeRequest> findByIdAndProjectId(Long id, Long projectId);

    Optional<ChangeRequest> findByCommentId(Long commentId);

    List<ChangeRequest> findByCommentIdIn(Collection<Long> commentIds);

    List<ChangeRequest> findByProjectIdOrderByIdAsc(Long projectId);

    List<ChangeRequest> findByProjectIdAndStatusOrderByIdAsc(Long projectId, ChangeStatus status);

    List<ChangeRequest> findByProjectIdAndCommentVersionIdOrderByIdAsc(Long projectId, Long versionId);

    List<ChangeRequest> findByProjectIdAndCommentVersionIdAndStatusOrderByIdAsc(
            Long projectId, Long versionId, ChangeStatus status);

    List<ChangeRequest> findByProjectIdAndStatusNot(Long projectId, ChangeStatus status, Pageable pageable);

    long countByProjectIdAndStatusNot(Long projectId, ChangeStatus status);

    long countByProjectIdAndStatus(Long projectId, ChangeStatus status);

    boolean existsByReopenedFromIdAndStatusNot(Long reopenedFromId, ChangeStatus status);

    /** Rows of {status, count} for one version (revision summary, section 3.8). */
    @Query("select cr.status, count(cr) from ChangeRequest cr "
            + "where cr.comment.version.id = :versionId group by cr.status")
    List<Object[]> countByStatusForVersion(@Param("versionId") Long versionId);

    @Modifying
    @Query("delete from ChangeRequest cr where cr.project.id = :pid and cr.reopenedFrom is not null")
    int deleteReopenedByProject(@Param("pid") Long projectId);

    @Modifying
    @Query("delete from ChangeRequest cr where cr.project.id = :pid")
    int deleteAllByProject(@Param("pid") Long projectId);
}
