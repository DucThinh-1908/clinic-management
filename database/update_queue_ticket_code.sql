-- Sửa lỗi cấp số thứ tự cho database clinic_db đã tạo từ trước.
-- Mã phiếu (ví dụ P101-001) đếm lại từ 001 mỗi ngày, nhưng ràng buộc cũ bắt mã phải khác nhau trên toàn bảng,
-- nên từ ngày thứ hai một phòng không cấp được số nữa. Ràng buộc mới chỉ yêu cầu mã khác nhau trong cùng một ngày.
-- Không xóa dữ liệu. Chạy lại nhiều lần vẫn an toàn.
-- Database tạo mới từ init_database.sql hoặc schema.sql đã có sẵn, không cần chạy file này.
BEGIN;

ALTER TABLE queue_tickets DROP CONSTRAINT IF EXISTS queue_tickets_ticket_code_key;
ALTER TABLE queue_tickets DROP CONSTRAINT IF EXISTS uk_queue_ticket_code_per_day;
ALTER TABLE queue_tickets ADD CONSTRAINT uk_queue_ticket_code_per_day UNIQUE (queue_date, ticket_code);

COMMIT;
