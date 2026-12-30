#!/bin/sh
# Khởi động Vault chế độ server và tự cấu hình. Chạy lại bao nhiêu lần cũng cho cùng kết quả.
#   1. Lần đầu: khởi tạo Vault, lưu khóa mở và token gốc vào /vault/keys (thư mục vault-keys trên máy chủ).
#   2. Mỗi lần khởi động: mở khóa bằng /vault/keys/unseal.key nếu file còn đó.
#   3. Nếu còn /vault/keys/root.token: bật kho bí mật, nhật ký truy cập, quyền chỉ-đọc cho ứng dụng (AppRole),
#      rồi ghi các bí mật lấy từ biến môi trường vào secret/clinic-management.
# Chuyển hai file trong vault-keys ra khỏi máy chủ thì Vault an toàn hơn, nhưng sau mỗi lần khởi động lại
# phải mở khóa bằng tay: docker exec -it clinic-vault vault operator unseal
set -u

export VAULT_ADDR=http://127.0.0.1:8200
KEYS=/vault/keys
APPROLE=/vault/approle
READY=$APPROLE/.ready
ROLE=clinic-app

log() { echo "[vault-init] $*"; }

mkdir -p "$KEYS" "$APPROLE" /vault/file /vault/logs
chmod 700 "$KEYS"
rm -f "$READY"

vault server -config=/vault/config/config.hcl &
VAULT_PID=$!
trap 'kill -TERM $VAULT_PID 2>/dev/null; wait $VAULT_PID; exit 0' TERM INT

# vault status: 0 = đã mở khóa, 2 = đang khóa, 1 = chưa trả lời
tries=0
while :; do
  vault status >/dev/null 2>&1
  code=$?
  if [ "$code" -eq 0 ] || [ "$code" -eq 2 ]; then break; fi
  tries=$((tries + 1))
  if [ "$tries" -gt 60 ]; then log "Vault khong tra loi sau 60 giay"; exit 1; fi
  sleep 1
done

if ! vault operator init -status >/dev/null 2>&1; then
  log "Khoi tao Vault lan dau"
  umask 077
  init_out=$(vault operator init -key-shares=1 -key-threshold=1) || { log "Khoi tao that bai"; exit 1; }
  echo "$init_out" | awk '/^Unseal Key 1:/ {print $4}' > "$KEYS/unseal.key"
  echo "$init_out" | awk '/^Initial Root Token:/ {print $4}' > "$KEYS/root.token"
  unset init_out
  umask 022
  if [ ! -s "$KEYS/unseal.key" ] || [ ! -s "$KEYS/root.token" ]; then log "Khong luu duoc khoa"; exit 1; fi
  log "Da luu khoa mo va token goc vao vault-keys/ (chi root doc duoc)"
fi

if ! vault status >/dev/null 2>&1; then
  if [ -s "$KEYS/unseal.key" ]; then
    vault operator unseal "$(cat "$KEYS/unseal.key")" >/dev/null || { log "Mo khoa that bai"; exit 1; }
    log "Da mo khoa Vault"
  else
    log "Vault dang KHOA va khong co vault-keys/unseal.key. Mo bang tay: docker exec -it clinic-vault vault operator unseal"
    until vault status >/dev/null 2>&1; do sleep 5; done
    log "Vault da duoc mo khoa bang tay"
  fi
fi

if [ -s "$KEYS/root.token" ]; then
  export VAULT_TOKEN
  VAULT_TOKEN=$(cat "$KEYS/root.token")

  vault secrets list 2>/dev/null | grep -q '^secret/' || vault secrets enable -path=secret kv-v2 >/dev/null
  vault audit list 2>/dev/null | grep -q '^file/' || vault audit enable file file_path=/vault/logs/audit.log >/dev/null
  vault policy write "$ROLE" /vault/config/clinic-app-policy.hcl >/dev/null
  vault auth list 2>/dev/null | grep -q '^approle/' || vault auth enable approle >/dev/null
  vault write "auth/approle/role/$ROLE" token_policies="$ROLE" token_ttl=10m token_max_ttl=30m \
    secret_id_ttl=0 secret_id_num_uses=0 >/dev/null

  vault read -field=role_id "auth/approle/role/$ROLE/role-id" > "$APPROLE/role_id"
  # Giữ secret_id cũ nếu còn đăng nhập được, để ứng dụng đang chạy không bị mất quyền
  if [ ! -s "$APPROLE/secret_id" ] || ! VAULT_TOKEN= vault write -field=token auth/approle/login \
        role_id="$(cat "$APPROLE/role_id")" secret_id="$(cat "$APPROLE/secret_id")" >/dev/null 2>&1; then
    vault write -f -field=secret_id "auth/approle/role/$ROLE/secret-id" > "$APPROLE/secret_id"
    log "Da cap secret_id moi cho ung dung"
  fi
  chmod 444 "$APPROLE/role_id" "$APPROLE/secret_id"

  vault kv put secret/clinic-management \
    DB_URL="${DB_URL:-jdbc:postgresql://clinic-postgres:5432/clinic_db}" \
    DB_USERNAME="${DB_USERNAME:-postgres}" \
    DB_PASSWORD="${DB_PASSWORD:-}" \
    KEYCLOAK_ADMIN_PASSWORD="${KEYCLOAK_ADMIN_PASSWORD:-}" \
    SMTP_USER="${SMTP_USER:-}" \
    SMTP_PASSWORD="${SMTP_PASSWORD:-}" >/dev/null || { log "Ghi bi mat that bai"; exit 1; }
  unset VAULT_TOKEN
  log "Da cau hinh quyen chi-doc cho ung dung va nap bi mat"
else
  log "Khong co vault-keys/root.token: giu nguyen cau hinh va bi mat dang co trong Vault"
fi

if [ -s "$APPROLE/role_id" ] && [ -s "$APPROLE/secret_id" ]; then
  touch "$READY"
  log "San sang"
else
  log "Chua co role_id/secret_id cho ung dung: can vault-keys/root.token de cap lan dau"
fi

wait $VAULT_PID
