package com.clinic.clinic_management.repository;

import com.clinic.clinic_management.entity.ContactRequest;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface ContactRequestRepository extends JpaRepository<ContactRequest, Long> {

    List<ContactRequest> findTop200ByOrderByCreatedAtDesc();

    List<ContactRequest> findTop200ByStatusOrderByCreatedAtDesc(String status);

    long countByStatus(String status);
}
