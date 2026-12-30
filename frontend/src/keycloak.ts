import Keycloak from 'keycloak-js'

export const KEYCLOAK_URL =
  import.meta.env.VITE_KEYCLOAK_URL ||
  (window.location.hostname === 'localhost' || window.location.hostname === '127.0.0.1'
    ? 'http://localhost:8081'
    : `${window.location.protocol}//auth.${window.location.hostname}`)

const keycloak = new Keycloak({
  url: KEYCLOAK_URL,
  realm: 'clinic-realm',
  clientId: 'clinic-frontend',
})

// Token chỉ sống vài phút: tự làm mới khi hết hạn để các thao tác sau đó (như tạo tài khoản) không bị từ chối 401
keycloak.onTokenExpired = () => {
  keycloak
    .updateToken(30)
    .then(() => {
      if (keycloak.token && localStorage.getItem('clinic_auth_user')) {
        localStorage.setItem('clinic_auth_token', keycloak.token)
      }
    })
    .catch(() => {})
}

let initPromise: Promise<boolean> | null = null

/**
 * Khởi tạo một lần cho cả ứng dụng. Mặc định hỏi Keycloak xem trình duyệt đã có phiên đăng nhập chưa (check-sso);
 * trang đăng nhập truyền checkSso = false vì chỉ cần nhận kết quả Keycloak chuyển về.
 */
export function initKeycloak(checkSso = true): Promise<boolean> {
  if (!initPromise) {
    initPromise = keycloak.init({
      ...(checkSso ? { onLoad: 'check-sso' as const } : {}),
      pkceMethod: 'S256',
      checkLoginIframe: false,
    })
  }
  return initPromise
}

/**
 * Mở trang đổi mật khẩu của Keycloak. Keycloak yêu cầu đăng nhập lại nếu phiên đã lâu, gửi thư báo cho chủ tài khoản
 * sau khi đổi, rồi đưa người dùng về lại trang đang xem.
 */
export function goToChangePassword() {
  const { origin, pathname, search } = window.location
  return keycloak.login({ action: 'UPDATE_PASSWORD', redirectUri: origin + pathname + search })
}

export default keycloak
