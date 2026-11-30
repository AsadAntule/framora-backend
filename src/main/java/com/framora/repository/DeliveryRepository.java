package com.framora.repository;

import com.framora.domain.Delivery;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface DeliveryRepository extends JpaRepository<Delivery, Long> {

    List<Delivery> findByProjectIdOrderByDeliveredAtDesc(Long projectId);
}
