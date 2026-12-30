# Vault chế độ server cho production: dữ liệu mã hóa lưu trên đĩa, chỉ nghe trong mạng nội bộ Docker.
ui            = false
disable_mlock = true
api_addr      = "http://clinic-vault:8200"

storage "file" {
  path = "/vault/file"
}

listener "tcp" {
  address     = "0.0.0.0:8200"
  tls_disable = 1
}
