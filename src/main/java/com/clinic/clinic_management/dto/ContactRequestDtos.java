package com.clinic.clinic_management.dto;

import java.time.LocalDate;
import java.time.LocalDateTime;

public class ContactRequestDtos {

    /** Dữ liệu khách gửi từ form liên hệ / đặt lịch nhanh */
    public static class SubmitRequest {
        public String requestType; // CONTACT, BOOKING
        public String fullName;
        public String phone;
        public String email;
        public String subject;
        public String branch;
        public String specialty;
        public LocalDate preferredDate;
        public String message;
    }

    /** Lễ tân cập nhật tình trạng xử lý */
    public static class HandleRequest {
        public String status; // NEW, IN_PROGRESS, DONE
        public String note;
    }

    public static class Item {
        public Long id;
        public String requestType;
        public String fullName;
        public String phone;
        public String email;
        public String subject;
        public String branch;
        public String specialty;
        public LocalDate preferredDate;
        public String message;
        public String status;
        public String handledByName;
        public String handleNote;
        public LocalDateTime handledAt;
        public LocalDateTime createdAt;
    }
}
