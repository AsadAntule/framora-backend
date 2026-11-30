package com.framora.repository;

import com.framora.domain.Project;
import jakarta.persistence.LockModeType;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface ProjectRepository extends JpaRepository<Project, Long> {

    Optional<Project> findByIdAndDeletedAtIsNull(Long id);

    Optional<Project> findByIdAndEditorIdAndDeletedAtIsNull(Long id, Long editorId);

    List<Project> findByEditorIdAndDeletedAtIsNullOrderByCreatedAtDesc(Long editorId);

    Optional<Project> findByReviewTokenAndDeletedAtIsNull(String reviewToken);

    long countByDeletedAtIsNull();

    /** Row lock, used while a new version number is handed out so two uploads cannot get the same number. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select p from Project p where p.id = :id and p.deletedAt is null")
    Optional<Project> findByIdForUpdate(@Param("id") Long id);
}
