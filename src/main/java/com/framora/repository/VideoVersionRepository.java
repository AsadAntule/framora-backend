package com.framora.repository;

import com.framora.domain.VideoVersion;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface VideoVersionRepository extends JpaRepository<VideoVersion, Long> {

    List<VideoVersion> findByProjectIdOrderByVersionNumberAsc(Long projectId);

    Optional<VideoVersion> findByIdAndProjectId(Long id, Long projectId);

    Optional<VideoVersion> findFirstByProjectIdOrderByVersionNumberDesc(Long projectId);

    long countByProjectId(Long projectId);

    long countByProjectIdAndStatusNot(Long projectId, com.framora.domain.VideoStatus status);

    List<VideoVersion> findByStatusAndCreatedAtBefore(com.framora.domain.VideoStatus status, java.time.Instant before);

    @Query("select coalesce(max(v.versionNumber), 0) from VideoVersion v where v.project.id = :pid")
    int maxVersion(@Param("pid") Long projectId);

    @Query("select coalesce(sum(v.sizeBytes), 0) from VideoVersion v where v.purged = false")
    long totalStoredBytes();
}
