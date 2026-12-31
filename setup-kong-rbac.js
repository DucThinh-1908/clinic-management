/**
 * Script tự động cấu hình Kong API Gateway (Database Mode) cho CarePlus Clinic:
 * 1. Kiểm tra chữ ký token của Keycloak bằng plugin jwt có sẵn của Kong (khóa công khai lấy từ realm).
 * 2. Tạo các Gateway Service và Route; mỗi phân hệ có danh sách vai trò/quyền được phép, lưu ở tag "allow:<tên>" của service
 *    (sửa được trên Kong Manager, localhost:8002). Vai trò chỉ được đọc từ token ĐÃ qua kiểm tra chữ ký.
 * 3. Giới hạn tần suất gọi theo địa chỉ IP cho toàn bộ cổng, chặt hơn cho form công khai; giới hạn kích thước yêu cầu.
 *
 * Kong chỉ là lớp lọc thô ở cổng; quyền chi tiết vẫn do ứng dụng kiểm tra (SecurityConfig).
 */

const KONG_ADMIN = process.env.KONG_ADMIN || 'http://localhost:8001';
const APP_UPSTREAM = process.env.APP_UPSTREAM || 'http://host.docker.internal:8080';
const KEYCLOAK_URL = process.env.KEYCLOAK_URL || 'http://localhost:8081';
const REALM = process.env.KEYCLOAK_REALM || 'clinic-realm';
// Client được phép phát token cho ứng dụng (claim "azp" trong token)
const JWT_CLIENTS = (process.env.KONG_JWT_CLIENTS || 'clinic-frontend').split(',').map((s) => s.trim()).filter(Boolean);
const RATE_PER_MINUTE = Number(process.env.KONG_RATE_PER_MINUTE || 1200);
const PUBLIC_FORM_PER_MINUTE = Number(process.env.KONG_PUBLIC_FORM_PER_MINUTE || 10);
// Ứng dụng chỉ nhận JSON, không có tải tệp lên: yêu cầu lớn hơn mức này bị từ chối ngay ở cổng
const MAX_BODY_MB = Number(process.env.KONG_MAX_BODY_MB || 2);

const TOKEN_CONSUMER = 'keycloak-token';
const GUEST_CONSUMER = 'khach-chua-dang-nhap';
const OLD_ROLES = ['admin', 'manager', 'doctor', 'pharmacist', 'cashier', 'receptionist', 'nurse', 'patient'];

async function kongReq(path, method = 'GET', body = null) {
  const opts = {
    method,
    headers: { 'Content-Type': 'application/json' },
  };
  if (body) opts.body = JSON.stringify(body);
  const res = await fetch(`${KONG_ADMIN}${path}`, opts);
  const text = await res.text();
  try {
    return { status: res.status, data: JSON.parse(text) };
  } catch {
    return { status: res.status, data: text };
  }
}

/** Gọi Kong và dừng hẳn nếu bị từ chối: cấu hình bảo mật áp dụng dở dang còn tệ hơn không áp dụng */
async function kongMust(path, method, body) {
  const res = await kongReq(path, method, body);
  if (res.status >= 300) {
    throw new Error(`Kong tu choi ${method} ${path}: ${res.status} ${JSON.stringify(res.data).slice(0, 300)}`);
  }
  return res;
}

/** Khóa công khai đang dùng để ký token của realm, dạng PEM */
async function fetchRealmPublicKey() {
  const res = await fetch(`${KEYCLOAK_URL}/realms/${REALM}`);
  if (!res.ok) throw new Error(`Khong doc duoc realm ${REALM} tai ${KEYCLOAK_URL}: ${res.status}`);
  const key = (await res.json()).public_key;
  if (!key) throw new Error(`Realm ${REALM} khong tra ve khoa cong khai`);
  return `-----BEGIN PUBLIC KEY-----\n${key.match(/.{1,64}/g).join('\n')}\n-----END PUBLIC KEY-----`;
}

