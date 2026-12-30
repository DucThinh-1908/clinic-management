package com.clinic.clinic_management.config;

import com.clinic.clinic_management.service.AppointmentService;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;

/**
 * Định kỳ nhắc lịch hẹn sắp tới giờ khám qua email.
 * Tắt bằng app.reminder.auto-enabled=false (các bài test tắt sẵn).
 */
@Configuration
@EnableScheduling
@ConditionalOnProperty(name = "app.reminder.auto-enabled", havingValue = "true", matchIfMissing = true)
public class ReminderScheduler {

    private final AppointmentService appointmentService;
    private final int hoursBefore;

    public ReminderScheduler(AppointmentService appointmentService,
                             @Value("${app.reminder.hours-before:24}") int hoursBefore) {
        this.appointmentService = appointmentService;
        this.hoursBefore = hoursBefore;
    }

    @Scheduled(initialDelay = 60_000, fixedDelay = 600_000)
    public void remindUpcomingAppointments() {
        try {
            int handled = appointmentService.sendDueReminders(hoursBefore);
            if (handled > 0) {
                System.out.println("Đã tự nhắc " + handled + " lịch hẹn sắp tới giờ khám");
            }
        } catch (RuntimeException e) {
            System.err.println("Tác vụ nhắc lịch hẹn gặp lỗi: " + e.getMessage());
        }
    }
}
