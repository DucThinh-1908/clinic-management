# Ứng dụng chỉ được đọc đúng một đường dẫn bí mật của nó, không ghi, không xem thứ khác.
path "secret/data/clinic-management" {
  capabilities = ["read"]
}
