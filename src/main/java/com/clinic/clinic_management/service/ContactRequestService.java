package com.clinic.clinic_management.service;

import com.clinic.clinic_management.dto.ContactRequestDtos.HandleRequest;
import com.clinic.clinic_management.dto.ContactRequestDtos.Item;
import com.clinic.clinic_management.dto.ContactRequestDtos.SubmitRequest;
import com.clinic.clinic_management.entity.ContactRequest;
import com.clinic.clinic_management.repository.ContactRequestRepository;
import com.clinic.clinic_management.repository.UserRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;

/** Lưu và xử lý yêu cầu khách gửi từ form liên hệ và form đặt lịch nhanh trên website. */
@Service
public class ContactRequestService {

    private static final Set<String> STATUSES = Set.of("NEW", "IN_PROGRESS", "DONE");
    // Form công khai: mỗi địa chỉ gửi tối đa 5 yêu cầu trong 10 phút
    private static final int MAX_PER_WINDOW = 5;
    private static final long WINDOW_MILLIS = 10 * 60 * 1000L;

    private final ContactRequestRepository repository;
    private final UserRepository userRepository;
    private final Map<String, Deque<Long>> recentBySender = new ConcurrentHashMap<>();

    public ContactRequestService(ContactRequestRepository repository, UserRepository userRepository) {
        this.repository = repository;
        this.userRepository = userRepository;
    }

    @Transactional
    public Item submit(SubmitRequest req, Long userId, String senderKey) {
        if (req == null) {
            throw new IllegalArgumentException("Thiếu thông tin yêu cầu");
        }
        String type = "BOOKING".equalsIgnoreCase(req.requestType) ? "BOOKING" : "CONTACT";
        String fullName = clean(req.fullName, 150);
        String phone = clean(req.phone, 20);
        String email = clean(req.email, 150);
        String message = clean(req.message, 2000);

        if (fullName == null) {
            throw new IllegalArgumentException("Vui lòng nhập họ và tên");
        }
        if (phone == null || !phone.matches("^[0-9+][0-9 .-]{7,18}$")) {
            throw new IllegalArgumentException("Số điện thoại không hợp lệ");
        }
        if (email != null && !MailService.isValidEmail(email)) {
            throw new IllegalArgumentException("Địa chỉ email không hợp lệ");
        }
        if ("CONTACT".equals(type) && message == null) {
            throw new IllegalArgumentException("Vui lòng nhập nội dung cần tư vấn");
        }
        if ("BOOKING".equals(type)) {
            if (req.preferredDate == null) {
                throw new IllegalArgumentException("Vui lòng chọn ngày khám mong muốn");
            }
            if (req.preferredDate.isBefore(LocalDate.now())) {
                throw new IllegalArgumentException("Ngày khám mong muốn không được ở quá khứ");
            }
        }
        if (!allowSender(senderKey)) {
            throw new IllegalStateException("Bạn đã gửi nhiều yêu cầu liên tiếp. Vui lòng thử lại sau ít phút hoặc gọi tổng đài.");
        }

        ContactRequest r = new ContactRequest();
        r.setRequestType(type);
        r.setFullName(fullName);
        r.setPhone(phone);
        r.setEmail(email);
        r.setSubject(clean(req.subject, 200));
        r.setBranch(clean(req.branch, 100));
        r.setSpecialty(clean(req.specialty, 150));
        r.setPreferredDate(req.preferredDate);
        r.setMessage(message);
        r.setUserId(userId);
        r.setStatus("NEW");
        return toItem(repository.save(r));
    }

    @Transactional(readOnly = true)
    public List<Item> list(String status) {
        List<ContactRequest> rows = (status == null || status.isBlank())
                ? repository.findTop200ByOrderByCreatedAtDesc()
                : repository.findTop200ByStatusOrderByCreatedAtDesc(status.toUpperCase());
        return rows.stream().map(this::toItem).collect(Collectors.toList());
    }

    @Transactional(readOnly = true)
    public long countNew() {
        return repository.countByStatus("NEW");
    }

    @Transactional
    public Item handle(Long id, HandleRequest req, Long actorUserId) {
        ContactRequest r = repository.findById(id)
                .orElseThrow(() -> new IllegalArgumentException("Không tìm thấy yêu cầu ID: " + id));
        String status = req != null && req.status != null ? req.status.trim().toUpperCase() : "";
        if (!STATUSES.contains(status)) {
            throw new IllegalArgumentException("Trạng thái xử lý không hợp lệ");
        }
        r.setStatus(status);
        r.setHandleNote(req.note != null ? clean(req.note, 255) : r.getHandleNote());
        if ("NEW".equals(status)) {
            r.setHandledBy(null);
            r.setHandledAt(null);
        } else {
            r.setHandledBy(actorUserId);
            r.setHandledAt(LocalDateTime.now());
        }
        return toItem(repository.save(r));
    }

    private boolean allowSender(String senderKey) {
        if (senderKey == null || senderKey.isBlank()) {
            return true;
        }
        long now = System.currentTimeMillis();
        if (recentBySender.size() > 5000) {
            recentBySender.values().removeIf(q -> q.isEmpty() || now - q.peekLast() > WINDOW_MILLIS);
        }
        Deque<Long> times = recentBySender.computeIfAbsent(senderKey, k -> new ArrayDeque<>());
        synchronized (times) {
            while (!times.isEmpty() && now - times.peekFirst() > WINDOW_MILLIS) {
                times.pollFirst();
            }
            if (times.size() >= MAX_PER_WINDOW) {
                return false;
            }
            times.addLast(now);
            return true;
        }
    }

    private static String clean(String value, int max) {
        if (value == null) {
            return null;
        }
        String v = value.trim();
        if (v.isEmpty()) {
            return null;
        }
        return v.length() > max ? v.substring(0, max) : v;
    }

    private Item toItem(ContactRequest r) {
        Item i = new Item();
        i.id = r.getId();
        i.requestType = r.getRequestType();
        i.fullName = r.getFullName();
        i.phone = r.getPhone();
        i.email = r.getEmail();
        i.subject = r.getSubject();
        i.branch = r.getBranch();
        i.specialty = r.getSpecialty();
        i.preferredDate = r.getPreferredDate();
        i.message = r.getMessage();
        i.status = r.getStatus();
        i.handleNote = r.getHandleNote();
        i.handledAt = r.getHandledAt();
        i.createdAt = r.getCreatedAt();
        if (r.getHandledBy() != null) {
            userRepository.findById(r.getHandledBy()).ifPresent(u -> i.handledByName = u.getUsername());
        }
        return i;
    }
}
