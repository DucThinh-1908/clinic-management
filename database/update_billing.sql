-- Cập nhật phân hệ hóa đơn cho database clinic_db đã tạo từ trước.
-- Chỉ thêm cột và nới ràng buộc, không sửa hay xóa dữ liệu. Chạy lại nhiều lần vẫn an toàn.
-- Database tạo mới từ init_database.sql hoặc schema.sql đã có sẵn, không cần chạy file này.
BEGIN;

-- Ghi chú hóa đơn (lý do giảm trừ, hoàn tiền, hủy)
ALTER TABLE invoices ADD COLUMN IF NOT EXISTS note VARCHAR(255);

-- Cho phép ghi giao dịch hoàn tiền
ALTER TABLE payments DROP CONSTRAINT IF EXISTS payments_status_check;
ALTER TABLE payments ADD CONSTRAINT payments_status_check
    CHECK (status IN ('SUCCESS', 'FAILED', 'PENDING', 'REFUNDED'));

COMMIT;
