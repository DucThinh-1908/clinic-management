package com.clinic.clinic_management.service;

/**
 * Nhóm vai trò / quyền được dùng từng phân hệ. Không dùng MEDICAL_RECORD_VIEW và APPOINTMENT_MANAGE
 * để nhận diện nhân viên vì tài khoản bệnh nhân cũng có hai quyền này.
 */
public final class StaffAccess {

    private StaffAccess() {}

    public static final String[] ANY_STAFF = {"ROLE_ADMIN", "ROLE_MANAGER", "ROLE_RECEPTIONIST", "ROLE_DOCTOR", "ROLE_NURSE",
            "ROLE_TECHNICIAN", "ROLE_PHARMACIST", "ROLE_CASHIER"};
    public static final String[] MANAGEMENT = {"ROLE_ADMIN", "ROLE_MANAGER"};
    public static final String[] APPOINTMENT = {"ROLE_ADMIN", "ROLE_MANAGER", "ROLE_RECEPTIONIST", "ROLE_DOCTOR", "ROLE_NURSE"};
    public static final String[] QUEUE = {"ROLE_ADMIN", "ROLE_MANAGER", "ROLE_RECEPTIONIST", "ROLE_DOCTOR", "ROLE_NURSE",
            "ROLE_TECHNICIAN", "ROLE_CASHIER"};
    public static final String[] EXAMINATION = {"ROLE_ADMIN", "ROLE_MANAGER", "ROLE_DOCTOR", "ROLE_NURSE", "ROLE_TECHNICIAN",
            "MEDICAL_RECORD_WRITE"};
    /** Chỉ xem: thêm người được kê đơn vì họ cũng mở được trang khám bệnh */
    public static final String[] EXAMINATION_VIEW = {"ROLE_ADMIN", "ROLE_MANAGER", "ROLE_DOCTOR", "ROLE_NURSE", "ROLE_TECHNICIAN",
            "MEDICAL_RECORD_WRITE", "PRESCRIPTION_CREATE"};
    public static final String[] PRINT_SUMMARY = {"ROLE_ADMIN", "ROLE_MANAGER", "ROLE_DOCTOR", "ROLE_NURSE", "ROLE_TECHNICIAN",
            "MEDICAL_RECORD_WRITE", "PRESCRIPTION_CREATE", "ROLE_RECEPTIONIST"};
    public static final String[] PRESCRIBE = {"ROLE_ADMIN", "ROLE_MANAGER", "ROLE_DOCTOR", "ROLE_PHARMACIST", "PRESCRIPTION_CREATE"};
    public static final String[] PRESCRIPTION_VIEW = {"ROLE_ADMIN", "ROLE_MANAGER", "ROLE_DOCTOR", "ROLE_NURSE", "ROLE_TECHNICIAN",
            "ROLE_PHARMACIST", "MEDICAL_RECORD_WRITE", "PRESCRIPTION_CREATE", "DISPENSATION_MANAGE"};
    public static final String[] PHARMACY = {"ROLE_ADMIN", "ROLE_MANAGER", "ROLE_PHARMACIST", "DISPENSATION_MANAGE"};
    public static final String[] BILLING = {"ROLE_ADMIN", "ROLE_MANAGER", "ROLE_CASHIER", "INVOICE_CREATE"};
    public static final String[] REPORT = {"ROLE_ADMIN", "ROLE_MANAGER", "ROLE_DOCTOR", "ROLE_PHARMACIST",
            "MEDICAL_RECORD_WRITE", "DISPENSATION_MANAGE"};
}
