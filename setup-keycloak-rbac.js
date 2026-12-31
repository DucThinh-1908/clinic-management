// setup-keycloak-rbac.js - Tự động khởi tạo Realm, Client, Roles, Permissions, Mapper & Tài khoản mẫu trên Keycloak (hỗ trợ cả local & VPS)
const KEYCLOAK_URL = process.env.KEYCLOAK_URL || 'http://localhost:8081';
const KEYCLOAK_ADMIN = process.env.KEYCLOAK_ADMIN || 'admin';
const KEYCLOAK_ADMIN_PASSWORD = process.env.KEYCLOAK_ADMIN_PASSWORD || 'admin_password';
const APP_URL = (process.env.APP_URL || 'http://localhost:8000').replace(/\/+$/, '');
const REALM = process.env.KEYCLOAK_REALM || 'clinic-realm';

// Máy chủ gửi email của Keycloak (dùng cho "Quên mật khẩu"). Chạy local không đặt biến nào thì dùng hộp thư thử Mailpit
// trong docker-compose.keycloak.yml; trên VPS đặt SMTP_HOST... trong .env.prod, để trống SMTP_HOST thì tắt quên mật khẩu.
// Tài khoản mẫu: mặc định có tạo (máy phát triển). Production đặt SEED_DEMO_USERS=false để không tạo.
// Nếu vẫn cần tạo trên máy chủ thật, đặt SEED_USER_PASSWORD: tài khoản mới dùng mật khẩu đó và buộc đổi ở lần đăng nhập đầu.
const SEED_DEMO_USERS = (process.env.SEED_DEMO_USERS ?? 'true').toLowerCase() !== 'false';
const SEED_USER_PASSWORD = process.env.SEED_USER_PASSWORD || '';
const SMTP_HOST = process.env.SMTP_HOST ?? 'mailpit';
const SMTP_PORT = process.env.SMTP_PORT || (process.env.SMTP_HOST ? '587' : '1025');
const SMTP_USER = process.env.SMTP_USER || '';
const SMTP_PASSWORD = process.env.SMTP_PASSWORD || '';
const SMTP_FROM = process.env.SMTP_FROM || 'no-reply@careplusclinic.vn';
const SMTP_ENCRYPTION = (process.env.SMTP_ENCRYPTION || (process.env.SMTP_HOST ? 'starttls' : 'none')).toLowerCase();
const CLIENT_ID_NAME = 'clinic-frontend';

const PERMISSIONS = [
  { name: 'USER_VIEW', description: 'Xem danh sách tài khoản' },
  { name: 'USER_CREATE', description: 'Tạo tài khoản mới' },
  { name: 'USER_LOCK', description: 'Khóa và mở khóa tài khoản' },
  { name: 'ROLE_ASSIGN', description: 'Phân quyền và gán vai trò' },
  { name: 'ROLE_MANAGE', description: 'Quản lý danh mục vai trò' },
  { name: 'RECORD_ACCESS_VIEW', description: 'Xem nhật ký truy cập hồ sơ bệnh án' },
  { name: 'MEDICAL_RECORD_VIEW', description: 'Xem hồ sơ bệnh án bệnh nhân' },
  { name: 'MEDICAL_RECORD_WRITE', description: 'Lập và chỉnh sửa hồ sơ bệnh án' },
  { name: 'PRESCRIPTION_CREATE', description: 'Kê đơn thuốc điều trị' },
  { name: 'DISPENSATION_MANAGE', description: 'Cấp phát thuốc và duyệt đơn' },
  { name: 'INVOICE_CREATE', description: 'Lập hóa đơn và thu tiền viện phí' },
  { name: 'APPOINTMENT_MANAGE', description: 'Tiếp đón và đặt lịch khám' },
];

