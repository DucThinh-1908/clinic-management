package com.clinic.clinic_management.repository;

import com.clinic.clinic_management.entity.AuditLog;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface AuditLogRepository extends JpaRepository<AuditLog, Long> {
    List<AuditLog> findByEntityNameOrderByCreatedAtDesc(String entityName);
    List<AuditLog> findByEntityNameInOrderByCreatedAtDesc(List<String> entityNames);
    List<AuditLog> findByUserIdOrderByCreatedAtDesc(Long userId);
    List<AuditLog> findByActionContainingOrderByCreatedAtDesc(String action);
    List<AuditLog> findAllByOrderByCreatedAtDesc();
    boolean existsByEntityNameAndEntityIdAndAction(String entityName, String entityId, String action);
}
