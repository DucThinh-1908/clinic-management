-- Cập nhật phân hệ chấm công cho database clinic_db đã tạo từ trước.
-- Không xóa dữ liệu. Chạy lại nhiều lần vẫn an toàn.
-- Database tạo mới từ init_database.sql hoặc schema.sql đã có sẵn, không cần chạy file này.
BEGIN;

-- Chấm công theo từng ca thay vì mỗi ngày một dòng
ALTER TABLE attendances DROP CONSTRAINT IF EXISTS uk_staff_date;
ALTER TABLE attendances DROP CONSTRAINT IF EXISTS uk_att_schedule;
ALTER TABLE attendances ADD CONSTRAINT uk_att_schedule UNIQUE (schedule_id);
CREATE UNIQUE INDEX IF NOT EXISTS uk_att_unscheduled ON attendances (staff_id, attendance_date) WHERE schedule_id IS NULL;

-- Thêm trạng thái "ngoài lịch"
ALTER TABLE attendances DROP CONSTRAINT IF EXISTS attendances_status_check;
ALTER TABLE attendances ADD CONSTRAINT attendances_status_check
    CHECK (status IN ('ON_TIME', 'LATE', 'EARLY_LEAVE', 'LATE_AND_EARLY_LEAVE', 'ABSENT', 'UNSCHEDULED'));
UPDATE attendances SET status = 'UNSCHEDULED' WHERE schedule_id IS NULL AND status = 'ON_TIME';

-- Người sửa công và lý do
ALTER TABLE attendances ADD COLUMN IF NOT EXISTS adjusted_by BIGINT;
ALTER TABLE attendances ADD COLUMN IF NOT EXISTS adjust_reason VARCHAR(255);
ALTER TABLE attendances ADD COLUMN IF NOT EXISTS adjusted_at TIMESTAMP;
ALTER TABLE attendances DROP CONSTRAINT IF EXISTS fk_att_adjuster;
ALTER TABLE attendances ADD CONSTRAINT fk_att_adjuster FOREIGN KEY (adjusted_by) REFERENCES users(id) ON DELETE SET NULL;

-- Người duyệt nghỉ/đổi ca là tài khoản (admin có thể không có hồ sơ nhân viên).
-- Cột reviewer_id xưa nay vẫn lưu mã tài khoản, chỉ có ràng buộc cũ trỏ nhầm sang bảng staff, nên không đổi giá trị.
-- Người duyệt mà tài khoản đã bị xóa thì để trống (đúng như ON DELETE SET NULL), nếu không ràng buộc mới không tạo được.
ALTER TABLE leave_swap_requests DROP CONSTRAINT IF EXISTS fk_lsr_reviewer;
UPDATE leave_swap_requests SET reviewer_id = NULL
WHERE reviewer_id IS NOT NULL AND reviewer_id NOT IN (SELECT id FROM users);
ALTER TABLE leave_swap_requests ADD CONSTRAINT fk_lsr_reviewer FOREIGN KEY (reviewer_id) REFERENCES users(id) ON DELETE SET NULL;

COMMIT;