// Các vai trò và quyền được phép cho từng phân hệ là TẬP BAO của quy tắc trong SecurityConfig:
// Kong không được chặn người mà ứng dụng cho phép. 'signed-in' = mọi tài khoản đã đăng nhập.
const services = [
  {
    name: 'auth-service',
    url: `${APP_UPSTREAM}/api/auth`,
    tags: ['security', 'auth'],
    routes: [{ name: 'auth-api-route', paths: ['/api/auth'], strip_path: true }],
    allow: null, // Đồng bộ đăng nhập / đăng xuất: ứng dụng tự kiểm tra token
  },
  {
    // Các API mà ứng dụng mở cho khách chưa đăng nhập (trang đặt lịch, bảng gọi số, danh sách khoa)
    name: 'public-api-service',
    url: APP_UPSTREAM,
    tags: ['public'],
    routes: [
      {
        name: 'public-lookup-route',
        strip_path: false,
        paths: ['/api/queue/public-board', '/api/departments', '/api/services', '/api/rooms',
          '/api/appointments/slots', '/api/appointments/departments', '/api/appointments/last-slot', '/api/appointments/doctors',
          '/api/medical-examination/services', '/api/medical-examination/service-categories',
          '/api/staff-scheduling/departments', '/api/staff-scheduling/rooms'],
      },
      // Form liên hệ / đặt lịch nhanh: ai cũng gửi được nên giới hạn chặt để tránh bị gửi rác
      { name: 'public-contact-route', paths: ['/api/public'], strip_path: false, perMinute: PUBLIC_FORM_PER_MINUTE },
    ],
    allow: null,
  },
  {
    // Bệnh nhân xem dữ liệu của chính mình nằm trong các phân hệ vốn chỉ dành cho nhân viên
    name: 'patient-own-data-service',
    url: APP_UPSTREAM,
    tags: ['clinical', 'patient', 'rbac'],
    routes: [{
      name: 'patient-own-data-route',
      strip_path: false,
      paths: ['/api/billing/invoices/patient', '/api/pharmacy/prescriptions/patient',
        '/api/medical-examination/vital-signs/history', '~/api/medical-examination/[^/]+/patient/'],
    }],
    allow: ['signed-in'],
  },
  {
    name: 'admin-rbac-service',
    url: APP_UPSTREAM,
    tags: ['security', 'admin', 'rbac'],
    routes: [
      { name: 'admin-accounts-route', paths: ['/api/admin/accounts'], strip_path: false },
      { name: 'admin-roles-permissions-route', paths: ['/api/admin/roles-permissions'], strip_path: false },
      { name: 'admin-audit-logs-route', paths: ['/api/admin/access-logs'], strip_path: false },
    ],
    allow: ['admin', 'manager', 'user_view', 'user_create', 'user_lock', 'role_assign', 'role_manage', 'record_access_view'],
  },
  {
    name: 'pharmacy-inventory-service',
    url: `${APP_UPSTREAM}/api/pharmacy`,
    tags: ['pharmacy', 'inventory', 'rbac'],
    routes: [{ name: 'pharmacy-dispensation-route', paths: ['/api/pharmacy'], strip_path: true }],
    allow: ['admin', 'manager', 'doctor', 'nurse', 'technician', 'pharmacist',
      'medical_record_write', 'prescription_create', 'dispensation_manage'],
  },
  {
    name: 'medical-examination-service',
    url: `${APP_UPSTREAM}/api/medical-examination`,
    tags: ['clinical', 'doctor', 'rbac'],
    routes: [{ name: 'clinical-examination-route', paths: ['/api/medical-examination'], strip_path: true }],
    allow: ['admin', 'manager', 'doctor', 'nurse', 'technician', 'receptionist', 'medical_record_write', 'prescription_create'],
  },
  {
    name: 'billing-payment-service',
    url: `${APP_UPSTREAM}/api/billing`,
    tags: ['finance', 'billing', 'rbac'],
    routes: [{ name: 'billing-invoice-route', paths: ['/api/billing'], strip_path: true }],
    allow: ['admin', 'manager', 'cashier', 'invoice_create'],
  },
  {
    name: 'reception-queue-service',
    url: `${APP_UPSTREAM}/api/queue`,
    tags: ['clinical', 'queue', 'rbac'],
    routes: [{ name: 'reception-queue-route', paths: ['/api/queue'], strip_path: true }],
    allow: ['admin', 'manager', 'receptionist', 'doctor', 'nurse', 'technician', 'cashier'],
  },
  {
    name: 'patient-emr-service',
    url: APP_UPSTREAM,
    tags: ['clinical', 'emr', 'rbac'],
    routes: [{ name: 'patient-management-route', paths: ['/api/patients', '/api/medical-records'], strip_path: false }],
    allow: ['signed-in'],
  },
  {
    name: 'appointment-scheduling-service',
    url: `${APP_UPSTREAM}/api/appointments`,
    tags: ['clinical', 'booking', 'rbac'],
    routes: [{ name: 'appointment-booking-route', paths: ['/api/appointments'], strip_path: true }],
    allow: ['signed-in'],
  },
  {
    name: 'staff-scheduling-service',
    url: APP_UPSTREAM,
    tags: ['hr', 'scheduling', 'rbac'],
    routes: [{ name: 'staff-schedule-route', paths: ['/api/staff-scheduling'], strip_path: false }],
    allow: ['signed-in'],
  },
  {
    name: 'reports-analytics-service',
    url: `${APP_UPSTREAM}/api/reports`,
    tags: ['analytics', 'reports', 'rbac'],
    routes: [{ name: 'analytics-report-route', paths: ['/api/reports'], strip_path: true }],
    allow: ['admin', 'manager', 'doctor', 'pharmacist', 'medical_record_write', 'dispensation_manage'],
  },
  {
    name: 'careplus-web-portal',
    url: APP_UPSTREAM,
    tags: ['frontend', 'ui'],
    routes: [
      { name: 'web-admin-accounts-route', paths: ['/admin/tai-khoan'], strip_path: false },
      { name: 'web-admin-permissions-route', paths: ['/admin/phan-quyen'], strip_path: false },
      { name: 'web-admin-audit-logs-route', paths: ['/admin/nhat-ky-ho-so'], strip_path: false },
      { name: 'web-patient-portal-route', paths: ['/quan-ly-benh-nhan', '/ho-so-benh-nhan', '/patient-portal'], strip_path: false },
      { name: 'web-clinical-route', paths: ['/kham-benh', '/phong-kham-bac-si', '/phong-kham', '/ghi-nhan-sinh-hieu'], strip_path: false },
      { name: 'web-pharmacy-route', paths: ['/kho-thuoc', '/duoc-kho-thuoc', '/cap-phat-thuoc', '/nha-thuoc', '/ke-don-thuoc'], strip_path: false },
      { name: 'web-billing-route', paths: ['/thu-ngan', '/vien-phi', '/thanh-toan', '/hoa-don', '/bang-gia-dich-vu'], strip_path: false },
      { name: 'web-reception-route', paths: ['/tiep-don', '/hang-cho', '/tiep-don-xep-hang', '/man-hinh-goi-so'], strip_path: false },
      { name: 'web-appointment-route', paths: ['/dat-lich-kham', '/lich-hen', '/dat-lich', '/quan-ly-lich-hen'], strip_path: false },
      { name: 'web-hr-scheduling-route', paths: ['/quan-ly-nhan-su', '/quan-ly-chuyen-khoa', '/lich-lam-viec', '/cham-cong', '/dang-ky-ca'], strip_path: false },
      { name: 'web-analytics-reports-route', paths: ['/bao-cao', '/thong-ke', '/dashboard-quan-ly', '/bao-cao-doanh-thu', '/bao-cao-duoc'], strip_path: false },
      { name: 'web-auth-route', paths: ['/dang-nhap', '/login', '/dang-ky', '/register', '/quen-mat-khau', '/forgot-password'], strip_path: false },
      { name: 'careplus-spa-route', paths: ['/'], strip_path: false },
    ],
    allow: null,
  },
  {
    name: 'keycloak-iam-service',
    url: 'http://clinic-keycloak:8080',
    tags: ['security', 'iam', 'keycloak'],
    routes: [{ name: 'keycloak-sso-route', paths: ['/realms', '/resources'], strip_path: false }],
    allow: null,
  },
];

