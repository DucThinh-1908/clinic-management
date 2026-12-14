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

export default keycloak
