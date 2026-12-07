package com.clinic.clinic_management.kafka;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Service;

@Service
public class ClinicEventProducer {

    public static final String TOPIC_EXAM_COMPLETED = "clinic.examination.completed";

    @Autowired
    private KafkaTemplate<String, String> kafkaTemplate;

    public void publishExaminationCompleted(ExaminationCompletedEvent event) {
        // Gói dữ liệu dạng chuỗi JSON
        String payload = String.format(
            "{\"recordId\":%d,\"recordCode\":\"%s\",\"patientId\":%d,\"doctorId\":%d,\"diagnosis\":\"%s\",\"icd10\":\"%s\"}",
            event.getRecordId(),
            event.getRecordCode(),
            event.getPatientId(),
            event.getDoctorId(),
            event.getFinalDiagnosis(),
            event.getIcd10Code() != null ? event.getIcd10Code() : ""
        );

        kafkaTemplate.send(TOPIC_EXAM_COMPLETED, String.valueOf(event.getRecordId()), payload);
        System.out.println(">>> [KAFKA] Đã phát sự kiện hoàn tất khám sang Nhà thuốc & Thu ngân: " + payload);
    }
}