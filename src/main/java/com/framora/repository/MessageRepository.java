package com.framora.repository;

import com.framora.domain.ActorType;
import com.framora.domain.Message;
import com.framora.domain.MessageMode;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface MessageRepository extends JpaRepository<Message, Long> {

    Optional<Message> findByIdAndProjectId(Long id, Long projectId);

    Page<Message> findByProjectIdAndMode(Long projectId, MessageMode mode, Pageable pageable);

    Page<Message> findByCommentId(Long commentId, Pageable pageable);

    List<Message> findByProjectIdAndPinnedTrueOrderByCreatedAtDesc(Long projectId);

    /** Client messages sent after the editor's last message (dashboard, FR-24). */
    @Query("select count(m) from Message m where m.project.id = :pid and m.senderType = :client "
            + "and m.createdAt > (select coalesce(max(e.createdAt), :epoch) from Message e "
            + "where e.project.id = :pid and e.senderType = :editor)")
    long countUnansweredClientMessages(
            @Param("pid") Long projectId,
            @Param("client") ActorType client,
            @Param("editor") ActorType editor,
            @Param("epoch") Instant epoch);

    @Modifying
    @Query("delete from Message m where m.project.id = :pid")
    int deleteAllByProject(@Param("pid") Long projectId);
}
