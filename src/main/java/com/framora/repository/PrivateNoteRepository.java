package com.framora.repository;

import com.framora.domain.PrivateNote;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface PrivateNoteRepository extends JpaRepository<PrivateNote, Long> {

    List<PrivateNote> findByProjectIdOrderByIdDesc(Long projectId);

    Optional<PrivateNote> findByIdAndProjectId(Long id, Long projectId);

    @Modifying
    @Query("delete from PrivateNote n where n.projectId = :pid")
    int deleteAllByProject(@Param("pid") Long projectId);
}