const ROLES_MAP = {
  admin: [
    'USER_VIEW', 'USER_CREATE', 'USER_LOCK', 'ROLE_ASSIGN', 'ROLE_MANAGE',
    'RECORD_ACCESS_VIEW', 'MEDICAL_RECORD_VIEW', 'MEDICAL_RECORD_WRITE',
    'PRESCRIPTION_CREATE', 'DISPENSATION_MANAGE', 'INVOICE_CREATE', 'APPOINTMENT_MANAGE'
  ],
  manager: [
    'USER_VIEW', 'RECORD_ACCESS_VIEW', 'MEDICAL_RECORD_VIEW', 'INVOICE_CREATE'
  ],
  doctor: [
    'MEDICAL_RECORD_VIEW', 'MEDICAL_RECORD_WRITE', 'PRESCRIPTION_CREATE', 'APPOINTMENT_MANAGE'
  ],
  nurse: [
    'MEDICAL_RECORD_VIEW', 'APPOINTMENT_MANAGE'
  ],
  technician: [
    'MEDICAL_RECORD_VIEW'
  ],
  cashier: [
    'INVOICE_CREATE', 'MEDICAL_RECORD_VIEW'
  ],
  pharmacist: [
    'DISPENSATION_MANAGE', 'PRESCRIPTION_CREATE'
  ],
  receptionist: [
    'APPOINTMENT_MANAGE'
  ],
  patient: [
    'APPOINTMENT_MANAGE', 'MEDICAL_RECORD_VIEW'
  ],
};

// Quyền từng được gán nhưng nay phải gỡ khỏi vai trò
const REVOKED_PERMISSIONS = {
  receptionist: ['USER_VIEW'],
  // Nhật ký truy cập bệnh án của cả phòng khám chỉ dành cho quản trị và quản lý
  doctor: ['RECORD_ACCESS_VIEW'],
};

const DEFAULT_USERS = [
  { username: 'admin', email: 'admin@careplusclinic.vn', firstName: 'Quản trị', lastName: 'Hệ thống', password: 'password123', roles: ['admin'] },
  { username: 'manager', email: 'manager@careplusclinic.vn', firstName: 'Hoàng Văn', lastName: 'Quản', password: 'password123', roles: ['manager'] },
  { username: 'receptionist', email: 'letan@careplusclinic.vn', firstName: 'Nguyễn Thị', lastName: 'Mai', password: 'password123', roles: ['receptionist'] },
  { username: 'doctor_an', email: 'bs.an@careplusclinic.vn', firstName: 'BS.CKII Nguyễn Minh', lastName: 'An', password: 'password123', roles: ['doctor'] },
  { username: 'bs.minh', email: 'bs.minh@careplusclinic.vn', firstName: 'BS. Nguyễn Văn', lastName: 'Minh', password: 'password123', roles: ['doctor', 'cashier', 'receptionist'] },
  { username: 'nurse_lan', email: 'dd.lan@careplusclinic.vn', firstName: 'Trần Thị', lastName: 'Lan', password: 'password123', roles: ['nurse'] },
  { username: 'tech_duc', email: 'ktv.duc@careplusclinic.vn', firstName: 'Lê Văn', lastName: 'Đức', password: 'password123', roles: ['technician'] },
  { username: 'pharm_nga', email: 'ds.nga@careplusclinic.vn', firstName: 'Phạm Thị', lastName: 'Nga', password: 'password123', roles: ['pharmacist'] },
  { username: 'cashier_thuy', email: 'tn.thuy@careplusclinic.vn', firstName: 'Đỗ Thúy', lastName: 'Hằng', password: 'password123', roles: ['cashier'] },
  { username: 'patient_nam', email: 'bn.nam@gmail.com', firstName: 'Nguyễn Hoài', lastName: 'Nam', password: 'password123', roles: ['patient'] },
];

