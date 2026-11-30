package com.framora.repository;

import com.framora.domain.ActorType;
import com.framora.domain.Comment;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface CommentRepository extends JpaRepository<Comment, Long> {

    List<Comment> findByVersionIdAndParentIsNullOrderByTimestampMsAscIdAsc(Long versionId);

    List<Comment> findByParentIdInOrderByIdAsc(Collection<Long> parentIds);

    List<Comment> findByParentIdOrderByIdAsc(Long parentId);

    Optional<Comment> findByIdAndProjectId(Long id, Long projectId);

    /** Top-level comments of a version written by {@code type} that have no reply from {@code replyType} yet. */
    @Query("select count(c) from Comment c where c.version.id = :versionId and c.parent is null "
            + "and c.authorType = :type and not exists "
            + "(select r.id from Comment r where r.parent = c and r.authorType = :replyType)")
    long countUnanswered(
            @Param("versionId") Long versionId,
            @Param("type") ActorType type,
            @Param("replyType") ActorType replyType);

    @Modifying
    @Query("delete from Comment c where c.project.id = :pid and c.parent is not null")
    int deleteRepliesByProject(@Param("pid") Long projectId);

    @Modifying
    @Query("delete from Comment c where c.project.id = :pid")
    int deleteAllByProject(@Param("pid") Long projectId);
}
