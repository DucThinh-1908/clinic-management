package com.clinic.clinic_management.repository;

import com.clinic.clinic_management.entity.Appointment;
import jakarta.persistence.criteria.Predicate;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.stereotype.Repository;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

@Repository
public interface AppointmentRepository extends JpaRepository<Appointment, Long>, JpaSpecificationExecutor<Appointment> {

    Optional<Appointment> findByAppointmentCode(String appointmentCode);

    List<Appointment> findByPatientIdOrderByAppointmentDateDescAppointmentTimeDesc(Long patientId);

    List<Appointment> findByDoctorIdAndAppointmentDateOrderByAppointmentTimeAsc(Long doctorId, LocalDate appointmentDate);

    List<Appointment> findByAppointmentDateOrderByAppointmentTimeAsc(LocalDate appointmentDate);

    boolean existsByDoctorIdAndAppointmentDateAndAppointmentTimeAndStatusNotIn(
            Long doctorId,
            LocalDate appointmentDate,
            LocalTime appointmentTime,
            Collection<String> statuses
    );

    boolean existsByDoctorIdAndAppointmentDateAndAppointmentTimeAndIdNotAndStatusNotIn(
            Long doctorId,
            LocalDate appointmentDate,
            LocalTime appointmentTime,
            Long id,
            Collection<String> statuses
    );

    long countByAppointmentDate(LocalDate appointmentDate);

    long countByAppointmentDateAndStatus(LocalDate appointmentDate, String status);

    long countByAppointmentDateAndDoctorId(LocalDate appointmentDate, Long doctorId);

    long countByAppointmentDateAndDoctorIdAndStatus(LocalDate appointmentDate, Long doctorId, String status);

    default List<Appointment> searchAppointments(
            LocalDate date,
            Long doctorId,
            Long departmentId,
            String status,
            Long patientId
    ) {
        Specification<Appointment> spec = (root, query, cb) -> {
            List<Predicate> predicates = new ArrayList<>();
            if (date != null) {
                predicates.add(cb.equal(root.get("appointmentDate"), date));
            }
            if (doctorId != null) {
                predicates.add(cb.equal(root.get("doctorId"), doctorId));
            }
            if (departmentId != null) {
                predicates.add(cb.equal(root.get("departmentId"), departmentId));
            }
            if (status != null && !status.isBlank()) {
                predicates.add(cb.equal(root.get("status"), status));
            }
            if (patientId != null) {
                predicates.add(cb.equal(root.get("patientId"), patientId));
            }
            return cb.and(predicates.toArray(new Predicate[0]));
        };
        return findAll(spec, Sort.by(Sort.Order.asc("appointmentDate"), Sort.Order.asc("appointmentTime")));
    }

    List<Appointment> findByAppointmentDateBetweenOrderByAppointmentDateAscAppointmentTimeAsc(LocalDate start, LocalDate end);

    long countByAppointmentDateBetween(LocalDate start, LocalDate end);

    /** Lịch hẹn còn hiệu lực trong khoảng ngày mà hệ thống chưa tự nhắc */
    List<Appointment> findByAppointmentDateBetweenAndStatusInAndRemindedAtIsNull(LocalDate start, LocalDate end, Collection<String> statuses);

    long countByAppointmentDateBetweenAndStatus(LocalDate start, LocalDate end, String status);
}