// Chạy SAU plugin jwt. Plugin jwt đã kiểm tra chữ ký và hạn dùng: có credential nghĩa là token thật.
// Vai trò và quyền chỉ được đọc từ token đó; không tin bất kỳ header nào do người gọi tự gửi.
const roleGateLua = `
if kong.request.get_method() == "OPTIONS" then return end

local service = kong.router.get_service()
local allow = {}
for _, tag in ipairs((service and service.tags) or {}) do
  local name = tag:match("^allow:(.+)$")
  if name then allow[name:lower()] = true end
end

local function deny(status, message)
  return kong.response.exit(status, { success = false, message = message })
end

local verified = kong.client.get_credential() ~= nil
if not verified then
  return deny(401, "Phiên đăng nhập không hợp lệ hoặc đã hết hạn. Vui lòng đăng nhập lại.")
end
if allow["signed-in"] then return end

local token = kong.ctx.shared.authenticated_jwt_token or ""
local segment = token:match("^[^.]+%.([^.]+)%.")
local payload = ""
if segment then
  local b64 = segment:gsub("-", "+"):gsub("_", "/")
  local rem = #b64 % 4
  if rem > 0 then b64 = b64 .. string.rep("=", 4 - rem) end
  payload = ngx.decode_base64(b64) or ""
end

-- Chỉ đọc đúng hai mảng do Keycloak ghi; chuỗi do người dùng nhập (tên, email) luôn bị thoát dấu nháy nên không giả được
local lists = {
  payload:match('"realm_access":{"roles":%[(.-)%]'),
  payload:match('"permissions":%[(.-)%]'),
}
for i = 1, 2 do
  for name in (lists[i] or ""):gmatch('"([^"]+)"') do
    if allow[name:lower()] then return end
  end
end
return deny(403, "Tài khoản của bạn không có quyền dùng chức năng này.")
`;

