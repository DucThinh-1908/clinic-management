import React, { useState, useEffect, useRef } from 'react'
import { useNavigate } from 'react-router-dom'
import { ArrowLeft, Home } from 'lucide-react'
import type { AuthUser } from '../types'
import authClient from '../keycloak'

interface LoginPageProps {
  onLoginSuccess: (user: AuthUser, token: string) => void
}

export const LoginPage: React.FC<LoginPageProps> = ({ onLoginSuccess }) => {
  const navigate = useNavigate()
  const [loading, setLoading] = useState(false)
  const [error, setError] = useState('')
  const [pendingUser, setPendingUser] = useState<AuthUser | null>(null)
  const [pendingToken, setPendingToken] = useState<string>('')
  const [displayName, setDisplayName] = useState('')
  const [savingName, setSavingName] = useState(false)
  const initRef = useRef(false)

  const processAuthenticated = async () => {
    if (!authClient.tokenParsed) {
      navigate('/')
      return
    }
    setLoading(true)
    const parsed = authClient.tokenParsed as any
    const rawRoles: string[] = parsed.realm_access?.roles || []
    const filteredRoles = rawRoles.filter(
      (r: string) => !['offline_access', 'uma_authorization', 'default-roles-clinic-realm'].includes(r)
    )
    const effectiveRoles = filteredRoles.length > 0 ? filteredRoles : ['patient']

    const tokenPermissions: string[] = Array.isArray(parsed.permissions)
      ? parsed.permissions
      : (parsed.resource_access?.['clinic-frontend']?.roles || [])

    try {
      const res = await fetch('/api/auth/sync-keycloak', {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({
          username: parsed.preferred_username || parsed.email || parsed.name || 'user',
          email: parsed.email || '',
          fullName: parsed.name || '',
          roles: effectiveRoles,
          permissions: tokenPermissions,
        }),
      })
      const data = await res.json()
      if (data.success && data.user) {
        const syncedUser: AuthUser = data.user
        const token = authClient.token || ''
        // Nếu username vẫn là địa chỉ email (đăng nhập Google lần đầu) -> yêu cầu đặt tên hiển thị ngắn gọn
        if (syncedUser.username && syncedUser.username.includes('@')) {
          const suggested = parsed.name && !String(parsed.name).includes('@')
            ? String(parsed.name).trim().slice(0, 30)
            : ''
          setPendingUser(syncedUser)
          setPendingToken(token)
          setDisplayName(suggested)
          setLoading(false)
          return
        }
        onLoginSuccess(syncedUser, token)
        navigate('/')
        return
      }
    } catch (err) {
      console.error('Lỗi đồng bộ tài khoản:', err)
    }

    const fallbackUser: AuthUser = {
      id: 999,
      username: parsed.name || parsed.preferred_username || 'Người dùng',
      email: parsed.email || '',
      phone: '',
      roles: effectiveRoles,
      permissions: tokenPermissions,
      isActive: true,
    }
    onLoginSuccess(fallbackUser, authClient.token || '')
    navigate('/')
  }

  useEffect(() => {
    if (initRef.current) return
    initRef.current = true

    if ((authClient as any).didInitialize) {
      if (authClient.authenticated) {
        processAuthenticated()
      }
      return
    }

    authClient
      .init({
        onLoad: 'check-sso',
        pkceMethod: 'S256',
        checkLoginIframe: false,
      })
      .then(async (authenticated) => {
        if (authenticated) {
          await processAuthenticated()
        }
      })
      .catch((err) => {
        if (String(err).includes('already initialized') && authClient.authenticated) {
          processAuthenticated()
        }
      })
  }, [navigate, onLoginSuccess])

  const handleGoogleLogin = () => {
    setError('')
    setLoading(true)
    try {
      authClient.login({
        idpHint: 'google',
        redirectUri: window.location.origin + '/dang-nhap',
      })
    } catch {
      setLoading(false)
      setError('Không thể kết nối đến hệ thống đăng nhập Google. Vui lòng thử lại.')
    }
  }

  const handleSaveDisplayName = async (e: React.FormEvent) => {
    e.preventDefault()
    if (!pendingUser) return
    const trimmed = displayName.trim()
    if (trimmed.length < 2) {
      setError('Vui lòng nhập tên hiển thị tối thiểu 2 ký tự.')
      return
    }
    if (trimmed.includes('@')) {
      setError('Vui lòng nhập tên ngắn gọn thay vì địa chỉ email.')
      return
    }

    setError('')
    setSavingName(true)
    try {
      const res = await fetch('/api/auth/display-name', {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({
          userId: pendingUser.id,
          displayName: trimmed,
        }),
      })
      const data = await res.json()
      if (res.ok && data.success && data.user) {
        onLoginSuccess(data.user, pendingToken)
        navigate('/')
      } else {
        setError(data.message || 'Không thể lưu tên hiển thị. Vui lòng thử tên khác.')
      }
    } catch {
      setError('Lỗi kết nối máy chủ. Vui lòng thử lại.')
    } finally {
      setSavingName(false)
    }
  }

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
        {/* Thanh điều hướng tối giản */}
        <div
          style={{
            display: 'flex',
            alignItems: 'center',
            justifyContent: 'space-between',
            marginBottom: '64px',
          }}
        >
          <button
            type="button"
            onClick={() => navigate(-1)}
            style={{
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
            }}
          >
            <span
              style={{
                width: '40px',
                height: '40px',
                borderRadius: '50%',
                border: '1px solid rgba(255,255,255,0.22)',
                display: 'inline-flex',
                alignItems: 'center',
                justifyContent: 'center',
              }}
            >
              <ArrowLeft size={16} />
            </span>
            QUAY LẠI
          </button>

          <button
            type="button"
            onClick={() => navigate('/')}
            style={{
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
            }}
          >
            TRANG CHỦ
            <span
              style={{
                width: '40px',
                height: '40px',
                borderRadius: '50%',
                border: '1px solid rgba(255,255,255,0.22)',
                display: 'inline-flex',
                alignItems: 'center',
                justifyContent: 'center',
              }}
            >
              <Home size={16} />
            </span>
          </button>
        </div>

        {pendingUser ? (
          /* Bước 2: Nhập tên hiển thị sau khi đăng nhập Google lần đầu */
          <form onSubmit={handleSaveDisplayName} style={{ textAlign: 'left' }}>
            <div
              style={{
                fontSize: '12px',
                fontWeight: 700,
                letterSpacing: '0.16em',
                color: '#38bdf8',
                marginBottom: '14px',
              }}
            >
              HOÀN TẤT HỒ SƠ
            </div>

            <h1
              style={{
                fontSize: '36px',
                lineHeight: 1.15,
                fontWeight: 800,
                color: '#ffffff',
                margin: '0 0 16px',
                letterSpacing: '-0.02em',
              }}
            >
              Nhập tên hiển thị của bạn
            </h1>

            <p
              style={{
                fontSize: '15px',
                lineHeight: 1.6,
                color: '#94a3b8',
                margin: '0 0 28px',
              }}
            >
              Tên này sẽ hiển thị gọn gàng trên thanh menu và tự điền khi bạn đặt lịch khám bệnh (chỉ cần nhập một lần duy nhất).
            </p>

            {error && (
              <div
                style={{
                  marginBottom: '16px',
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
            )}

            <label
              htmlFor="displayNameInput"
              style={{
                display: 'block',
                fontSize: '13px',
                fontWeight: 600,
                color: '#cbd5e1',
                marginBottom: '8px',
              }}
            >
              Họ và tên (tối đa 30 ký tự)
            </label>
            <input
              id="displayNameInput"
              type="text"
              autoFocus
              maxLength={30}
              value={displayName}
              onChange={(e) => setDisplayName(e.target.value)}
              placeholder="Ví dụ: Nguyễn Đức Thịnh"
              style={{
                width: '100%',
                height: '52px',
                padding: '0 18px',
                borderRadius: '14px',
                background: '#14171d',
                border: '1px solid rgba(255,255,255,0.2)',
                color: '#ffffff',
                fontSize: '15.5px',
                outline: 'none',
                marginBottom: '20px',
                boxSizing: 'border-box',
              }}
            />

            <button
              type="submit"
              disabled={savingName}
              style={{
                width: '100%',
                height: '54px',
                borderRadius: '9999px',
                background: '#087f8c',
                border: 'none',
                color: '#ffffff',
                fontSize: '15.5px',
                fontWeight: 700,
                cursor: savingName ? 'wait' : 'pointer',
                opacity: savingName ? 0.7 : 1,
              }}
            >
              {savingName ? 'Đang lưu...' : 'Hoàn tất & Vào trang chủ'}
            </button>
          </form>
        ) : (
          /* Bước 1: Đăng nhập 1 nút duy nhất với Google */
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

            <p
              style={{
                fontSize: '15.5px',
                lineHeight: 1.6,
                color: '#94a3b8',
                margin: '0 0 36px',
              }}
            >
              Dùng tài khoản Google để đặt lịch khám, theo dõi hồ sơ bệnh án và tiếp tục nơi bạn đã dừng lại.
            </p>

            {error && (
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
            )}

            <button
              type="button"
              disabled={loading}
              onClick={handleGoogleLogin}
              style={{
                width: '100%',
                height: '56px',
                borderRadius: '9999px',
                background: '#111317',
                border: '1px solid rgba(255,255,255,0.2)',
                color: '#ffffff',
                fontSize: '15.5px',
                fontWeight: 700,
                display: 'inline-flex',
                alignItems: 'center',
                justifyContent: 'center',
                gap: '12px',
                cursor: loading ? 'wait' : 'pointer',
                opacity: loading ? 0.7 : 1,
                transition: 'background 0.2s, border-color 0.2s',
              }}
              onMouseEnter={(e) => {
                e.currentTarget.style.background = '#1b1f26'
                e.currentTarget.style.borderColor = 'rgba(255,255,255,0.4)'
              }}
              onMouseLeave={(e) => {
                e.currentTarget.style.background = '#111317'
                e.currentTarget.style.borderColor = 'rgba(255,255,255,0.2)'
              }}
            >
              <svg width="20" height="20" viewBox="0 0 24 24" aria-hidden="true">
                <path
                  fill="#ffffff"
                  d="M21.35 11.1h-9.18v2.98h5.27c-.23 1.38-1.56 4.05-5.27 4.05-3.17 0-5.76-2.63-5.76-5.88s2.59-5.88 5.76-5.88c1.81 0 3.02.77 3.71 1.44l2.53-2.44C16.78 3.85 14.68 3 12.17 3 7.1 3 3 7.1 3 12.25s4.1 9.25 9.17 9.25c5.29 0 8.8-3.72 8.8-8.96 0-.6-.06-1.06-.16-1.44z"
                />
              </svg>
              {loading ? 'Đang chuyển đến Google...' : 'Tiếp tục với Google'}
            </button>

            <p
              style={{
                fontSize: '13.5px',
                lineHeight: 1.6,
                color: '#64748b',
                margin: '28px 0 0',
              }}
            >
              Một tài khoản duy nhất giúp đồng bộ lịch hẹn, hồ sơ y tế và công cụ khám chữa bệnh của bạn.
            </p>
          </div>
        )}
      </div>
    </div>
  )
}
