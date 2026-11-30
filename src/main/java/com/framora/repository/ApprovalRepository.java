package com.framora.repository;

import com.framora.domain.Approval;
import java.util.List;
import java.util.Optional;
import org.springframework.data.repository.Repository;

/**
 * Deliberately a plain {@link Repository}, not a JpaRepository: it only exposes save and read
 * methods, so nothing in the application can update or delete an approval (FR-20).
 */
public interface ApprovalRepository extends Repository<Approval, Long> {

    Approval save(Approval approval);

    List<Approval> findByProjectIdOrderByApprovedAtDescIdDesc(Long projectId);

    Optional<Approval> findFirstByProjectIdOrderByApprovedAtDescIdDesc(Long projectId);

    boolean existsByVersionId(Long versionId);

    long count();
}
