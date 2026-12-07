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

export default keycloak