import React, { useState, useEffect, useRef } from 'react'
import { useNavigate } from 'react-router-dom'
import { ArrowLeft, Home } from 'lucide-react'
import type { AuthUser } from '../types'
import authClient, { initKeycloak } from '../keycloak'

interface LoginPageProps {
  onLoginSuccess: (user: AuthUser, token: string) => void
}

const navButtonStyle: React.CSSProperties = {
  display: 'inline-flex',
  alignItems: 'center',
  gap: '12px',
  background: 'transparent',
  border: 'none',
  color: '#e2e8f0',
  fontSize: '12px',
  fontWeight: 700,
  letterSpacing: '0.1em',
  cursor: 'pointer',
  padding: 0,
}

const navCircleStyle: React.CSSProperties = {
  width: '40px',
  height: '40px',
  borderRadius: '50%',
  border: '1px solid rgba(255,255,255,0.22)',
  display: 'inline-flex',
  alignItems: 'center',
  justifyContent: 'center',
}

/**
 * Trang trung chuyển: form tài khoản/mật khẩu và nút Google nằm trên trang đăng nhập của Keycloak (theme CarePlus).
 * Trang này chuyển người dùng sang đó, rồi nhận kết quả khi Keycloak chuyển về để đồng bộ tài khoản.
 */
export const LoginPage: React.FC<LoginPageProps> = ({ onLoginSuccess }) => {
  const navigate = useNavigate()
  const [error, setError] = useState(() =>
    new URLSearchParams(window.location.search).has('locked')
      ? 'Tài khoản của bạn đã bị khóa. Vui lòng liên hệ quản trị viên để được hỗ trợ.'
      : ''
  )
  const initRef = useRef(false)

  // Thay trang hiện tại bằng trang đăng nhập Keycloak để nút Quay lại ở đó không dẫn về đây rồi bị chuyển đi lần nữa
  const goToKeycloakLogin = async () => {
    try {
      const url = await authClient.createLoginUrl({ redirectUri: window.location.origin + '/dang-nhap' })
      window.location.replace(url)
    } catch {
      setError('Không thể kết nối đến hệ thống đăng nhập. Vui lòng thử lại.')
    }
  }

  const processAuthenticated = async () => {
    if (!authClient.tokenParsed) {
      navigate('/')
      return
    }
    // Máy chủ tự đọc tài khoản, vai trò và quyền từ token
    try {
      const res = await fetch('/api/auth/sync-keycloak', {
        method: 'POST',
        headers: { Authorization: `Bearer ${authClient.token}` },
      })
      const data = await res.json()
      if (data.success && data.user) {
        onLoginSuccess(data.user, authClient.token || '')
        navigate('/')
        return
      }
      if (res.status === 403) {
        // Kết thúc phiên Keycloak để có thể đăng nhập bằng tài khoản khác
        authClient.logout({ redirectUri: window.location.origin + '/dang-nhap?locked=1' })
        return
      }
      setError(data.message || 'Không thể đăng nhập. Vui lòng thử lại.')
    } catch (err) {
      console.error('Lỗi đồng bộ tài khoản:', err)
      setError('Không thể kết nối đến máy chủ để đăng nhập. Vui lòng thử lại.')
    }
  }

  useEffect(() => {
    if (initRef.current) return
    initRef.current = true

    // Không cần hỏi phiên SSO ở đây: nếu đã có phiên, trang đăng nhập Keycloak tự chuyển về ngay
    initKeycloak(false)
      .then(async (authenticated) => {
        if (authenticated) {
          await processAuthenticated()
        } else if (!error) {
          await goToKeycloakLogin()
        }
      })
      .catch(() => setError('Không thể kết nối đến hệ thống đăng nhập. Vui lòng thử lại.'))
  }, [navigate, onLoginSuccess])

  return (
    <div
      style={{
        minHeight: '100vh',
        background: '#0b0c0e',
        color: '#f8fafc',
        display: 'flex',
        alignItems: 'center',
        justifyContent: 'center',
        padding: '32px 20px',
        fontFamily: 'system-ui, -apple-system, BlinkMacSystemFont, "Segoe UI", sans-serif',
      }}
    >
      <div style={{ width: '100%', maxWidth: '420px' }}>
        <div
          style={{
            display: 'flex',
            alignItems: 'center',
            justifyContent: 'space-between',
            marginBottom: '64px',
          }}
        >
          <button type="button" onClick={() => navigate(-1)} style={navButtonStyle}>
            <span style={navCircleStyle}>
              <ArrowLeft size={16} />
            </span>
            QUAY LẠI
          </button>

          <button type="button" onClick={() => navigate('/')} style={navButtonStyle}>
            TRANG CHỦ
            <span style={navCircleStyle}>
              <Home size={16} />
            </span>
          </button>
        </div>

        <div style={{ textAlign: 'left' }}>
          <div
            style={{
              fontSize: '12px',
              fontWeight: 700,
              letterSpacing: '0.16em',
              color: '#cbd5e1',
              marginBottom: '14px',
            }}
          >
            CHÀO MỪNG TRỞ LẠI
          </div>

          <h1
            style={{
              fontSize: '42px',
              lineHeight: 1.12,
              fontWeight: 800,
              color: '#ffffff',
              margin: '0 0 20px',
              letterSpacing: '-0.02em',
            }}
          >
            Đăng nhập vào CarePlus Clinic
          </h1>

          {error ? (
            <>
              <div
                style={{
                  marginBottom: '18px',
                  padding: '12px 14px',
                  borderRadius: '12px',
                  background: 'rgba(239, 68, 68, 0.14)',
                  border: '1px solid rgba(239, 68, 68, 0.35)',
                  color: '#fca5a5',
                  fontSize: '13.5px',
                }}
              >
                {error}
              </div>

              <button
                type="button"
                onClick={() => {
                  setError('')
                  goToKeycloakLogin()
                }}
                style={{
                  width: '100%',
                  height: '56px',
                  borderRadius: '9999px',
                  background: '#ffffff',
                  border: '1px solid #ffffff',
                  color: '#0b0c0e',
                  fontSize: '15.5px',
                  fontWeight: 700,
                  cursor: 'pointer',
                }}
              >
                Đăng nhập lại
              </button>
            </>
          ) : (
            <p style={{ fontSize: '15.5px', lineHeight: 1.6, color: '#94a3b8', margin: 0 }}>
              Đang chuyển đến trang đăng nhập...
            </p>
          )}
        </div>
      </div>
    </div>
  )
}
