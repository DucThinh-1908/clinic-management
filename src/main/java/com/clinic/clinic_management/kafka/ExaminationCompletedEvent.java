package com.clinic.clinic_management.kafka;

import java.io.Serializable;
import java.time.LocalDateTime;

public class ExaminationCompletedEvent implements Serializable {
    private Long recordId;
    private String recordCode;
    private Long patientId;
    private Long doctorId;
    private String finalDiagnosis;
    private String icd10Code;
    private String completedAt;

    public ExaminationCompletedEvent() {}

    public ExaminationCompletedEvent(Long recordId, String recordCode, Long patientId, Long doctorId, String finalDiagnosis, String icd10Code) {
        this.recordId = recordId;
        this.recordCode = recordCode;
        this.patientId = patientId;
        this.doctorId = doctorId;
        this.finalDiagnosis = finalDiagnosis;
        this.icd10Code = icd10Code;
        this.completedAt = LocalDateTime.now().toString();
    }

    public Long getRecordId() { return recordId; }
    public void setRecordId(Long recordId) { this.recordId = recordId; }
    public String getRecordCode() { return recordCode; }
    public void setRecordCode(String recordCode) { this.recordCode = recordCode; }
    public Long getPatientId() { return patientId; }
    public void setPatientId(Long patientId) { this.patientId = patientId; }
    public Long getDoctorId() { return doctorId; }
    public void setDoctorId(Long doctorId) { this.doctorId = doctorId; }
    public String getFinalDiagnosis() { return finalDiagnosis; }
    public void setFinalDiagnosis(String finalDiagnosis) { this.finalDiagnosis = finalDiagnosis; }
    public String getIcd10Code() { return icd10Code; }
    public void setIcd10Code(String icd10Code) { this.icd10Code = icd10Code; }
    public String getCompletedAt() { return completedAt; }
    public void setCompletedAt(String completedAt) { this.completedAt = completedAt; }
}