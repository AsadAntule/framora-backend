package com.framora.repository;

import com.framora.domain.Payment;
import com.framora.domain.PaymentStatus;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface PaymentRepository extends JpaRepository<Payment, Long> {

    Optional<Payment> findByGatewayOrderId(String gatewayOrderId);

    boolean existsByProjectId(Long projectId);

    boolean existsByProjectIdAndStatus(Long projectId, PaymentStatus status);

    Optional<Payment> findFirstByProjectIdAndStatusOrderByIdDesc(Long projectId, PaymentStatus status);
}