async function main() {
  console.log(`1. Đang đăng nhập Keycloak Admin tại ${KEYCLOAK_URL}...`);
  const tokenRes = await fetch(`${KEYCLOAK_URL}/realms/master/protocol/openid-connect/token`, {
    method: 'POST',
    headers: { 'Content-Type': 'application/x-www-form-urlencoded' },
    body: new URLSearchParams({
      grant_type: 'password',
      client_id: 'admin-cli',
      username: KEYCLOAK_ADMIN,
      password: KEYCLOAK_ADMIN_PASSWORD,
    }),
  });
  if (!tokenRes.ok) {
    throw new Error(`Đăng nhập admin thất bại: ${tokenRes.status} ${await tokenRes.text()}`);
  }
  const { access_token } = await tokenRes.json();
  const authHeaders = {
    'Authorization': `Bearer ${access_token}`,
    'Content-Type': 'application/json',
  };

  // 1.5 Đảm bảo Realm clinic-realm tồn tại, dùng giao diện đăng nhập CarePlus (thư mục keycloak-theme) bằng tiếng Việt
  const loginAppearance = {
    displayName: 'CarePlus Clinic',
    loginTheme: 'careplus',
    emailTheme: 'careplus',
    internationalizationEnabled: true,
    supportedLocales: ['vi'],
    defaultLocale: 'vi',
  };
  // Chỉ hiện "Quên mật khẩu?" khi Keycloak gửi được email
  const passwordReset = SMTP_HOST
    ? {
        resetPasswordAllowed: true,
        // Gửi thư báo cho chủ tài khoản khi mật khẩu hoặc mã 2 lớp bị đổi
        eventsListeners: ['jboss-logging', 'email'],
        smtpServer: {
          host: SMTP_HOST,
          port: SMTP_PORT,
          from: SMTP_FROM,
          fromDisplayName: 'CarePlus Clinic',
          ssl: String(SMTP_ENCRYPTION === 'ssl'),
          starttls: String(SMTP_ENCRYPTION === 'starttls'),
          auth: String(Boolean(SMTP_USER)),
          ...(SMTP_USER ? { user: SMTP_USER, password: SMTP_PASSWORD } : {}),
        },
      }
    : { resetPasswordAllowed: false, eventsListeners: ['jboss-logging'] };
  // Các thiết lập bảo mật của realm, áp dụng cả khi tạo mới lẫn khi realm đã có
  const realmSecurity = {
    // Chống dò mật khẩu: sai 5 lần thì khóa tạm, mỗi lần khóa lâu thêm 1 phút, tối đa 15 phút
    bruteForceProtected: true,
    permanentLockout: false,
    failureFactor: 5,
    waitIncrementSeconds: 60,
    maxFailureWaitSeconds: 900,
    maxDeltaTimeSeconds: 43200,
    quickLoginCheckMilliSeconds: 1000,
    minimumQuickLoginWaitSeconds: 60,
    // Mật khẩu mới: ít nhất 8 ký tự, có chữ số, không trùng tên đăng nhập (mật khẩu đang dùng không bị ảnh hưởng)
    passwordPolicy: 'length(8) and digits(1) and notUsername',
    // Người tự đăng ký phải xác minh email; chỉ bật khi Keycloak gửi được thư
    verifyEmail: Boolean(SMTP_HOST),
    // Lưu nhật ký đăng nhập 30 ngày và nhật ký thao tác quản trị
    eventsEnabled: true,
    eventsExpiration: 2592000,
    adminEventsEnabled: true,
    adminEventsDetailsEnabled: false,
  };
  const realmCheck = await fetch(`${KEYCLOAK_URL}/admin/realms/${REALM}`, { headers: authHeaders });
  if (realmCheck.status === 404) {
    console.log(`1.5. Tạo mới Realm "${REALM}"...`);
    const createRealmRes = await fetch(`${KEYCLOAK_URL}/admin/realms`, {
      method: 'POST',
      headers: authHeaders,
      body: JSON.stringify({
        realm: REALM,
        enabled: true,
        registrationAllowed: true,
        rememberMe: true,
        loginWithEmailAllowed: true,
        sslRequired: 'external',
        ...loginAppearance,
        ...passwordReset,
        ...realmSecurity,
      }),
    });
    if (!createRealmRes.ok && createRealmRes.status !== 201) {
      throw new Error(`Không thể tạo realm ${REALM}: ${createRealmRes.status} ${await createRealmRes.text()}`);
    }
    console.log(`   ✓ Đã tạo Realm "${REALM}" thành công!`);
  } else {
    const updateRealmRes = await fetch(`${KEYCLOAK_URL}/admin/realms/${REALM}`, {
      method: 'PUT',
      headers: authHeaders,
      body: JSON.stringify({ ...loginAppearance, ...passwordReset, ...realmSecurity }),
    });
    if (!updateRealmRes.ok) {
      throw new Error(`Không thể cập nhật realm ${REALM}: ${updateRealmRes.status} ${await updateRealmRes.text()}`);
    }
    console.log(`1.5. Realm "${REALM}" đã tồn tại (đã đặt giao diện đăng nhập và thiết lập bảo mật).`);
  }

  // 2. Lấy hoặc tạo mới client clinic-frontend
  console.log(`2. Kiểm tra client "${CLIENT_ID_NAME}" trong realm "${REALM}"...`);
  // Máy chủ công khai chỉ nhận chuyển hướng về chính nó; các địa chỉ localhost chỉ dành cho máy phát triển
  const isPublicApp = APP_URL.startsWith('https://');
  const redirectUris = isPublicApp
    ? [`${APP_URL}/*`]
    : Array.from(new Set([
        `${APP_URL}/*`,
        'http://localhost:8000/*',
        'http://localhost:8080/*',
        'http://localhost:5173/*',
      ]));
  // Đăng nhập chỉ qua trang đăng nhập (không nhận tên và mật khẩu gửi thẳng tới Keycloak);
  // chỉ các địa chỉ của ứng dụng được gọi Keycloak từ trình duyệt ("+" = các địa chỉ trong redirectUris)
  const clientSecurity = {
    directAccessGrantsEnabled: false,
    implicitFlowEnabled: false,
    webOrigins: ['+'],
  };
  const postLogoutUris = `${redirectUris.join('##')}##+`;

  let clientsRes = await fetch(`${KEYCLOAK_URL}/admin/realms/${REALM}/clients?clientId=${CLIENT_ID_NAME}`, {
    headers: authHeaders,
  });
  let clients = await clientsRes.json();
  let clientUuid;

  if (!clients || clients.length === 0) {
    console.log(`   + Tạo mới client "${CLIENT_ID_NAME}" với redirectUris: ${redirectUris.join(', ')}`);
    const createClientRes = await fetch(`${KEYCLOAK_URL}/admin/realms/${REALM}/clients`, {
      method: 'POST',
      headers: authHeaders,
      body: JSON.stringify({
        clientId: CLIENT_ID_NAME,
        name: 'CarePlus Clinic Frontend',
        enabled: true,
        publicClient: true,
        protocol: 'openid-connect',
        standardFlowEnabled: true,
        ...clientSecurity,
        rootUrl: APP_URL,
        baseUrl: APP_URL,
        redirectUris,
        attributes: {
          'post.logout.redirect.uris': postLogoutUris,
          'pkce.code.challenge.method': 'S256',
        },
      }),
    });
    if (!createClientRes.ok && createClientRes.status !== 201) {
      throw new Error(`Không thể tạo client ${CLIENT_ID_NAME}: ${await createClientRes.text()}`);
    }
    clientsRes = await fetch(`${KEYCLOAK_URL}/admin/realms/${REALM}/clients?clientId=${CLIENT_ID_NAME}`, {
      headers: authHeaders,
    });
    clients = await clientsRes.json();
    clientUuid = clients[0].id;
  } else {
    clientUuid = clients[0].id;
    const existing = clients[0];
    const mergedRedirects = isPublicApp
      ? redirectUris
      : Array.from(new Set([...(existing.redirectUris || []), ...redirectUris]));
    const updateClientRes = await fetch(`${KEYCLOAK_URL}/admin/realms/${REALM}/clients/${clientUuid}`, {
      method: 'PUT',
      headers: authHeaders,
      body: JSON.stringify({
        ...existing,
        ...clientSecurity,
        redirectUris: mergedRedirects,
        attributes: {
          ...(existing.attributes || {}),
          'pkce.code.challenge.method': 'S256',
          'post.logout.redirect.uris': `${mergedRedirects.join('##')}##+`,
        },
      }),
    });
    if (!updateClientRes.ok) {
      throw new Error(`Không thể cập nhật client ${CLIENT_ID_NAME}: ${updateClientRes.status} ${await updateClientRes.text()}`);
    }
  }
  console.log(`-> Client UUID: ${clientUuid}`);

  // 3. Tạo các Client Roles (Permissions) cho clinic-frontend
  console.log('3. Khởi tạo danh mục Permissions (Client Roles)...');
  const existingClientRolesRes = await fetch(`${KEYCLOAK_URL}/admin/realms/${REALM}/clients/${clientUuid}/roles`, {
    headers: authHeaders,
  });
  const existingClientRoles = await existingClientRolesRes.json();
  const existingRoleNames = new Set(existingClientRoles.map(r => r.name));

  for (const perm of PERMISSIONS) {
    if (!existingRoleNames.has(perm.name)) {
      const createRes = await fetch(`${KEYCLOAK_URL}/admin/realms/${REALM}/clients/${clientUuid}/roles`, {
        method: 'POST',
        headers: authHeaders,
        body: JSON.stringify({
          name: perm.name,
          description: perm.description,
          clientRole: true,
        }),
      });
      if (createRes.ok || createRes.status === 201) {
        console.log(`   + Đã tạo Permission: ${perm.name}`);
      }
    }
  }

  const updatedRolesRes = await fetch(`${KEYCLOAK_URL}/admin/realms/${REALM}/clients/${clientUuid}/roles`, {
    headers: authHeaders,
  });
  const allClientRoles = await updatedRolesRes.json();
  const clientRoleMap = new Map(allClientRoles.map(r => [r.name, r]));

  // 4. Tạo các Realm Roles chính nếu chưa có
  console.log('4. Kiểm tra và khởi tạo các Realm Roles...');
  const existingRealmRolesRes = await fetch(`${KEYCLOAK_URL}/admin/realms/${REALM}/roles`, {
    headers: authHeaders,
  });
  const existingRealmRoles = await existingRealmRolesRes.json();
  const realmRoleNames = new Set(existingRealmRoles.map(r => r.name));

  for (const roleName of Object.keys(ROLES_MAP)) {
    if (!realmRoleNames.has(roleName)) {
      const createRes = await fetch(`${KEYCLOAK_URL}/admin/realms/${REALM}/roles`, {
        method: 'POST',
        headers: authHeaders,
        body: JSON.stringify({
          name: roleName,
          description: `Vai trò ${roleName} của hệ thống phòng khám`,
        }),
      });
      if (createRes.ok || createRes.status === 201) {
        console.log(`   + Đã tạo Realm Role: ${roleName}`);
      }
    }
  }

  const allRealmRolesRes = await fetch(`${KEYCLOAK_URL}/admin/realms/${REALM}/roles`, { headers: authHeaders });
  const allRealmRoles = await allRealmRolesRes.json();
  const realmRoleMap = new Map(allRealmRoles.map(r => [r.name, r]));

  // 5. Gán Composite Roles
  console.log('5. Cấu hình Composite Roles (Liên kết quyền vào từng Role)...');
  for (const [roleName, permNames] of Object.entries(ROLES_MAP)) {
    const rolesToAssign = permNames
      .map(name => clientRoleMap.get(name))
      .filter(Boolean)
      .map(r => ({
        id: r.id,
        name: r.name,
        clientRole: true,
        containerId: clientUuid,
      }));

    if (rolesToAssign.length > 0) {
      await fetch(`${KEYCLOAK_URL}/admin/realms/${REALM}/roles/${roleName}/composites`, {
        method: 'POST',
        headers: authHeaders,
        body: JSON.stringify(rolesToAssign),
      });
      console.log(`   ✓ Role "${roleName}": Đã liên kết ${rolesToAssign.length} quyền.`);
    }
  }

  for (const [roleName, permNames] of Object.entries(REVOKED_PERMISSIONS)) {
    const rolesToRemove = permNames.map(name => clientRoleMap.get(name)).filter(Boolean);
    const res = await fetch(`${KEYCLOAK_URL}/admin/realms/${REALM}/roles/${roleName}/composites`, {
      method: 'DELETE',
      headers: authHeaders,
      body: JSON.stringify(rolesToRemove),
    });
    console.log(res.ok ? `   ✓ Role "${roleName}": Đã gỡ ${permNames.join(', ')}.` : `   ! Không gỡ được quyền khỏi role "${roleName}" (${res.status}).`);
  }

  // 6. Protocol Mapper cho claims "permissions"
  console.log('6. Cấu hình Protocol Mapper đưa claims "permissions" vào JWT Token...');
  const mappersRes = await fetch(`${KEYCLOAK_URL}/admin/realms/${REALM}/clients/${clientUuid}/protocol-mappers/models`, {
    headers: authHeaders,
  });
  const existingMappers = await mappersRes.json();
  const mapperName = 'client-permissions-mapper';
  const hasMapper = existingMappers && existingMappers.some(m => m.name === mapperName);

  if (!hasMapper) {
    await fetch(`${KEYCLOAK_URL}/admin/realms/${REALM}/clients/${clientUuid}/protocol-mappers/models`, {
      method: 'POST',
      headers: authHeaders,
      body: JSON.stringify({
        name: mapperName,
        protocol: 'openid-connect',
        protocolMapper: 'oidc-usermodel-client-role-mapper',
        consentRequired: false,
        config: {
          'client.id': CLIENT_ID_NAME,
          'claim.name': 'permissions',
          'jsonType.label': 'String',
          'id.token.claim': 'true',
          'access.token.claim': 'true',
          'userinfo.token.claim': 'true',
          'multivalued': 'true',
          'usermodel.clientRoleMapping.clientId': CLIENT_ID_NAME,
        },
      }),
    });
    console.log('   ✓ Đã tạo Protocol Mapper "client-permissions-mapper"!');
  }

  // 7. Khởi tạo các tài khoản mẫu nếu chưa có
  // Mật khẩu mẫu nằm trong mã nguồn nên không bao giờ được dùng trên địa chỉ công khai
  const isPublicSite = APP_URL.startsWith('https://');
  let usersToSeed = DEFAULT_USERS;
  if (!SEED_DEMO_USERS) {
    console.log('7. Bỏ qua tài khoản mẫu (SEED_DEMO_USERS=false).');
    usersToSeed = [];
  } else if (isPublicSite && !SEED_USER_PASSWORD) {
    console.log('7. Bỏ qua tài khoản mẫu: địa chỉ công khai cần SEED_USER_PASSWORD, không dùng mật khẩu mẫu trong mã nguồn.');
    usersToSeed = [];
  } else {
    console.log('7. Kiểm tra và khởi tạo tài khoản mẫu...');
  }
  for (const u of usersToSeed) {
    const checkRes = await fetch(`${KEYCLOAK_URL}/admin/realms/${REALM}/users?username=${encodeURIComponent(u.username)}&exact=true`, {
      headers: authHeaders,
    });
    const found = await checkRes.json();
    let userId;
    if (!found || found.length === 0) {
      const createUserRes = await fetch(`${KEYCLOAK_URL}/admin/realms/${REALM}/users`, {
        method: 'POST',
        headers: authHeaders,
        body: JSON.stringify({
          username: u.username,
          email: u.email,
          firstName: u.firstName,
          lastName: u.lastName,
          enabled: true,
          emailVerified: true,
          credentials: [{ type: 'password', value: SEED_USER_PASSWORD || u.password, temporary: Boolean(SEED_USER_PASSWORD) }],
        }),
      });
      if (createUserRes.ok || createUserRes.status === 201) {
        const refetch = await fetch(`${KEYCLOAK_URL}/admin/realms/${REALM}/users?username=${encodeURIComponent(u.username)}&exact=true`, {
          headers: authHeaders,
        });
        const list = await refetch.json();
        userId = list[0]?.id;
        console.log(`   + Đã tạo user: ${u.username} (roles: ${u.roles.join(', ')})`);
      }
    } else {
      userId = found[0].id;
    }

    if (userId) {
      const rolesPayload = u.roles.map(r => realmRoleMap.get(r)).filter(Boolean);
      if (rolesPayload.length > 0) {
        await fetch(`${KEYCLOAK_URL}/admin/realms/${REALM}/users/${userId}/role-mappings/realm`, {
          method: 'POST',
          headers: authHeaders,
          body: JSON.stringify(rolesPayload),
        });
      }
    }
  }

  console.log('\n=== HOÀN TẤT THIẾT LẬP KEYCLOAK THÀNH CÔNG! ===');
}

main().catch(err => {
  console.error('Lỗi thiết lập:', err);
  process.exit(1);
});
