package com.clinic.clinic_management.kafka;

import com.clinic.clinic_management.dto.BillingDtos.CreateInvoiceRequest;
import com.clinic.clinic_management.entity.Prescription;
import com.clinic.clinic_management.repository.PrescriptionRepository;
import com.clinic.clinic_management.service.BillingService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@Component
public class ClinicRealtimeConsumers {

    @Autowired
    private BillingService billingService;

    @Autowired
    private PrescriptionRepository prescriptionRepository;

    // =========================================================================
    // 1. CONSUMER THU NGÂN: TỰ ĐỘNG TẠO HÓA ĐƠN THẬT VÀO DATABASE
    // =========================================================================
    @KafkaListener(topics = ClinicEventProducer.TOPIC_EXAM_COMPLETED, groupId = "billing-auto-invoice-group")
    public void handleAutoCreateInvoice(String message) {
        try {
            Long recordId = extractLongField(message, "recordId");
            if (recordId != null) {
                // Tự động gọi BillingService để tạo hóa đơn thật
                CreateInvoiceRequest invoiceReq = new CreateInvoiceRequest();
                invoiceReq.setMedicalRecordId(recordId);
                invoiceReq.setNote("Tự động tạo hóa đơn từ sự kiện khám bệnh Kafka");

                billingService.createInvoiceFromMedicalRecord(invoiceReq);
                System.out.println("<<< [KAFKA - THU NGÂN THÀNH CÔNG] Đã tự động lập Hóa đơn viện phí cho bệnh án ID: " + recordId);
            }
        } catch (Exception e) {
            System.err.println("<<< [KAFKA - THU NGÂN] Không thể tự tạo hóa đơn: " + e.getMessage());
        }
    }

    // =========================================================================
    // 2. CONSUMER NHÀ THUỐC: SẴN SÀNG ĐƠN THUỐC CHO DƯỢC SĨ
    // =========================================================================
    @KafkaListener(topics = ClinicEventProducer.TOPIC_EXAM_COMPLETED, groupId = "pharmacy-auto-prep-group")
    public void handleAutoPreparePrescription(String message) {
        try {
            Long recordId = extractLongField(message, "recordId");
            if (recordId != null) {
                List<Prescription> prescriptions = prescriptionRepository.findByMedicalRecordId(recordId);
                for (Prescription p : prescriptions) {
                    System.out.println("<<< [KAFKA - NHÀ THUỐC] Đơn thuốc " + p.getPrescriptionCode() + " đã sẵn sàng cấp phát!");
                }
            }
        } catch (Exception e) {
            System.err.println("<<< [KAFKA - NHÀ THUỐC] Lỗi xử lý đơn thuốc: " + e.getMessage());
        }
    }

    private Long extractLongField(String json, String field) {
        Pattern pattern = Pattern.compile("\"" + field + "\":(\\d+)");
        Matcher matcher = pattern.matcher(json);
        if (matcher.find()) {
            return Long.parseLong(matcher.group(1));
        }
        return null;
    }
}