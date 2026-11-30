package com.framora.repository;

import com.framora.domain.ActorType;
import com.framora.domain.Notification;
import java.util.List;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface NotificationRepository extends JpaRepository<Notification, Long> {

    List<Notification> findByProjectIdAndRecipientTypeOrderByIdDesc(
            Long projectId, ActorType recipientType, Pageable pageable);

    List<Notification> findByProjectIdAndRecipientTypeAndSeenFalseOrderByIdDesc(
            Long projectId, ActorType recipientType, Pageable pageable);

    List<Notification> findByRecipientUserIdOrderByIdDesc(Long recipientUserId, Pageable pageable);

    long countByProjectIdAndRecipientTypeAndSeenFalse(Long projectId, ActorType recipientType);

    @Modifying
    @Query("update Notification n set n.seen = true where n.projectId = :pid "
            + "and n.recipientType = :type and n.seen = false")
    int markAllSeen(@Param("pid") Long projectId, @Param("type") ActorType type);

    @Modifying
    @Query("delete from Notification n where n.projectId = :pid")
    int deleteAllByProject(@Param("pid") Long projectId);
}