async function upsertPlugin(scopePath, list, name, config, extra = {}) {
  const existing = list.find((p) => p.name === name);
  if (existing) {
    await kongMust(`/plugins/${existing.id}`, 'PATCH', { config, enabled: true, ...extra });
  } else {
    await kongMust(`${scopePath}/plugins`, 'POST', { name, config, ...extra });
  }
}

function rateLimitConfig(perMinute) {
  return {
    minute: perMinute,
    policy: 'local',
    // Caddy đứng trước Kong ghi IP thật của khách vào X-Forwarded-For; không có header thì Kong dùng IP kết nối
    limit_by: 'header',
    header_name: 'X-Forwarded-For',
    fault_tolerant: true,
    hide_client_headers: false,
    error_code: 429,
    error_message: 'Ban gui qua nhieu yeu cau. Vui long thu lai sau it phut.',
  };
}

async function main() {
  console.log('=== BAT DAU KHOI TAO KONG API GATEWAY ===');

  const statusRes = await kongReq('/status');
  if (statusRes.status !== 200) {
    console.error(`Khong ket noi duoc Kong Admin API tai ${KONG_ADMIN}. Hay dam bao Docker container clinic-kong-gateway dang chay!`);
    process.exit(1);
  }

  // 1. Khóa công khai của realm: Kong dùng để kiểm tra chữ ký của mọi token
  const publicKey = await fetchRealmPublicKey();
  await kongMust(`/consumers/${TOKEN_CONSUMER}`, 'PUT', { username: TOKEN_CONSUMER, tags: ['keycloak'] });
  const guest = await kongMust(`/consumers/${GUEST_CONSUMER}`, 'PUT', { username: GUEST_CONSUMER, tags: ['guest'] });
  const oldCreds = await kongReq(`/consumers/${TOKEN_CONSUMER}/jwt`);
  for (const cred of oldCreds.data?.data || []) {
    await kongMust(`/consumers/${TOKEN_CONSUMER}/jwt/${cred.id}`, 'DELETE');
  }
  for (const clientId of JWT_CLIENTS) {
    await kongMust(`/consumers/${TOKEN_CONSUMER}/jwt`, 'POST', { key: clientId, algorithm: 'RS256', rsa_public_key: publicKey });
  }
  console.log(`[Token] Kong kiem tra chu ky token cua realm ${REALM}, client: ${JWT_CLIENTS.join(', ')}`);

  // Vault chỉ được truy cập trong mạng nội bộ: gỡ route công khai /v1/secret mà các bản cài trước đã tạo
  await kongReq('/routes/vault-api-route', 'DELETE');
  await kongReq('/services/hashicorp-vault-service', 'DELETE');

  // 2. Service, route và lớp lọc vai trò
  for (const svc of services) {
    const allowTags = (svc.allow || []).map((a) => `allow:${a}`);
    await kongMust(`/services/${svc.name}`, 'PUT', {
      name: svc.name,
      url: svc.url,
      tags: [...svc.tags, ...allowTags],
    });

    for (const rt of svc.routes) {
      await kongMust(`/services/${svc.name}/routes/${rt.name}`, 'PUT', {
        name: rt.name,
        paths: rt.paths,
        strip_path: rt.strip_path,
      });
      if (rt.perMinute) {
        const routePlugins = (await kongReq(`/routes/${rt.name}/plugins`)).data?.data || [];
        await upsertPlugin(`/routes/${rt.name}`, routePlugins, 'rate-limiting', rateLimitConfig(rt.perMinute));
      }
    }

    let list = (await kongReq(`/services/${svc.name}/plugins`)).data?.data || [];
    // Gỡ lớp lọc cũ: nó đọc vai trò từ token chưa kiểm tra chữ ký và từ header X-User-Roles do người gọi tự gửi
    for (const old of list.filter((p) => ['pre-function', 'key-auth', 'acl'].includes(p.name))) {
      await kongMust(`/plugins/${old.id}`, 'DELETE');
    }
    list = list.filter((p) => !['pre-function', 'key-auth', 'acl'].includes(p.name));

    if (svc.allow && svc.allow.length > 0) {
      await upsertPlugin(`/services/${svc.name}`, list, 'jwt', {
        key_claim_name: 'azp',
        claims_to_verify: ['exp'],
        header_names: ['authorization'],
        uri_param_names: [],
        cookie_names: [],
        // Token sai, hết hạn hoặc không có: coi là khách, lớp lọc phía sau trả 401
        anonymous: guest.data.id,
      }, { instance_name: `jwt-${svc.name}` });
      await upsertPlugin(`/services/${svc.name}`, list, 'post-function', { access: [roleGateLua] },
        { instance_name: `role-gate-${svc.name}` });
    } else {
      for (const stale of list.filter((p) => ['jwt', 'post-function'].includes(p.name))) {
        await kongMust(`/plugins/${stale.id}`, 'DELETE');
      }
    }

    console.log(`[Gateway Service] Da cau hinh: ${svc.name} ${svc.allow ? '-> cho phep: [' + svc.allow.join(', ') + ']' : '(ung dung tu kiem tra)'}`);
  }

  // Gỡ consumer theo vai trò của cách làm cũ (kèm khóa nội bộ đoán được "internal-key-<vai trò>")
  for (const role of OLD_ROLES) {
    await kongReq(`/consumers/role-${role}`, 'DELETE');
  }
  // Route /api/departments trước đây nằm chung với lịch làm việc và bị chặn với khách
  // (đã chuyển sang public-lookup-route)

  // 3. Giới hạn tần suất cho toàn bộ cổng
  const allPlugins = (await kongReq('/plugins?size=1000')).data?.data || [];
  const globalPlugins = allPlugins.filter((p) => !p.service && !p.route && !p.consumer);
  await upsertPlugin('', globalPlugins, 'rate-limiting', rateLimitConfig(RATE_PER_MINUTE));
  await upsertPlugin('', globalPlugins, 'request-size-limiting',
    { allowed_payload_size: MAX_BODY_MB, size_unit: 'megabytes', require_content_length: false });
  console.log(`[Kich thuoc] Tu choi yeu cau lon hon ${MAX_BODY_MB} MB`);
  console.log(`[Rate limit] ${RATE_PER_MINUTE} yeu cau/phut moi dia chi IP; form cong khai ${PUBLIC_FORM_PER_MINUTE}/phut`);

  console.log('===============================================================');
  console.log('HOAN TAT! Kong Manager: http://localhost:8002 (sua tag "allow:<vai tro>" cua service de doi quyen)');
  console.log('===============================================================');
}

main().catch((err) => {
  console.error('Loi:', err.message || err);
  process.exit(1);
});
